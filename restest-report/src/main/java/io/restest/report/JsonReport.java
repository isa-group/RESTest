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
package io.restest.report;

import io.restest.core.auth.Place;
import io.restest.core.event.RunEvent;
import io.restest.core.event.RunListener;
import io.restest.core.event.Unauthorized;
import io.restest.core.event.Waited;
import io.restest.core.exec.EngineStatistics;
import io.restest.core.execution.Interaction;
import io.restest.core.execution.InteractionId;
import io.restest.core.json.InteractionDocument;
import io.restest.core.json.JsonText;
import io.restest.core.json.JsonValue;
import io.restest.core.model.Operation;
import io.restest.core.model.OperationId;
import io.restest.core.model.SpecificationIssue;
import io.restest.core.oracle.FaultCategory;
import io.restest.core.oracle.FaultReading;
import io.restest.core.oracle.Finding;
import io.restest.core.oracle.Severity;
import io.restest.core.oracle.WfcFault;
import io.restest.core.settings.ReportSettings;
import io.restest.core.settings.Settings;
import io.restest.core.settings.SettingsInEffect;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Stream;

/**
 * Writes a run as a JSON report to the file it is given when the run finishes, or keeps it in
 * memory.
 *
 * <p>Every fault is counted: by kind, by kind and class of status code, and by operation and kind.
 * The first faults of each kind on each operation are written out whole, as many as
 * {@link ReportSettings} allows, and the rest only counted; the file states those limits. Every
 * operation the document describes is listed with its {@link OperationState}, and the run's
 * {@link Verdict} is worked out by the rule of the exit code. The file is written under a temporary
 * name and then renamed, so that a file under its own name is whole.
 */
public final class JsonReport implements RunListener {

    private record KindAndStatusClass(int code, String statusClass) {
    }

    // Keyed by code, not by FaultCategory: an oracle may make a new category object for each fault.
    private record KindOnOperation(OperationId operation, int code) {
    }

    private static final class KindTally {

        private final FaultCategory category;
        private int count;
        private int writtenInFull;
        private Instant firstSeenAt;
        private Instant lastSeenAt;

        KindTally(FaultCategory category) {
            this.category = category;
        }

        void note(Instant when) {
            count++;
            if (firstSeenAt == null || when.isBefore(firstSeenAt)) {
                firstSeenAt = when;
            }
            if (lastSeenAt == null || when.isAfter(lastSeenAt)) {
                lastSeenAt = when;
            }
        }
    }

    /**
     * What the command that started the run was handed beyond its settings. It holds no command
     * line, which can carry a key that nothing would hide.
     *
     * @param plan the plan as named on the command line, or empty for the plan RESTest carries
     * @param settingsFile the file of settings as named on the command line, or empty for none
     * @param stored whether every request and reply is kept, in a file beside the report
     * @param keysNotGiven each key the document asks for that nobody handed over
     * @param keysHeld where each key handed over goes, for the operations the run can test; written
     *     when the API refused the opening lap
     */
    public record Invocation(Optional<String> plan, Optional<String> settingsFile, boolean stored,
            List<KeyNotGiven> keysNotGiven, List<Place> keysHeld) {

        public Invocation {
            Objects.requireNonNull(plan, "plan");
            Objects.requireNonNull(settingsFile, "settingsFile");
            keysNotGiven = List.copyOf(keysNotGiven);
            keysHeld = List.copyOf(keysHeld);
        }

        /** The same, for a run handed no key. */
        public Invocation(Optional<String> plan, Optional<String> settingsFile, boolean stored,
                List<KeyNotGiven> keysNotGiven) {
            this(plan, settingsFile, stored, keysNotGiven, List.of());
        }

        /** A run started with nothing beyond its settings: RESTest's own plan, kept nowhere. */
        public static Invocation none() {
            return new Invocation(Optional.empty(), Optional.empty(), false, List.of());
        }
    }

    /**
     * A key the document asks for that nobody handed over.
     *
     * @param scheme the name the document gives the key
     * @param place where it would go in a request
     * @param operations how many of the operations the run can test ask for it
     */
    public record KeyNotGiven(String scheme, Place place, long operations) {

