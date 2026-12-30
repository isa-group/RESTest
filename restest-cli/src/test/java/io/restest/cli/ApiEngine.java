package io.restest.cli;

import static io.restest.cli.RunLoopScenario.WORK_AHEAD;

import io.restest.core.exec.EngineStatistics;
import io.restest.core.exec.HttpEngine;
import io.restest.core.execution.Header;
import io.restest.core.execution.HttpRequestRecord;
import io.restest.core.execution.HttpResponseRecord;
import io.restest.core.execution.Interaction;
import io.restest.core.execution.InteractionId;
import io.restest.core.execution.Payload;
import io.restest.core.execution.StatusLine;
import io.restest.core.execution.TestCase;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.stream.IntStream;

// An API whose speed a test decides, request by request. It answers later, never inside the
// call that asks, so that requests overlap as they do in a run.
final class ApiEngine implements HttpEngine {

    private final WaitingClock clock;
    private final BiConsumer<Duration, Runnable> later;
    private final long builtAt;
    private final AtomicInteger inFlight = new AtomicInteger();
    final AtomicInteger mostAtOnce = new AtomicInteger();
    private final AtomicInteger sent = new AtomicInteger();

    // Every moment here is counted from when the engine was built: the start of the clock, on
    // the moved one.
    final Map<String, Duration> firstSent = new ConcurrentHashMap<>();
    final Map<String, Duration> firstAnswered = new ConcurrentHashMap<>();

    // Of the steps of a series: when each was sent and answered, and the exchange it became.
    final Map<TestCase, Duration> stepsSentAt = new ConcurrentHashMap<>();
    final Map<TestCase, Duration> answeredAt = new ConcurrentHashMap<>();
    private final Map<TestCase, InteractionId> exchangeOf = new ConcurrentHashMap<>();

    // Each with its operation, in order.
    final java.util.Queue<Map.Entry<String, Duration>> everySend =
            new java.util.concurrent.ConcurrentLinkedQueue<>();
    final java.util.Queue<Map.Entry<String, Duration>> everyAnswer =
            new java.util.concurrent.ConcurrentLinkedQueue<>();

    final AtomicReference<Duration> lastSent = new AtomicReference<>(Duration.ZERO);

    // When the latest request ended, whatever came back.
    volatile Duration lastEnded = Duration.ZERO;

    final List<Duration> holds = new java.util.concurrent.CopyOnWriteArrayList<>();

    // How long after the latest hold the first request after it was sent.
    final AtomicReference<Duration> firstQuiet = new AtomicReference<>();
    private volatile Duration latestHold;

    final AtomicInteger dropped = new AtomicInteger();

    // The loop has what is held dropped as soon as it stops sending.
    final AtomicReference<Duration> stoppedSendingAt = new AtomicReference<>();

    volatile Runnable whenHeld = () -> { };

    private volatile Function<TestCase, List<Header>> headers = testCase -> List.of();

    private volatile Function<HttpRequestRecord, Duration> howLong =
            request -> Duration.ofMillis(1);
    private volatile Function<TestCase, String> replyBody = testCase -> "[]";
    volatile boolean answers = true;

    private volatile Function<TestCase, Optional<Integer>> status =
            testCase -> Optional.of(200);

    volatile java.util.function.Predicate<TestCase> loses = testCase -> false;

    volatile boolean losesWithoutSaying = false;

    volatile int refusesFrom = Integer.MAX_VALUE;

    private volatile Duration between = Duration.ZERO;

    volatile boolean idleGrows = false;

    // Each answer goes through "later", which runs it that long afterwards.
    ApiEngine(WaitingClock clock, BiConsumer<Duration, Runnable> later) {
        this.clock = clock;
        this.later = later;
        this.builtAt = clock.nanoTime();
    }

    private Duration now() {
        return Duration.ofNanos(clock.nanoTime() - builtAt);
    }

    void keepsTo(Duration gap) {
        this.between = gap;
    }

    Duration shortestGap() {
        List<Duration> at = everySend.stream().map(Map.Entry::getValue).sorted().toList();
        return IntStream.range(1, at.size()).mapToObj(i -> at.get(i).minus(at.get(i - 1)))
                .min(Comparator.naturalOrder()).orElseThrow();
    }

    void takes(Function<HttpRequestRecord, Duration> perRequest) {
        this.howLong = perRequest;
    }

    void repliesWith(Function<TestCase, String> perTestCase) {
        this.replyBody = perTestCase;
    }

    void answersWith(Function<TestCase, Optional<Integer>> perTestCase) {
        this.status = perTestCase;
    }

    int asked() {
        return sent.get();
    }

    void answersWithHeaders(Function<TestCase, List<Header>> perTestCase) {
        this.headers = perTestCase;
    }

