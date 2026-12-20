/*
 * Copyright 2026 ISA Research Group, Universidad de Sevilla.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.restest.exec;

import io.restest.core.exec.EngineSettings;
import io.restest.core.exec.EngineStatistics;
import io.restest.core.exec.HttpEngine;
import io.restest.core.execution.Header;
import io.restest.core.execution.HttpRequestRecord;
import io.restest.core.execution.HttpResponseRecord;
import io.restest.core.execution.Interaction;
import io.restest.core.execution.InteractionOutcome;
import io.restest.core.execution.Payload;
import io.restest.core.execution.StatusLine;
import io.restest.core.execution.TestCase;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.net.SocketTimeoutException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.LongSupplier;
import okhttp3.ConnectionPool;
import okhttp3.HttpUrl;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.ResponseBody;

/**
 * The {@link HttpEngine} built on OkHttp. Its methods may be called from any number of threads.
 * {@link #sendAsync} sends each request on a virtual thread of its own, {@link #send} on the
 * calling thread. A failure of the network, or a request OkHttp cannot build, comes back as an
 * interaction, never as an exception.
 *
 * <p>The request is recorded as it left, with the headers OkHttp added, or as given if it never
 * left. A reply OkHttp decompresses is recorded decompressed, without {@code Content-Encoding} and
 * {@code Content-Length}.
 */
public final class OkHttpEngine implements HttpEngine {

    private static final int READ_BUFFER_BYTES = 8192;

    private final EngineSettings settings;
    private final OkHttpClient client;
    private final ExecutorService senders;
    private final EngineActivity activity;
    private final ConcurrencyLimiter limiter;
    private final LongSupplier nanoTime;
    private final AtomicBoolean closed = new AtomicBoolean();

    /** An engine with {@link EngineSettings#defaults()}. */
    public OkHttpEngine() {
        this(EngineSettings.defaults());
    }

    public OkHttpEngine(EngineSettings settings) {
        this(settings, System::nanoTime);
    }

    OkHttpEngine(EngineSettings settings, LongSupplier nanoTime) {
        this.settings = Objects.requireNonNull(settings, "settings");
        this.nanoTime = Objects.requireNonNull(nanoTime, "nanoTime");
        this.limiter = new ConcurrencyLimiter(settings, nanoTime);
        this.activity = new EngineActivity(nanoTime, limiter::nextTurnNanos);
        this.senders = Executors.newThreadPerTaskExecutor(
                Thread.ofVirtual().name("restest-request-", 0).factory());
        this.client = new OkHttpClient.Builder()
                .connectTimeout(settings.connectTimeout())
                .readTimeout(settings.readTimeout())
                .writeTimeout(settings.writeTimeout())
                // The read timeout restarts with every read, so a reply that trickles never
                // reaches it. The call timeout spans the whole call, to the last byte of the reply.
                .callTimeout(settings.callTimeout())
                .followRedirects(settings.followRedirects())
                .followSslRedirects(settings.followRedirects())
                // A failed attempt may have reached the API: a retry could send it twice.
                .retryOnConnectionFailure(false)
                // One idle connection kept per request that can be in flight. With fewer, as with
                // the default of five, connections are closed and opened again, which against a
                // fast API uses up the local ports.
                .connectionPool(new ConnectionPool(settings.maxConcurrency(), 5, TimeUnit.MINUTES))
                .socketFactory(ConnectionsTheApiCloses.sockets())
                .addNetworkInterceptor(new WireCapture())
                .addNetworkInterceptor(new ConnectionsTheApiCloses())
                .build();
    }

    @Override
    public CompletableFuture<Interaction> sendAsync(TestCase testCase, HttpRequestRecord request) {
        Objects.requireNonNull(testCase, "testCase");
        Objects.requireNonNull(request, "request");
        refuseIfClosed();
        limiter.handedOver();
        try {
            return CompletableFuture.supplyAsync(() -> sendAccepted(testCase, request), senders);
        } catch (RejectedExecutionException e) {
            // close() from another thread, between the check above and here.
            limiter.notGoing();
            throw new IllegalStateException(
                    "this engine is closed and cannot send anything else", e);
        }
    }