        public KeyNotGiven {
            Objects.requireNonNull(scheme, "scheme");
            Objects.requireNonNull(place, "place");
        }
    }

    private final Optional<Path> file;
    private final Clock clock;
    private final Invocation invocation;

    // Not bounded by a setting: one entry per operation and kind found, however long the run.
    private final Map<KindOnOperation, KindTally> tallies = new LinkedHashMap<>();
    private final FaultTally faults = new FaultTally();
    private final List<JsonValue> writeUps = new ArrayList<>();
    private final Map<KindAndStatusClass, Integer> faultsByStatus = new LinkedHashMap<>();
    private final ServerErrors serverErrors = new ServerErrors();
    private final NotChecked notChecked = new NotChecked();
    private final Map<Integer, Integer> repliesByStatus = new LinkedHashMap<>();
    private int attemptsWithNothingWrong;

    // The faults of an attempt are delivered before the next attempt, so an attempt is finished
    // when the next one arrives. A fault is matched to it by identifier.
    private InteractionId beingJudged;
    private boolean somethingWrongWithIt;

    // Attempts on each operation, in the order first sent to, by class of status code.
    private final Map<OperationId, Map<String, Integer>> sentTo = new LinkedHashMap<>();
    private int answered;
    private List<Operation> described = List.of();
    private List<SpecificationIssue> issues = List.of();
    private final Set<OperationId> setAside = new LinkedHashSet<>();
    private final List<RunEvent.OperationSkipped> skipped = new ArrayList<>();
    private final List<RunEvent.DictionaryRead> dictionariesRead = new ArrayList<>();
    private final List<RunEvent.DictionaryRefused> dictionariesRefused = new ArrayList<>();
    private String api = "";
    private String baseUrl = "";
    private int attempts;
    private Duration elapsed = Duration.ZERO;
    private EngineStatistics engine = EngineStatistics.none();
    private boolean cutShort;
    private Optional<Unauthorized> unauthorized = Optional.empty();
    private Optional<Waited> waited = Optional.empty();
    private JsonValue built;
    private String text;
    private final Phases phases = new Phases();
    private final Timeline timeline;

    private final ReportSettings limits;
    private final SettingsInEffect configuration;

    private JsonReport(Optional<Path> file, Clock clock, SettingsInEffect configuration,
            Invocation invocation) {
        this.file = file;
        this.clock = clock;
        this.configuration = configuration;
        this.invocation = invocation;
        this.limits = configuration.settings().report();
        this.timeline = new Timeline(limits.timelineIntervals());
    }

    /** A report written to this file, with the settings RESTest ships. */
    public static JsonReport to(Path file) {
        return to(file, SettingsInEffect.of(Settings.defaults()));
    }

    /**
     * A report written to this file, for a run handed nothing beyond its settings.
     *
     * @param configuration the run's settings: the report reads its limits from them and writes
     *     every one into the file
     */
    public static JsonReport to(Path file, SettingsInEffect configuration) {
        return to(file, configuration, Invocation.none());
    }

    /** The same, with what else the command that started the run was handed. */
    public static JsonReport to(Path file, SettingsInEffect configuration,
            Invocation invocation) {
        return new JsonReport(Optional.of(Objects.requireNonNull(file, "file")), Clock.systemUTC(),
                Objects.requireNonNull(configuration, "configuration"),
                Objects.requireNonNull(invocation, "invocation"));
    }

    /**
     * The temporary name of a report file, this report's or the page of {@link HtmlReport}, before
     * it is renamed to {@code file}. A process ended while writing leaves it behind, so whoever
     * clears a directory for a new run has to clear it too.
     */
    public static Path whileBeingWritten(Path file) {
        return WholeFile.whileBeingWritten(file);
    }

    /** A report kept in memory and written to no file. */
    public static JsonReport inMemory() {
        return inMemory(Clock.systemUTC());
    }

    /** The same, with the clock that gives {@code createdAt}. */
    public static JsonReport inMemory(Clock clock) {
        return inMemory(clock, SettingsInEffect.of(Settings.defaults()));
    }