    // Not at that moment: the last answer of a run comes just as the next one begins.
    Duration firstAnsweredAfter(String operation, Duration moment) {
        return everyAnswer.stream()
                .filter(answer -> answer.getKey().equals(operation))
                .map(Map.Entry::getValue)
                .filter(at -> at.compareTo(moment) > 0)
                .findFirst()
                .orElseThrow();
    }

    long askedFor(String operation) {
        return everySend.stream().filter(send -> send.getKey().equals(operation)).count();
    }

    // The steps sent, each series by its creation's exchange, which every later step names
    // first.
    Collection<List<TestCase>> series() {
        Map<InteractionId, List<TestCase>> bySeries = new HashMap<>();
        stepsSentAt.keySet().forEach(step -> bySeries.computeIfAbsent(
                step.sequence().orElseThrow().step() == 1
                        ? exchangeOf.get(step)
                        : step.sequence().orElseThrow().follows().get(0),
                ignored -> new ArrayList<>()).add(step));
        return bySeries.values();
    }

    @Override
    public CompletableFuture<Interaction> sendAsync(TestCase testCase,
            HttpRequestRecord request) {
        if (sent.get() + 1 >= refusesFrom) {
            throw new IllegalStateException("this engine is closed and cannot send anything else");
        }
        mostAtOnce.accumulateAndGet(inFlight.incrementAndGet(), Math::max);
        sent.incrementAndGet();
        String operation = testCase.operation().value();
        Instant sentAt = clock.instant();
        Duration asked = now();
        lastSent.set(asked);
        everySend.add(Map.entry(operation, asked));
        firstSent.putIfAbsent(operation, asked);
        Duration heldAt = latestHold;
        if (heldAt != null) {
            firstQuiet.compareAndSet(null, asked.minus(heldAt));
        }
        if (testCase.sequence().isPresent()) {
            stepsSentAt.put(testCase, asked);
        }
        CompletableFuture<Interaction> answer = new CompletableFuture<>();
        later.accept(howLong.apply(request), () -> {
            inFlight.decrementAndGet();
            Duration ended = now();
            lastEnded = ended;
            if (loses.test(testCase)) {
                // As a real engine's request fails when the part of the tool sending it breaks:
                // wrapped the way the asynchronous machinery wraps what a request's thread threw.
                if (losesWithoutSaying) {
                    answer.complete(null);
                } else {
                    answer.completeExceptionally(new java.util.concurrent.CompletionException(
                            new StackOverflowError("lost on the way to " + operation)));
                }
                return;
            }
            firstAnswered.putIfAbsent(operation, ended);
            everyAnswer.add(Map.entry(operation, ended));
            Interaction replied = reply(testCase, request, sentAt);
            if (testCase.sequence().isPresent()) {
                answeredAt.put(testCase, ended);
                exchangeOf.put(testCase, replied.id());
            }
            answer.complete(replied);
        });
        return answer;
    }

    private Interaction reply(TestCase testCase, HttpRequestRecord request, Instant sentAt) {
        Optional<Integer> code = status.apply(testCase);
        if (!answers || code.isEmpty()) {
            return Interaction.transportFailure(testCase, request,
                    "nothing was listening", sentAt, Duration.ZERO);
        }
        List<Header> carried = new ArrayList<>();
        carried.add(Header.of("Content-Type", "application/json"));
        carried.addAll(headers.apply(testCase));
        return Interaction.answered(testCase, request,
                new HttpResponseRecord(StatusLine.of(code.get()), carried,
                        Optional.of(Payload.of(replyBody.apply(testCase)
                                .getBytes(StandardCharsets.UTF_8), "application/json"))),
                sentAt, Duration.ofMillis(1));
    }

    @Override
    public void holdFor(Duration howLong) {
        holds.add(howLong);
        latestHold = now();
        whenHeld.run();
    }

    @Override
    public void dropWhatIsHeld() {
        dropped.incrementAndGet();
        stoppedSendingAt.set(now());
    }

    @Override
    public Duration untilItsTurn() {
        if (between.isZero() || everySend.isEmpty()) {
            return Duration.ZERO;
        }
        Duration left = lastSent.get().plus(between).minus(now());
        return left.isNegative() ? Duration.ZERO : left;
    }

    @Override
    public EngineStatistics statistics() {
        if (idleGrows) {
            Duration since = now();
            return new EngineStatistics(sent.get(), since, since,
                    Duration.ofMillis(sent.get()), mostAtOnce.get(), WORK_AHEAD);
        }
        return new EngineStatistics(sent.get(), Duration.ofSeconds(1), Duration.ZERO,
                Duration.ofMillis(sent.get()), mostAtOnce.get(), WORK_AHEAD);
    }

    @Override
    public void close() {
    }
}