    @Override
    public Interaction send(TestCase testCase, HttpRequestRecord request) {
        Objects.requireNonNull(testCase, "testCase");
        Objects.requireNonNull(request, "request");
        refuseIfClosed();
        limiter.handedOver();
        return sendAccepted(testCase, request);
    }

    // No check of closed: a request accepted before close() gets no slot after it, and comes back
    // as never sent.
    private Interaction sendAccepted(TestCase testCase, HttpRequestRecord request) {
        WireCapture.Slot slot = new WireCapture.Slot(request);
        Request outgoing;
        try {
            outgoing = build(request, slot);
        } catch (RuntimeException e) {
            limiter.notGoing();
            activity.requestNeverSent();
            return Interaction.transportFailure(testCase, request,
                    "the request could not be assembled, so nothing was sent: " + reason(e),
                    Instant.now(), Duration.ZERO);
        }

        try {
            if (!limiter.acquire()) {
                activity.requestNeverSent();
                return Interaction.transportFailure(testCase, request,
                        "the run stopped sending before this request went out", Instant.now(),
                        Duration.ZERO);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            activity.requestNeverSent();
            return Interaction.transportFailure(testCase, request,
                    "the run was interrupted before this request was sent", Instant.now(),
                    Duration.ZERO);
        }

        activity.requestStarted();
        Interaction interaction = null;
        try {
            interaction = attempt(testCase, request, outgoing, slot);
            return interaction;
        } finally {
            Duration elapsed = interaction == null ? Duration.ZERO : interaction.elapsed();
            activity.requestFinished(elapsed);
            limiter.release();
            if (interaction != null) {
                limiter.observe(elapsed.toNanos(), !interaction.isAnswered());
            }
        }
    }

    @Override
    public EngineStatistics statistics() {
        return activity.snapshot(limiter.limit());
    }

    @Override
    public void holdFor(Duration howLong) {
        limiter.holdFor(Objects.requireNonNull(howLong, "howLong"));
    }

    @Override
    public void dropWhatIsHeld() {
        limiter.dropWhatIsHeld();
    }

    @Override
    public Duration untilItsTurn() {
        return limiter.untilItsTurn();
    }

    int connectionsKept() {
        return client.connectionPool().connectionCount();
    }

    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) {
            return;
        }
        limiter.close();
        senders.shutdown();
        client.dispatcher().executorService().shutdown();
        client.connectionPool().evictAll();
    }

    private void refuseIfClosed() {
        if (closed.get()) {
            throw new IllegalStateException("this engine is closed and cannot send anything else");
        }
    }

    private Interaction attempt(TestCase testCase, HttpRequestRecord asked, Request outgoing,
            WireCapture.Slot slot) {
        Instant sentAt = Instant.now();
        long startedAtNanos = nanoTime.getAsLong();
        try (Response response = client.newCall(outgoing).execute()) {
            StatusLine statusLine = statusLineOf(response);
            List<Header> headers = headersOf(response);
            Reply reply = read(response.body());
            if (reply.failure() != null) {
                return Interaction.malformedResponse(testCase, slot.sent(),
                        new InteractionOutcome.MalformedResponse(reply.failure(),
                                Optional.of(statusLine), headers, reply.payload()),
                        sentAt, since(startedAtNanos));
            }
            return Interaction.answered(testCase, slot.sent(),
                    new HttpResponseRecord(statusLine, headers, reply.payload()), sentAt,
                    since(startedAtNanos));
        } catch (IOException | RuntimeException e) {
            return Interaction.transportFailure(testCase, slot.sent(), reason(e),
                    timedOutWaitingFor(e, slot.awaitingAReply()), sentAt, since(startedAtNanos));
        }
    }

    /**
     * Which wait ran out, if the failure is a timeout: a {@link SocketTimeoutException}, or an
     * {@link InterruptedIOException} on a thread not interrupted, as OkHttp throws when the call
     * timeout runs out. An interrupted thread gets the same exception from OkHttp, and an
     * interruption is not the API being slow.
     *
     * @param awaitingAReply whether a connection was open with no status line and headers back yet
     * @return {@code REPLY} if awaiting a reply, else {@code CONNECTION}; empty for other failures
     */
    static Optional<InteractionOutcome.TransportFailure.Wait> timedOutWaitingFor(
            Exception failure, boolean awaitingAReply) {
        boolean timedOut = failure instanceof SocketTimeoutException
                || failure instanceof InterruptedIOException
                        && !Thread.currentThread().isInterrupted();
        if (!timedOut) {
            return Optional.empty();
        }
        return Optional.of(awaitingAReply ? InteractionOutcome.TransportFailure.Wait.REPLY
                : InteractionOutcome.TransportFailure.Wait.CONNECTION);
    }

    // failure is null when the body was read to its end.
    private record Reply(Optional<Payload> payload, String failure) {
    }

    private Reply read(ResponseBody body) {
        boolean typeDeclared = body.contentType() != null;
        String mediaType = typeDeclared ? body.contentType().toString() : Payload.UNKNOWN_MEDIA_TYPE;
        ByteArrayOutputStream kept = new ByteArrayOutputStream();
        byte[] buffer = new byte[READ_BUFFER_BYTES];
        long deliveredBytes = 0;
        long maxRetainedBytes = settings.maxRetainedResponseBytes();
        try (InputStream bodyStream = body.byteStream()) {
            int readBytes;
            while ((readBytes = bodyStream.read(buffer)) != -1) {
                deliveredBytes += readBytes;
                long roomBytes = maxRetainedBytes - kept.size();
                if (roomBytes > 0) {
                    kept.write(buffer, 0, (int) Math.min(readBytes, roomBytes));
                }
            }
        } catch (IOException e) {
            return new Reply(payload(kept, deliveredBytes, mediaType, typeDeclared),
                    "the reply stopped after " + deliveredBytes + " bytes: " + reason(e));
        }
        return new Reply(payload(kept, deliveredBytes, mediaType, typeDeclared), null);
    }

    private static Optional<Payload> payload(ByteArrayOutputStream kept, long deliveredBytes,
            String mediaType, boolean typeDeclared) {
        if (deliveredBytes == 0) {
            return typeDeclared ? Optional.of(Payload.empty(mediaType)) : Optional.empty();
        }
        byte[] retained = kept.toByteArray();
        return Optional.of(deliveredBytes > retained.length
                ? Payload.partial(retained, mediaType, deliveredBytes)
                : Payload.of(retained, mediaType));
    }

    private Request build(HttpRequestRecord request, WireCapture.Slot slot) {
        HttpUrl url = HttpUrl.parse(request.url());
        if (url == null) {
            throw new IllegalArgumentException(
                    "'" + request.url() + "' is not an address this engine can send a request to");
        }
        Request.Builder outgoing = new Request.Builder()
                .url(url)
                .tag(WireCapture.Slot.class, slot);
        request.headers().forEach(header -> outgoing.addHeader(header.name(), header.value()));
        if (request.headerValues("User-Agent").isEmpty()) {
            outgoing.header("User-Agent", settings.userAgent());
        }
        return outgoing.method(request.method().name(), bodyOf(request)).build();
    }

    private static RequestBody bodyOf(HttpRequestRecord request) {
        if (request.body().isPresent()) {
            Payload payload = request.body().get();
            return RequestBody.create(payload.content(), MediaType.parse(payload.mediaType()));
        }
        // OkHttp refuses POST, PUT and PATCH without a body.
        return switch (request.method()) {
            case POST, PUT, PATCH -> RequestBody.create(new byte[0], null);
            default -> null;
        };
    }

    private static StatusLine statusLineOf(Response response) {
        String reason = response.message();
        return new StatusLine(response.code(),
                reason.isBlank() ? Optional.empty() : Optional.of(reason),
                Optional.of(response.protocol().toString()));
    }

    private static List<Header> headersOf(Response response) {
        okhttp3.Headers received = response.headers();
        List<Header> headers = new ArrayList<>(received.size());
        for (int i = 0; i < received.size(); i++) {
            headers.add(Header.of(received.name(i), received.value(i)));
        }
        return headers;
    }

    private Duration since(long startedAtNanos) {
        return Duration.ofNanos(Math.max(0, nanoTime.getAsLong() - startedAtNanos));
    }

    private static String reason(Throwable failure) {
        String message = failure.getMessage();
        return message == null || message.isBlank()
                ? failure.getClass().getSimpleName()
                : failure.getClass().getSimpleName() + ": " + message;
    }
}