    /** The same, with the run's settings. */
    public static JsonReport inMemory(Clock clock, SettingsInEffect configuration) {
        return inMemory(clock, configuration, Invocation.none());
    }

    /** The same, with what else the command was handed. */
    public static JsonReport inMemory(Clock clock, SettingsInEffect configuration,
            Invocation invocation) {
        return new JsonReport(Optional.empty(), Objects.requireNonNull(clock, "clock"),
                Objects.requireNonNull(configuration, "configuration"),
                Objects.requireNonNull(invocation, "invocation"));
    }

    /** The report, once the run has finished; empty before. */
    public Optional<JsonValue> document() {
        return Optional.ofNullable(built);
    }

    /** The report as the text written to the file, once the run has finished; empty before. */
    public Optional<String> asText() {
        return Optional.ofNullable(text);
    }

    @Override
    public void on(RunEvent event) {
        phases.on(event);
        timeline.on(event);
        switch (event) {
            case RunEvent.RunStarted started -> {
                api = started.api();
                baseUrl = started.baseUrl();
            }
            case RunEvent.DocumentRead read -> {
                described = read.operations();
                issues = read.issues();
            }
            case RunEvent.OperationSkipped skip -> skipped.add(skip);
            case RunEvent.OperationSetAside aside -> setAside.add(aside.operation());
            case RunEvent.DictionaryRead read -> dictionariesRead.add(read);
            case RunEvent.DictionaryRefused refused -> dictionariesRefused.add(refused);
            case RunEvent.InteractionCompleted completed -> noteAttempt(completed.interaction());
            case RunEvent.FaultFound found -> noteFault(found.finding());
            case RunEvent.ReplyNotJudged notJudged -> notChecked.note(notJudged);
            case RunEvent.RunFinished finished -> {
                // The last attempt: no next one arrives to finish it.
                finishAttempt();
                elapsed = finished.elapsed();
                engine = finished.engine();
                cutShort = finished.cutShort();
                unauthorized = finished.unauthorized();
                waited = finished.waited();
                writeReport();
            }
            case RunEvent.TestCasePlanned ignored -> {
                // Counted by phases, above.
            }
            case RunEvent.PhaseStarted ignored -> {
                // Counted by phases, above.
            }
            case RunEvent.PhaseFinished ignored -> {
                // Counted by phases, above.
            }
        }
    }

    private void noteAttempt(Interaction interaction) {
        attempts++;
        if (interaction.isAnswered()) {
            answered++;
        }
        finishAttempt();
        beingJudged = interaction.id();
        somethingWrongWithIt = false;
        sentTo.computeIfAbsent(interaction.testCase().operation(), ignored -> new LinkedHashMap<>())
                .merge(StatusClass.of(interaction), 1, Integer::sum);
        interaction.statusCode().ifPresent(status -> repliesByStatus.merge(status, 1, Integer::sum));
        serverErrors.note(interaction);
    }

    private void finishAttempt() {
        if (beingJudged != null && !somethingWrongWithIt) {
            attemptsWithNothingWrong++;
        }
        beingJudged = null;
    }

    private void noteFault(Finding finding) {
        faults.note(finding);
        KindTally tally = tallies.computeIfAbsent(
                new KindOnOperation(finding.operation(), finding.category().code()),
                ignored -> new KindTally(finding.category()));
        tally.note(finding.interaction().sentAt());
        faultsByStatus.merge(
                new KindAndStatusClass(finding.category().code(),
                        StatusClass.of(finding.interaction())),
                1, Integer::sum);
        if (finding.interactionId().equals(beingJudged)) {
            somethingWrongWithIt = true;
        }
        writeUp(finding, tally);
    }

    private void writeUp(Finding finding, KindTally tally) {
        if (tally.writtenInFull >= limits.writeUpsPerOperationAndKind()
                || writeUps.size() >= limits.writeUpsInTotal()) {
            // Not turned into JSON at all, so a fault past the limits costs almost nothing.
            return;
        }
        writeUps.add(findingOf(finding));
        tally.writtenInFull++;
    }

    private void writeReport() {
        built = build();
        text = JsonText.write(built);
        file.ifPresent(path -> WholeFile.write(path, "the report", out -> out.write(text)));
    }

    // Members in the order given: the order of Map.of changes from one process to the next.
    private static JsonValue pair(String firstName, JsonValue first, String secondName,
            JsonValue second) {
        Map<String, JsonValue> members = new LinkedHashMap<>();
        members.put(firstName, first);
        members.put(secondName, second);
        return JsonValue.object(members);
    }

    private JsonValue build() {
        Map<String, JsonValue> report = new LinkedHashMap<>();
        report.put("tool", pair("name", JsonValue.of("RESTest"),
                "version", JsonValue.of(toolVersion())));
        report.put("faultCatalogue", pair("name", JsonValue.of(WfcFault.CATALOGUE_NAME),
                "version", JsonValue.of(WfcFault.CATALOGUE_VERSION)));
        report.put("createdAt", JsonValue.of(clock.instant().toString()));
        report.put("api", pair("title", JsonValue.of(api), "baseUrl", JsonValue.of(baseUrl)));
        report.put("run", run());
        report.put("cutShort", JsonValue.of(cutShort));
        report.put("verdict", JsonValue.of(verdict().word()));
        report.put("unauthorized", unauthorizedStop());
        report.put("toldToWait", toldToWait());
        report.put("totals", totals());
        report.put("operations", operations());
        report.put("skippedOperations", skippedOperations());
        report.put("documentIssues", documentIssues());
        report.put("keysNotGiven", keysNotGiven());
        report.put("notChecked", notChecked());
        report.put("dictionaries", dictionaries());
        report.put("limits", limits());
        report.put("settings", settings());
        report.put("engine", engineStatistics());
        report.put("phases", phases());
        report.put("timeline", timeline());
        report.put("replies", replies());
        report.put("serverErrors", serverErrors());
        report.put("faultsByCategory", faultsByCategory());
        report.put("faultsByStatus", faultsByStatus());
        report.put("faultsByOperation", faultsByOperation());
        report.put("findings", JsonValue.array(List.copyOf(writeUps)));
        return JsonValue.object(report);
    }

    private JsonValue faultsByCategory() {
        return JsonValue.array(faults.kinds().stream()
                .map(kind -> {
                    Map<String, JsonValue> counted = new LinkedHashMap<>(((JsonValue.JsonObject)
                            categoryOf(kind.category())).members());
                    // The advice is written once per kind, not in each write-up of a fault.
                    kind.reading().advice()
                            .ifPresent(advice -> counted.put("advice", JsonValue.of(advice)));
                    counted.put("count", JsonValue.of(kind.count()));
                    return (JsonValue) JsonValue.object(counted);
                })
                .toList());
    }

    private JsonValue faultsByOperation() {
        return JsonValue.array(tallies.entrySet().stream()
                .map(entry -> {
                    KindOnOperation kind = entry.getKey();
                    KindTally tally = entry.getValue();
                    Map<String, JsonValue> row = new LinkedHashMap<>();
                    row.put("operation", JsonValue.of(kind.operation().value()));
                    putFaultKind(row, tally.category);
                    row.put("count", JsonValue.of(tally.count));
                    row.put("writtenInFull", JsonValue.of(tally.writtenInFull));
                    row.put("countedOnly", JsonValue.of(tally.count - tally.writtenInFull));
                    row.put("firstSeenAt", JsonValue.of(tally.firstSeenAt.toString()));
                    row.put("lastSeenAt", JsonValue.of(tally.lastSeenAt.toString()));
                    return (JsonValue) JsonValue.object(row);
                })
                .toList());
    }

    private JsonValue run() {
        Map<String, JsonValue> run = new LinkedHashMap<>();
        run.put("plan", orNull(invocation.plan()));
        run.put("settingsFile", orNull(invocation.settingsFile()));
        run.put("stored", JsonValue.of(invocation.stored()));
        return JsonValue.object(run);
    }

    private static JsonValue orNull(Optional<String> text) {
        return text.<JsonValue>map(JsonValue::of).orElse(JsonValue.NULL);
    }

    // By Verdict.of, as the exit code is. A request the run stopped waiting for is no attempt
    // here: if it stopped waiting for every one, this is nothingTested where the exit code takes
    // nothingAnswered, both ending with 3.
    private Verdict verdict() {
        return Verdict.of(Verdict.Stop.of(cutShort, unauthorized.isPresent()), attempts, answered,
                faults.count(Severity.ERROR), faults.count(Severity.WARNING),
                configuration.settings().checks().failOnWarnings());
    }

    private JsonValue unauthorizedStop() {
        return unauthorized.<JsonValue>map(stop -> {
            Map<String, JsonValue> row = new LinkedHashMap<>();
            row.put("at", JsonValue.of(stop.at().toString()));
            row.put("lapRequests", JsonValue.of(stop.lapRequests()));
            row.put("keysHeld", JsonValue.array(invocation.keysHeld().stream()
                    .map(place -> pair("in", JsonValue.of(place.where().reportWord()),
                            "name", JsonValue.of(place.name())))
                    .toList()));
            return JsonValue.object(row);
        }).orElse(JsonValue.NULL);
    }

    private JsonValue toldToWait() {
        return waited.<JsonValue>map(said -> {
            Map<String, JsonValue> block = new LinkedHashMap<>();
            block.put("idle", JsonValue.of(said.idle().toString()));
            block.put("wholeApi", pair("times", JsonValue.of(said.wholeApi().times()),
                    "waited", JsonValue.of(said.wholeApi().waited().toString())));
            block.put("operations", JsonValue.array(said.operations().stream()
                    .map(each -> {
                        Map<String, JsonValue> row = new LinkedHashMap<>();
                        row.put("operation", JsonValue.of(each.operation().value()));
                        row.put("times", JsonValue.of(each.times()));
                        row.put("stated", JsonValue.of(each.stated()));
                        row.put("waited", JsonValue.of(each.waited().toString()));
                        row.put("turnsSkipped", JsonValue.of(each.turnsSkipped()));
                        return (JsonValue) JsonValue.object(row);
                    })
                    .toList()));
            return JsonValue.object(block);
        }).orElse(JsonValue.NULL);
    }

    // Those read first, then those skipped, then any other a request went to, so that the requests
    // written add up to the totals.
    private JsonValue operations() {
        Map<OperationId, String> whyNot = new LinkedHashMap<>();
        skipped.forEach(skip -> whyNot.putIfAbsent(skip.operation(), skip.reason()));
        List<JsonValue> rows = new ArrayList<>();
        Set<OperationId> written = new HashSet<>();
        for (Operation operation : described) {
            rows.add(operation(operation.id(), Optional.of(operation), whyNot));
            written.add(operation.id());
        }
        Stream.concat(whyNot.keySet().stream(), sentTo.keySet().stream())
                .filter(written::add)
                .forEach(id -> rows.add(operation(id, Optional.empty(), whyNot)));
        return JsonValue.array(rows);
    }

    private JsonValue operation(OperationId id, Optional<Operation> read,
            Map<OperationId, String> whyNot) {
        Map<String, JsonValue> row = new LinkedHashMap<>();
        row.put("operation", JsonValue.of(id.value()));
        read.ifPresent(operation -> {
            row.put("method", JsonValue.of(operation.method().name()));
            row.put("path", JsonValue.of(operation.path()));
            operation.summary().ifPresent(summary -> row.put("summary", JsonValue.of(summary)));
        });
        Map<String, Integer> byClass = sentTo.getOrDefault(id, Map.of());
        OperationState state = sentTo.containsKey(id) ? OperationState.TESTED
                : whyNot.containsKey(id) ? OperationState.COULD_NOT_BE_TESTED
                : setAside.contains(id) ? OperationState.LEFT_ALONE_BY_THE_PLAN
                : OperationState.NOT_REACHED;
        row.put("state", JsonValue.of(state.word()));
        if (state == OperationState.COULD_NOT_BE_TESTED) {
            row.put("reason", JsonValue.of(whyNot.get(id)));
        }
        row.put("requests", JsonValue.of(byClass.values().stream().mapToInt(Integer::intValue).sum()));
        row.put("replies", JsonValue.object(Map.of("byClass", byClass(byClass))));
        return JsonValue.object(row);
    }

    private JsonValue documentIssues() {
        return JsonValue.array(issues.stream()
                .map(issue -> {
                    Map<String, JsonValue> row = new LinkedHashMap<>();
                    row.put("location", JsonValue.of(issue.location()));
                    row.put("message", JsonValue.of(issue.message()));
                    issue.operation().ifPresent(operation ->
                            row.put("operation", JsonValue.of(operation.value())));
                    row.put("effect", JsonValue.of(issue.effect().word()));
                    return (JsonValue) JsonValue.object(row);
                })
                .toList());
    }

    private JsonValue keysNotGiven() {
        return JsonValue.array(invocation.keysNotGiven().stream()
                .map(key -> {
                    Map<String, JsonValue> row = new LinkedHashMap<>();
                    row.put("scheme", JsonValue.of(key.scheme()));
                    row.put("in", JsonValue.of(key.place().where().reportWord()));
                    row.put("name", JsonValue.of(key.place().name()));
                    row.put("operations", JsonValue.of(key.operations()));
                    return (JsonValue) JsonValue.object(row);
                })
                .toList());
    }

    private JsonValue skippedOperations() {
        return JsonValue.array(skipped.stream()
                .map(skip -> pair("operation", JsonValue.of(skip.operation().value()),
                        "reason", JsonValue.of(skip.reason())))
                .toList());
    }

    private JsonValue notChecked() {
        return JsonValue.array(notChecked.lines().stream()
                .map(line -> {
                    Map<String, JsonValue> row = new LinkedHashMap<>();
                    putKind(row, line.check().kind());
                    row.put("what", JsonValue.of(line.check().what()));
                    row.put("reason", JsonValue.of(line.check().why().word()));
                    row.put("why", JsonValue.of(line.check().why().inWords()));
                    row.put("replies", JsonValue.of(line.replies()));
                    row.put("operations", JsonValue.array(line.operations().entrySet().stream()
                            .map(operation -> pair("operation",
                                    JsonValue.of(operation.getKey().value()),
                                    "replies", JsonValue.of(operation.getValue())))
                            .toList()));
                    return (JsonValue) JsonValue.object(row);
                })
                .toList());
    }

    private JsonValue dictionaries() {
        return pair("read", JsonValue.array(dictionariesRead.stream()
                        .map(read -> pair("name", JsonValue.of(read.name()),
                                "from", JsonValue.of(read.from())))
                        .toList()),
                "refused", JsonValue.array(dictionariesRefused.stream()
                        .map(refused -> pair("from", JsonValue.of(refused.from()),
                                "reason", JsonValue.of(refused.reason())))
                        .toList()));
    }

    private JsonValue limits() {
        Map<String, JsonValue> members = new LinkedHashMap<>();
        members.put("writeUpsPerOperationAndKind",
                JsonValue.of(limits.writeUpsPerOperationAndKind()));
        members.put("writeUpsInTotal", JsonValue.of(limits.writeUpsInTotal()));
        members.put("mostBodyBytesKept", JsonValue.of(limits.mostBodyBytesKept()));
        return JsonValue.object(members);
    }

    private JsonValue settings() {
        return JsonValue.array(configuration.rows().stream()
                .map(row -> {
                    Map<String, JsonValue> stated = new LinkedHashMap<>();
                    stated.put("key", JsonValue.of(row.key().fullName()));
                    stated.put("value", JsonValue.of(row.value()));
                    stated.put("source", JsonValue.of(row.source().written()));
                    return (JsonValue) JsonValue.object(stated);
                })
                .toList());
    }

    private JsonValue replies() {
        Map<String, JsonValue> replies = new LinkedHashMap<>();
        replies.put("total", JsonValue.of(attempts));
        replies.put("withNothingWrong", JsonValue.of(attemptsWithNothingWrong));
        Map<String, Integer> everyReply = new LinkedHashMap<>();
        sentTo.values().forEach(operation ->
                operation.forEach((statusClass, count) ->
                        everyReply.merge(statusClass, count, Integer::sum)));
        replies.put("byClass", byClass(everyReply));
        replies.put("commonest", JsonValue.array(repliesByStatus.entrySet().stream()
                .sorted(Map.Entry.<Integer, Integer>comparingByValue().reversed())
                .limit(limits.commonestStatusCodesListed())
                .map(entry -> {
                    Map<String, JsonValue> row = new LinkedHashMap<>();
                    row.put("status", JsonValue.of(entry.getKey()));
                    row.put("count", JsonValue.of(entry.getValue()));
                    return (JsonValue) JsonValue.object(row);
                })
                .toList()));
        return JsonValue.object(replies);
    }

    private JsonValue serverErrors() {
        Map<String, JsonValue> counted = new LinkedHashMap<>();
        counted.put("operationsAnswering500",
                JsonValue.of(serverErrors.operationsAnswering500()));
        counted.put("operationsAnsweringAny5xx",
                JsonValue.of(serverErrors.operationsAnsweringAny5xx()));
        counted.put("countedOver", JsonValue.of("replies"));
        counted.put("distinctBy", JsonValue.of("operation"));
        return JsonValue.object(counted);
    }

    private JsonValue faultsByStatus() {
        return JsonValue.array(faultsByStatus.entrySet().stream()
                .map(entry -> {
                    Map<String, JsonValue> row = new LinkedHashMap<>();
                    putFaultKind(row, faults.kind(entry.getKey().code()).category());
                    row.put("statusClass", JsonValue.of(entry.getKey().statusClass()));
                    row.put("count", JsonValue.of(entry.getValue()));
                    return (JsonValue) JsonValue.object(row);
                })
                .toList());
    }

    private static void putKind(Map<String, JsonValue> row, FaultCategory category) {
        row.put("code", JsonValue.of(category.code()));
        row.put("id", JsonValue.of(category.id()));
        row.put("label", JsonValue.of(category.label()));
    }

    private static void putFaultKind(Map<String, JsonValue> row, FaultCategory category) {
        putKind(row, category);
        putReading(row, category);
    }

    private static void putReading(Map<String, JsonValue> row, FaultCategory category) {
        FaultReading reading = FaultReading.of(category);
        row.put("severity", JsonValue.of(reading.severity().word()));
        row.put("title", JsonValue.of(reading.title()));
    }

    private JsonValue totals() {
        Map<String, JsonValue> totals = new LinkedHashMap<>();
        totals.put("requests", JsonValue.of(attempts));
        totals.put("operations", JsonValue.of(sentTo.size()));
        totals.put("faults", JsonValue.of(faults.total()));
        totals.put("faultKinds", JsonValue.of(faults.kinds().size()));
        totals.put("operationsWithFaults", JsonValue.of(
                tallies.keySet().stream().map(KindOnOperation::operation).distinct().count()));
        totals.put("errors", JsonValue.of(faults.count(Severity.ERROR)));
        totals.put("warnings", JsonValue.of(faults.count(Severity.WARNING)));
        totals.put("operationsWithErrors", JsonValue.of(faults.operationsWith(Severity.ERROR)));
        totals.put("operationsWithWarnings", JsonValue.of(faults.operationsWith(Severity.WARNING)));
        totals.put("faultsWrittenInFull", JsonValue.of(writeUps.size()));
        totals.put("faultsCountedOnly", JsonValue.of(faults.total() - writeUps.size()));
        totals.put("elapsed", JsonValue.of(elapsed.toString()));
        return JsonValue.object(totals);
    }

    private JsonValue phases() {
        return JsonValue.array(phases.all().stream()
                .map(phase -> {
                    Map<String, JsonValue> row = new LinkedHashMap<>();
                    row.put("name", JsonValue.of(phase.name()));
                    row.put("startedAt", JsonValue.of(phase.startedAt().toString()));
                    row.put("finishedAt", JsonValue.of(phase.finishedAt().toString()));
                    row.put("elapsed", JsonValue.of(phase.elapsed().toString()));
                    row.put("cutShort", JsonValue.of(phase.cutShort()));
                    row.put("requests", JsonValue.of(phase.requests()));
                    row.put("operations", JsonValue.of(phase.operations()));
                    row.put("operationsAnswering2xx",
                            JsonValue.of(phase.operationsAnswering2xx()));
                    row.put("replies", JsonValue.object(Map.of("byClass",
                            byClass(phase.repliesByClass()))));
                    return (JsonValue) JsonValue.object(row);
                })
                .toList());
    }

    private JsonValue timeline() {
        Map<String, JsonValue> members = new LinkedHashMap<>();
        members.put("startedAt", JsonValue.of(timeline.startedAt().toString()));
        members.put("budget", JsonValue.of(timeline.budget().toString()));
        members.put("interval", JsonValue.of(timeline.interval().toString()));
        members.put("intervals", JsonValue.array(timeline.intervals().stream()
                .map(slice -> (JsonValue) JsonValue.object(Map.of("byClass", byClass(slice))))
                .toList()));
        return JsonValue.object(members);
    }

    private static JsonValue byClass(Map<String, Integer> counted) {
        Map<String, JsonValue> byClass = new LinkedHashMap<>();
        new TreeMap<>(counted).forEach((statusClass, count) ->
                byClass.put(statusClass, JsonValue.of(count)));
        return JsonValue.object(byClass);
    }

    private JsonValue engineStatistics() {
        Map<String, JsonValue> statistics = new LinkedHashMap<>();
        statistics.put("requestsSent", JsonValue.of(engine.requestsSent()));
        statistics.put("wallClock", JsonValue.of(engine.wallClock().toString()));
        statistics.put("idle", JsonValue.of(engine.idle().toString()));
        statistics.put("idleFraction", JsonValue.of(BigDecimal.valueOf(
                Math.round(engine.idleFraction() * 1000) / 1000.0)));
        statistics.put("idleKeepingToTheRate",
                JsonValue.of(engine.idleKeepingToTheRate().toString()));
        statistics.put("meanResponseTime", JsonValue.of(engine.meanResponseTime().toString()));
        statistics.put("peakConcurrency", JsonValue.of(engine.peakConcurrency()));
        statistics.put("concurrencyLimit", JsonValue.of(engine.concurrencyLimit()));
        return JsonValue.object(statistics);
    }

    private JsonValue findingOf(Finding finding) {
        Map<String, JsonValue> entry = new LinkedHashMap<>();
        entry.put("category", categoryOf(finding.category()));
        finding.context().ifPresent(context -> entry.put("context", JsonValue.of(context)));
        entry.put("operation", JsonValue.of(finding.operation().value()));
        entry.put("summary", JsonValue.of(finding.summary()));
        entry.put("details", JsonValue.array(
                finding.details().stream().map(JsonValue::of).map(JsonValue.class::cast).toList()));
        entry.put("curl", JsonValue.of(CurlCommand.of(finding.interaction().request())));
        finding.interaction().statusCode()
                .ifPresent(status -> entry.put("status", JsonValue.of(status)));
        entry.put("statusClass", JsonValue.of(StatusClass.of(finding.interaction())));
        entry.put("interaction",
                InteractionDocument.of(finding.interaction(), limits.mostBodyBytesKept()));
        return JsonValue.object(entry);
    }

    private static JsonValue categoryOf(FaultCategory category) {
        Map<String, JsonValue> members = new LinkedHashMap<>();
        members.put("code", JsonValue.of(category.code()));
        members.put("id", JsonValue.of(category.id()));
        members.put("descriptiveName", JsonValue.of(category.descriptiveName()));
        members.put("testCaseLabel", JsonValue.of(category.testCaseLabel()));
        members.put("label", JsonValue.of(category.label()));
        putReading(members, category);
        return JsonValue.object(members);
    }

    private static String toolVersion() {
        String version = JsonReport.class.getPackage().getImplementationVersion();
        return version == null ? "unknown" : version;
    }
}
