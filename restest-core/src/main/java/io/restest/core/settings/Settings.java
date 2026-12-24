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
package io.restest.core.settings;

import io.restest.core.exec.EngineSettings;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

/**
 * The settings of a run, grouped by what they are about. They say how the tool behaves. Which
 * operations are tested, and where their values come from, is in the plan.
 *
 * <p>Whoever starts a run builds them and passes them on, so two runs in one process can have
 * different ones.
 */
public record Settings(
        EngineSettings engine,
        ScheduleSettings schedule,
        GenerationSettings generation,
        MutationSettings mutation,
        SequenceSettings sequences,
        MemorySettings memory,
        DocumentSettings document,
        CheckSettings checks,
        ReportSettings report) {

    private static final Settings DEFAULTS = new Settings(
            EngineSettings.defaults(),
            ScheduleSettings.defaults(),
            GenerationSettings.defaults(),
            MutationSettings.defaults(),
            SequenceSettings.defaults(),
            MemorySettings.defaults(),
            DocumentSettings.defaults(),
            CheckSettings.defaults(),
            ReportSettings.defaults());

    public Settings {
        Objects.requireNonNull(engine, "engine");
        Objects.requireNonNull(schedule, "schedule");
        Objects.requireNonNull(generation, "generation");
        Objects.requireNonNull(mutation, "mutation");
        Objects.requireNonNull(sequences, "sequences");
        Objects.requireNonNull(memory, "memory");
        Objects.requireNonNull(document, "document");
        Objects.requireNonNull(checks, "checks");
        Objects.requireNonNull(report, "report");
    }

    public static Settings defaults() {
        return DEFAULTS;
    }

    /**
     * Builds settings from the values given, with the default for each of the rest. A few of the
     * rest follow a value given instead: with {@code engine.readTimeout} alone, at {@code 2m},
     * {@code engine.callTimeout} is {@code 4m}.
     *
     * <p>Whether the values are accepted does not depend on the order of the map.
     *
     * @param given the values by setting name, such as {@code engine.maxConcurrency}
     * @throws SettingsException if a name is not a setting, or a value cannot be used, alone or
     *     beside the others
     */
    public static Settings from(Map<String, String> given) {
        Objects.requireNonNull(given, "given");
        given.keySet().forEach(Settings::checkExists);
        Given typed = new Given(given);
        return new Settings(
                engineFrom(typed),
                scheduleFrom(typed),
                generationFrom(typed),
                mutationFrom(typed),
                sequencesFrom(typed),
                memoryFrom(typed),
                documentFrom(typed),
                checksFrom(typed),
                reportFrom(typed));
    }

    private static EngineSettings engineFrom(Given typed) {
        int fewest = typed.wholeNumber("engine.minConcurrency", DEFAULTS.engine.minConcurrency());
        int most = typed.wholeNumber("engine.maxConcurrency", DEFAULTS.engine.maxConcurrency());
        Optional<Duration> givenCallTimeout = typed.values().containsKey("engine.callTimeout")
                ? Optional.of(typed.lengthOfTime("engine.callTimeout",
                        DEFAULTS.engine.callTimeout()))
                : Optional.empty();
        Duration connect = typed.lengthOfTime("engine.connectTimeout",
                defaultWait(DEFAULTS.engine.connectTimeout(), givenCallTimeout));
        Duration read = typed.lengthOfTime("engine.readTimeout",
                defaultWait(DEFAULTS.engine.readTimeout(), givenCallTimeout));
        Duration write = typed.lengthOfTime("engine.writeTimeout",
                defaultWait(DEFAULTS.engine.writeTimeout(), givenCallTimeout));
        Duration callTimeout =
                givenCallTimeout.orElseGet(() -> defaultCallTimeout(connect, read, write));
        return group("engine", () -> new EngineSettings(
                connect,
                read,
                write,
                callTimeout,
                fewest,
                typed.wholeNumber("engine.initialConcurrency",
                        defaultInitialConcurrency(fewest, most)),
                most,
                typed.yesOrNo("engine.limitTheRate", defaultRateLimiting(typed.values())),
                typed.wholeNumber("engine.mostRequestsPerMinute",
                        DEFAULTS.engine.mostRequestsPerMinute()),
                typed.number("engine.slowdownFactor",
                        BigDecimal.valueOf(DEFAULTS.engine.slowdownFactor())).doubleValue(),
                typed.wholeNumberAsLong("engine.maxRetainedResponseBytes",
                        DEFAULTS.engine.maxRetainedResponseBytes()),
                typed.yesOrNo("engine.followRedirects", DEFAULTS.engine.followRedirects()),
                typed.text("engine.userAgent", DEFAULTS.engine.userAgent())));
    }

    private static ScheduleSettings scheduleFrom(Given typed) {
        return group("schedule", () -> new ScheduleSettings(
                typed.wholeNumber("schedule.workAheadFactor",
                        DEFAULTS.schedule.workAheadFactor()),
                typed.wholeNumber("schedule.announcementsAllowedToPileUp",
                        DEFAULTS.schedule.announcementsAllowedToPileUp()),
                typed.lengthOfTime("schedule.stragglerGrace",
                        DEFAULTS.schedule.stragglerGrace()),
                typed.lengthOfTime("schedule.interruptGrace",
                        DEFAULTS.schedule.interruptGrace()),
                typed.yesOrNo("schedule.openingLap", DEFAULTS.schedule.openingLap()),
                typed.lengthOfTime("schedule.openingLapPatience",
                        DEFAULTS.schedule.openingLapPatience()),
                typed.yesOrNo("schedule.stopAfterRequests",
                        DEFAULTS.schedule.stopAfterRequests()),
                typed.wholeNumber("schedule.requestsBeforeStopping",
                        DEFAULTS.schedule.requestsBeforeStopping()),
                typed.lengthOfTime("schedule.interruptWritingGrace",
                        DEFAULTS.schedule.interruptWritingGrace()),
                typed.lengthOfTime("schedule.interruptLookingGrace",
                        DEFAULTS.schedule.interruptLookingGrace()),
                typed.yesOrNo("schedule.stopWhenTheOpeningLapIsRefused",
                        DEFAULTS.schedule.stopWhenTheOpeningLapIsRefused()),
                typed.yesOrNo("schedule.waitWhenToldTo", DEFAULTS.schedule.waitWhenToldTo()),
                typed.lengthOfTime("schedule.firstGuessedWait",
                        DEFAULTS.schedule.firstGuessedWait()),
                typed.lengthOfTime("schedule.longestGuessedWait",
                        DEFAULTS.schedule.longestGuessedWait())));
    }

    private static GenerationSettings generationFrom(Given typed) {
        return group("generation", () -> new GenerationSettings(
                typed.wholeNumber("generation.optionalNestingDepth",
                        DEFAULTS.generation.optionalNestingDepth()),
                typed.wholeNumber("generation.hardNestingDepth",
                        DEFAULTS.generation.hardNestingDepth()),
                typed.wholeNumber("generation.usualLongestString",
                        DEFAULTS.generation.usualLongestString()),
                typed.wholeNumber("generation.longestString",
                        DEFAULTS.generation.longestString()),
                typed.number("generation.lowestNumber", DEFAULTS.generation.lowestNumber()),
                typed.number("generation.roomAboveIt", DEFAULTS.generation.roomAboveIt()),
                typed.wholeNumber("generation.decimalPlaces",
                        DEFAULTS.generation.decimalPlaces()),
                typed.wholeNumber("generation.usualMostItems",
                        DEFAULTS.generation.usualMostItems()),
                typed.wholeNumber("generation.mostItems", DEFAULTS.generation.mostItems()),
                typed.number("generation.optionalPropertyChance",
                        BigDecimal.valueOf(DEFAULTS.generation.optionalPropertyChance()))
                        .doubleValue(),
                typed.number("generation.optionalBodyChance",
                        BigDecimal.valueOf(DEFAULTS.generation.optionalBodyChance()))
                        .doubleValue(),
                typed.number("generation.optionalParameterContinueChance",
                        BigDecimal.valueOf(DEFAULTS.generation.optionalParameterContinueChance()))
                        .doubleValue(),
                typed.yesOrNo("generation.optionalParametersBySize",
                        DEFAULTS.generation.optionalParametersBySize()),
                typed.wholeNumber("generation.nullInOneIn", DEFAULTS.generation.nullInOneIn()),
                typed.wholeNumber("generation.uniqueAttempts",
                        DEFAULTS.generation.uniqueAttempts()),
                typed.wholeNumber("generation.sendableAttempts",
                        DEFAULTS.generation.sendableAttempts()),
                typed.wholeNumber("generation.writableBodyAttempts",
                        DEFAULTS.generation.writableBodyAttempts()),
                typed.yesOrNo("generation.impliedFormats", DEFAULTS.generation.impliedFormats()),
                typed.number("generation.impliedFormatChance",
                        BigDecimal.valueOf(DEFAULTS.generation.impliedFormatChance()))
                        .doubleValue(),
                typed.yesOrNo("generation.omitHalProperties",
                        DEFAULTS.generation.omitHalProperties()),
                typed.yesOrNo("generation.freshWhereMade", DEFAULTS.generation.freshWhereMade()),
                typed.number("generation.freshWhereMadeChance",
                        BigDecimal.valueOf(DEFAULTS.generation.freshWhereMadeChance()))
                        .doubleValue(),
                typed.wholeNumber("generation.changedValueAttempts",
                        DEFAULTS.generation.changedValueAttempts()),
                typed.wholeNumber("generation.usualRepetitions",
                        DEFAULTS.generation.usualRepetitions())));
    }

    private static MutationSettings mutationFrom(Given typed) {
        return group("mutation", () -> new MutationSettings(
                typed.yesOrNo("mutation.violations", DEFAULTS.mutation.violations()),
                typed.yesOrNo("mutation.dropRequired", DEFAULTS.mutation.dropRequired()),
                typed.yesOrNo("mutation.wrongLocation", DEFAULTS.mutation.wrongLocation()),
                typed.yesOrNo("mutation.wrongType", DEFAULTS.mutation.wrongType()),
                typed.yesOrNo("mutation.outsideABound", DEFAULTS.mutation.outsideABound()),
                typed.yesOrNo("mutation.breakAnEnumeration",
                        DEFAULTS.mutation.breakAnEnumeration()),
                typed.yesOrNo("mutation.breakAPattern", DEFAULTS.mutation.breakAPattern()),
                typed.yesOrNo("mutation.breakAFormat", DEFAULTS.mutation.breakAFormat()),
                typed.yesOrNo("mutation.sendNull", DEFAULTS.mutation.sendNull()),
                typed.yesOrNo("mutation.sendEmpty", DEFAULTS.mutation.sendEmpty()),
                typed.yesOrNo("mutation.oversize", DEFAULTS.mutation.oversize()),
                typed.yesOrNo("mutation.wrongRoot", DEFAULTS.mutation.wrongRoot()),
                typed.yesOrNo("mutation.emptyBody", DEFAULTS.mutation.emptyBody()),
                typed.yesOrNo("mutation.notJson", DEFAULTS.mutation.notJson()),
                typed.yesOrNo("mutation.wrongContentType",
                        DEFAULTS.mutation.wrongContentType()),
                typed.yesOrNo("mutation.beyondItsWidth", DEFAULTS.mutation.beyondItsWidth()),
                typed.wholeNumber("mutation.acceptedKept", DEFAULTS.mutation.acceptedKept()),
                typed.wholeNumber("mutation.oversizedLength",
                        DEFAULTS.mutation.oversizedLength()),
                typed.wholeNumber("mutation.oversizedItems",
                        DEFAULTS.mutation.oversizedItems())));
    }

    private static SequenceSettings sequencesFrom(Given typed) {
        return group("sequences", () -> new SequenceSettings(
                typed.yesOrNo("sequences.readAfterDelete", DEFAULTS.sequences.readAfterDelete()),
                typed.yesOrNo("sequences.deleteTwice", DEFAULTS.sequences.deleteTwice()),
                typed.yesOrNo("sequences.writeUnderDeleted",
                        DEFAULTS.sequences.writeUnderDeleted()),
                typed.yesOrNo("sequences.putTwice", DEFAULTS.sequences.putTwice()),
                typed.yesOrNo("sequences.safeGet", DEFAULTS.sequences.safeGet()),
                typed.yesOrNo("sequences.createTwice", DEFAULTS.sequences.createTwice())));
    }

    private static MemorySettings memoryFrom(Given typed) {
        return group("memory", () -> new MemorySettings(
                typed.wholeNumber("memory.mostValuesUnderOneName",
                        DEFAULTS.memory.mostValuesUnderOneName()),
                typed.wholeNumber("memory.mostNames", DEFAULTS.memory.mostNames()),
                typed.wholeNumber("memory.longestValueKept", DEFAULTS.memory.longestValueKept()),
                typed.wholeNumber("memory.longestReplyRead", DEFAULTS.memory.longestReplyRead()),
                typed.wholeNumber("memory.asDeepAsAReplyIsRead",
                        DEFAULTS.memory.asDeepAsAReplyIsRead()),
                typed.yesOrNo("memory.identifiersByResource",
                        DEFAULTS.memory.identifiersByResource()),
                typed.yesOrNo("memory.identifiersByResourceFirst",
                        DEFAULTS.memory.identifiersByResourceFirst()),
                typed.yesOrNo("memory.rememberAcceptedRequests",
                        DEFAULTS.memory.rememberAcceptedRequests()),
                typed.yesOrNo("memory.pluralIdentifiers", DEFAULTS.memory.pluralIdentifiers()),
                typed.yesOrNo("memory.namesByResource", DEFAULTS.memory.namesByResource())));
    }

    private static DocumentSettings documentFrom(Given typed) {
        return group("document", () -> new DocumentSettings(
                typed.lengthOfTime("document.fetchTimeout", DEFAULTS.document.fetchTimeout()),
                typed.wholeNumber("document.mostBytesRead", DEFAULTS.document.mostBytesRead())));
    }

    private static CheckSettings checksFrom(Given typed) {
        return group("checks", () -> new CheckSettings(
                typed.yesOrNo("checks.internalServerError", DEFAULTS.checks.internalServerError()),
                typed.yesOrNo("checks.otherServerError", DEFAULTS.checks.otherServerError()),
                typed.yesOrNo("checks.replyOffSchema", DEFAULTS.checks.replyOffSchema()),
                typed.yesOrNo("checks.notImplemented", DEFAULTS.checks.notImplemented()),
                typed.yesOrNo("checks.invalidDataAccepted",
                        DEFAULTS.checks.invalidDataAccepted()),
                typed.yesOrNo("checks.noReplyInTime", DEFAULTS.checks.noReplyInTime()),
                typed.yesOrNo("checks.undeclaredStatusCode",
                        DEFAULTS.checks.undeclaredStatusCode()),
                typed.yesOrNo("checks.undeclaredContentType",
                        DEFAULTS.checks.undeclaredContentType()),
                typed.yesOrNo("checks.failOnWarnings", DEFAULTS.checks.failOnWarnings())));
    }

    private static ReportSettings reportFrom(Given typed) {
        return group("report", () -> new ReportSettings(
                typed.wholeNumber("report.writeUpsPerOperationAndKind",
                        DEFAULTS.report.writeUpsPerOperationAndKind()),
                typed.wholeNumber("report.writeUpsInTotal", DEFAULTS.report.writeUpsInTotal()),
                typed.wholeNumberAsLong("report.mostBodyBytesKept",
                        DEFAULTS.report.mostBodyBytesKept()),
                typed.wholeNumber("report.faultsShownOnTheConsole",
                        DEFAULTS.report.faultsShownOnTheConsole()),
                typed.wholeNumber("report.warningsShownOnTheConsole",
                        DEFAULTS.report.warningsShownOnTheConsole()),
                typed.wholeNumber("report.skippedOperationsShownOnTheConsole",
                        DEFAULTS.report.skippedOperationsShownOnTheConsole()),
                typed.wholeNumber("report.detailsShownPerFault",
                        DEFAULTS.report.detailsShownPerFault()),
                typed.wholeNumber("report.commonestStatusCodesListed",
                        DEFAULTS.report.commonestStatusCodesListed()),
                typed.wholeNumber("report.timelineIntervals",
                        DEFAULTS.report.timelineIntervals()),
                typed.yesOrNo("report.html", DEFAULTS.report.html())));
    }

    /**
     * Whether a printed file can leave this setting as a comment, for it to go on following others
     * while nobody gives it. The waits that {@code callTimeout} shortens, and {@code limitTheRate},
     * follow others too, but a printed file states them.
     */
    static boolean followsOthers(SettingKey key) {
        return FOLLOWING_OTHERS.contains(key.fullName());
    }

    private static final Set<String> FOLLOWING_OTHERS =
            Set.of("engine.initialConcurrency", "engine.callTimeout");

    // --set engine.mostRequestsPerMinute=300 keeps to that rate by itself. A rate given and not
    // kept to would mislead whoever promised it.
    private static boolean defaultRateLimiting(Map<String, String> given) {
        return given.containsKey("engine.mostRequestsPerMinute") || DEFAULTS.engine.limitTheRate();
    }

    // Inside the range given, so that --set engine.maxConcurrency=1 works by itself.
    private static int defaultInitialConcurrency(int fewest, int most) {
        return Math.max(fewest, Math.min(DEFAULTS.engine.initialConcurrency(), most));
    }

    // Shortened to fit the callTimeout given, so that --set engine.callTimeout=5s works by itself.
    private static Duration defaultWait(Duration usual, Optional<Duration> callTimeout) {
        return callTimeout.filter(limit -> usual.compareTo(limit) > 0).orElse(usual);
    }

    // Twice the longest, to leave a reply time to finish once it has started (ADR-0025), and so
    // that --set engine.readTimeout=2m works by itself.
    private static Duration defaultCallTimeout(Duration connect, Duration read, Duration write) {
        Duration longest = Collections.max(List.of(connect, read, write));
        if (longest.compareTo(EngineSettings.LONGEST_WAIT) >= 0) {
            return longest;
        }
        Duration twice = longest.multipliedBy(2);
        return twice.compareTo(EngineSettings.LONGEST_WAIT) > 0 ? EngineSettings.LONGEST_WAIT : twice;
    }

    /** The value of a setting, as somebody would type it. */
    public String written(SettingKey key) {
        Objects.requireNonNull(key, "key");
        return switch (key.fullName()) {
            case "engine.connectTimeout" -> LengthOfTime.written(engine.connectTimeout());
            case "engine.readTimeout" -> LengthOfTime.written(engine.readTimeout());
            case "engine.writeTimeout" -> LengthOfTime.written(engine.writeTimeout());
            case "engine.callTimeout" -> LengthOfTime.written(engine.callTimeout());
            case "engine.minConcurrency" -> String.valueOf(engine.minConcurrency());
            case "engine.initialConcurrency" -> String.valueOf(engine.initialConcurrency());
            case "engine.maxConcurrency" -> String.valueOf(engine.maxConcurrency());
            case "engine.limitTheRate" -> String.valueOf(engine.limitTheRate());
            case "engine.mostRequestsPerMinute" -> String.valueOf(engine.mostRequestsPerMinute());
            case "engine.slowdownFactor" -> written(engine.slowdownFactor());
            case "engine.maxRetainedResponseBytes" ->
                    String.valueOf(engine.maxRetainedResponseBytes());
            case "engine.followRedirects" -> String.valueOf(engine.followRedirects());
            case "engine.userAgent" -> engine.userAgent();

            case "schedule.workAheadFactor" -> String.valueOf(schedule.workAheadFactor());
            case "schedule.announcementsAllowedToPileUp" ->
                    String.valueOf(schedule.announcementsAllowedToPileUp());
            case "schedule.stragglerGrace" -> LengthOfTime.written(schedule.stragglerGrace());
            case "schedule.interruptGrace" -> LengthOfTime.written(schedule.interruptGrace());
            case "schedule.openingLap" -> String.valueOf(schedule.openingLap());
            case "schedule.openingLapPatience" ->
                    LengthOfTime.written(schedule.openingLapPatience());
            case "schedule.stopWhenTheOpeningLapIsRefused" ->
                    String.valueOf(schedule.stopWhenTheOpeningLapIsRefused());
            case "schedule.waitWhenToldTo" -> String.valueOf(schedule.waitWhenToldTo());
            case "schedule.firstGuessedWait" -> LengthOfTime.written(schedule.firstGuessedWait());
            case "schedule.longestGuessedWait" ->
                    LengthOfTime.written(schedule.longestGuessedWait());
            case "schedule.stopAfterRequests" -> String.valueOf(schedule.stopAfterRequests());
            case "schedule.requestsBeforeStopping" ->
                    String.valueOf(schedule.requestsBeforeStopping());
            case "schedule.interruptWritingGrace" ->
                    LengthOfTime.written(schedule.interruptWritingGrace());
            case "schedule.interruptLookingGrace" ->
                    LengthOfTime.written(schedule.interruptLookingGrace());

            case "generation.optionalNestingDepth" ->
                    String.valueOf(generation.optionalNestingDepth());
            case "generation.hardNestingDepth" -> String.valueOf(generation.hardNestingDepth());
            case "generation.usualLongestString" ->
                    String.valueOf(generation.usualLongestString());
            case "generation.longestString" -> String.valueOf(generation.longestString());
            case "generation.lowestNumber" -> written(generation.lowestNumber());
            case "generation.roomAboveIt" -> written(generation.roomAboveIt());
            case "generation.decimalPlaces" -> String.valueOf(generation.decimalPlaces());
            case "generation.usualMostItems" -> String.valueOf(generation.usualMostItems());
            case "generation.mostItems" -> String.valueOf(generation.mostItems());
            case "generation.optionalPropertyChance" ->
                    written(generation.optionalPropertyChance());
            case "generation.optionalBodyChance" -> written(generation.optionalBodyChance());
            case "generation.optionalParameterContinueChance" ->
                    written(generation.optionalParameterContinueChance());
            case "generation.optionalParametersBySize" ->
                    String.valueOf(generation.optionalParametersBySize());
            case "generation.nullInOneIn" -> String.valueOf(generation.nullInOneIn());
            case "generation.uniqueAttempts" -> String.valueOf(generation.uniqueAttempts());
            case "generation.sendableAttempts" -> String.valueOf(generation.sendableAttempts());
            case "generation.writableBodyAttempts" ->
                    String.valueOf(generation.writableBodyAttempts());
            case "generation.impliedFormats" -> String.valueOf(generation.impliedFormats());
            case "generation.impliedFormatChance" -> written(generation.impliedFormatChance());
            case "generation.omitHalProperties" -> String.valueOf(generation.omitHalProperties());
            case "generation.freshWhereMade" -> String.valueOf(generation.freshWhereMade());
            case "generation.freshWhereMadeChance" -> written(generation.freshWhereMadeChance());
            case "generation.changedValueAttempts" ->
                    String.valueOf(generation.changedValueAttempts());
            case "generation.usualRepetitions" -> String.valueOf(generation.usualRepetitions());

            case "mutation.violations" -> String.valueOf(mutation.violations());
            case "mutation.dropRequired" -> String.valueOf(mutation.dropRequired());
            case "mutation.wrongLocation" -> String.valueOf(mutation.wrongLocation());
            case "mutation.wrongType" -> String.valueOf(mutation.wrongType());
            case "mutation.outsideABound" -> String.valueOf(mutation.outsideABound());
            case "mutation.breakAnEnumeration" -> String.valueOf(mutation.breakAnEnumeration());
            case "mutation.breakAPattern" -> String.valueOf(mutation.breakAPattern());
            case "mutation.breakAFormat" -> String.valueOf(mutation.breakAFormat());
            case "mutation.sendNull" -> String.valueOf(mutation.sendNull());
            case "mutation.sendEmpty" -> String.valueOf(mutation.sendEmpty());
            case "mutation.oversize" -> String.valueOf(mutation.oversize());
            case "mutation.wrongRoot" -> String.valueOf(mutation.wrongRoot());
            case "mutation.emptyBody" -> String.valueOf(mutation.emptyBody());
            case "mutation.notJson" -> String.valueOf(mutation.notJson());
            case "mutation.wrongContentType" -> String.valueOf(mutation.wrongContentType());
            case "mutation.beyondItsWidth" -> String.valueOf(mutation.beyondItsWidth());
            case "mutation.acceptedKept" -> String.valueOf(mutation.acceptedKept());
            case "mutation.oversizedLength" -> String.valueOf(mutation.oversizedLength());
            case "mutation.oversizedItems" -> String.valueOf(mutation.oversizedItems());

            case "sequences.readAfterDelete" -> String.valueOf(sequences.readAfterDelete());
            case "sequences.deleteTwice" -> String.valueOf(sequences.deleteTwice());
            case "sequences.writeUnderDeleted" -> String.valueOf(sequences.writeUnderDeleted());
            case "sequences.putTwice" -> String.valueOf(sequences.putTwice());
            case "sequences.safeGet" -> String.valueOf(sequences.safeGet());
            case "sequences.createTwice" -> String.valueOf(sequences.createTwice());

            case "memory.mostValuesUnderOneName" ->
                    String.valueOf(memory.mostValuesUnderOneName());
            case "memory.mostNames" -> String.valueOf(memory.mostNames());
            case "memory.longestValueKept" -> String.valueOf(memory.longestValueKept());
            case "memory.longestReplyRead" -> String.valueOf(memory.longestReplyRead());
            case "memory.asDeepAsAReplyIsRead" -> String.valueOf(memory.asDeepAsAReplyIsRead());
            case "memory.identifiersByResource" -> String.valueOf(memory.identifiersByResource());
            case "memory.identifiersByResourceFirst" ->
                    String.valueOf(memory.identifiersByResourceFirst());
            case "memory.rememberAcceptedRequests" ->
                    String.valueOf(memory.rememberAcceptedRequests());
            case "memory.pluralIdentifiers" -> String.valueOf(memory.pluralIdentifiers());
            case "memory.namesByResource" -> String.valueOf(memory.namesByResource());

            case "document.fetchTimeout" -> LengthOfTime.written(document.fetchTimeout());
            case "document.mostBytesRead" -> String.valueOf(document.mostBytesRead());

            case "checks.internalServerError" -> String.valueOf(checks.internalServerError());
            case "checks.otherServerError" -> String.valueOf(checks.otherServerError());
            case "checks.replyOffSchema" -> String.valueOf(checks.replyOffSchema());
            case "checks.notImplemented" -> String.valueOf(checks.notImplemented());
            case "checks.invalidDataAccepted" -> String.valueOf(checks.invalidDataAccepted());
            case "checks.noReplyInTime" -> String.valueOf(checks.noReplyInTime());
            case "checks.undeclaredStatusCode" -> String.valueOf(checks.undeclaredStatusCode());
            case "checks.undeclaredContentType" -> String.valueOf(checks.undeclaredContentType());
            case "checks.failOnWarnings" -> String.valueOf(checks.failOnWarnings());

            case "report.writeUpsPerOperationAndKind" ->
                    String.valueOf(report.writeUpsPerOperationAndKind());
            case "report.writeUpsInTotal" -> String.valueOf(report.writeUpsInTotal());
            case "report.mostBodyBytesKept" -> String.valueOf(report.mostBodyBytesKept());
            case "report.faultsShownOnTheConsole" ->
                    String.valueOf(report.faultsShownOnTheConsole());
            case "report.warningsShownOnTheConsole" ->
                    String.valueOf(report.warningsShownOnTheConsole());
            case "report.skippedOperationsShownOnTheConsole" ->
                    String.valueOf(report.skippedOperationsShownOnTheConsole());
            case "report.detailsShownPerFault" -> String.valueOf(report.detailsShownPerFault());
            case "report.commonestStatusCodesListed" ->
                    String.valueOf(report.commonestStatusCodesListed());
            case "report.timelineIntervals" -> String.valueOf(report.timelineIntervals());
            case "report.html" -> String.valueOf(report.html());

            // For a key that SettingKey lists and this switch lacks, which a test looks for, or for
            // one that SettingKey does not list.
            default -> throw new IllegalStateException("nothing here knows what " + key.fullName()
                    + " is set to, although it is listed as a setting");
        };
    }

    public Settings withEngine(EngineSettings value) {
        return new Settings(value, schedule, generation, mutation, sequences, memory, document,
                checks, report);
    }

    /**
     * The longest a run waits, once it stops sending, for the replies it is still owed: the
     * engine's call timeout plus the straggler grace.
     */
    public Duration stragglerTimeout() {
        // callTimeout and not readTimeout: a reply that is still arriving ends there, as a failure.
        return engine.callTimeout().plus(schedule.stragglerGrace());
    }

    public Settings withSchedule(ScheduleSettings value) {
        return new Settings(engine, value, generation, mutation, sequences, memory, document,
                checks, report);
    }

    public Settings withGeneration(GenerationSettings value) {
        return new Settings(engine, schedule, value, mutation, sequences, memory, document,
                checks, report);
    }

    public Settings withMutation(MutationSettings value) {
        return new Settings(engine, schedule, generation, value, sequences, memory, document,
                checks, report);
    }

    public Settings withSequences(SequenceSettings value) {
        return new Settings(engine, schedule, generation, mutation, value, memory, document,
                checks, report);
    }

    public Settings withMemory(MemorySettings value) {
        return new Settings(engine, schedule, generation, mutation, sequences, value, document,
                checks, report);
    }

    public Settings withDocument(DocumentSettings value) {
        return new Settings(engine, schedule, generation, mutation, sequences, memory, value,
                checks, report);
    }

    public Settings withReport(ReportSettings value) {
        return new Settings(engine, schedule, generation, mutation, sequences, memory, document,
                checks, value);
    }

    private static String written(double value) {
        return BigDecimal.valueOf(value).stripTrailingZeros().toPlainString();
    }

    private static String written(BigDecimal value) {
        return value.toPlainString();
    }

    private static void checkExists(String name) {
        if (SettingKey.named(name).isEmpty()) {
            throw new SettingsException("there is no setting called '" + name + "'"
                    + SettingKey.nearestTo(name)
                            .map(near -> ". Did you mean '" + near.fullName() + "'?")
                            .orElse(". Run 'restest run --print-settings' for the ones there are"));
        }
    }

    // Puts the group in front of the message: "engine: readTimeout (6s) is longer than ...".
    private static <T> T group(String name, Supplier<T> built) {
        try {
            return built.get();
        } catch (IllegalArgumentException | NullPointerException refused) {
            throw new SettingsException(name + ": " + refused.getMessage());
        }
    }

    private record Given(Map<String, String> values) {

        int wholeNumber(String key, int fallback) {
            String text = values.get(key);
            if (text == null) {
                return fallback;
            }
            try {
                return Integer.parseInt(text.trim());
            } catch (NumberFormatException notANumber) {
                throw refuse(key, text, SettingKind.WHOLE_NUMBER);
            }
        }

        long wholeNumberAsLong(String key, long fallback) {
            String text = values.get(key);
            if (text == null) {
                return fallback;
            }
            try {
                return Long.parseLong(text.trim());
            } catch (NumberFormatException notANumber) {
                throw refuse(key, text, SettingKind.WHOLE_NUMBER);
            }
        }

        BigDecimal number(String key, BigDecimal fallback) {
            String text = values.get(key);
            if (text == null) {
                return fallback;
            }
            try {
                return new BigDecimal(text.trim());
            } catch (NumberFormatException notANumber) {
                throw refuse(key, text, SettingKind.NUMBER);
            }
        }

        Duration lengthOfTime(String key, Duration fallback) {
            String text = values.get(key);
            if (text == null) {
                return fallback;
            }
            try {
                return LengthOfTime.parse(text);
            } catch (IllegalArgumentException notALength) {
                throw new SettingsException(key + ": " + notALength.getMessage());
            }
        }

        boolean yesOrNo(String key, boolean fallback) {
            String text = values.get(key);
            if (text == null) {
                return fallback;
            }
            String trimmed = text.trim();
            if ("true".equalsIgnoreCase(trimmed)) {
                return true;
            }
            if ("false".equalsIgnoreCase(trimmed)) {
                return false;
            }
            throw refuse(key, text, SettingKind.YES_OR_NO);
        }

        String text(String key, String fallback) {
            String text = values.get(key);
            return text == null ? fallback : text;
        }

        private static SettingsException refuse(String key, String text, SettingKind kind) {
            return new SettingsException(key + " takes " + kind.described() + ", and '" + text
                    + "' is not one");
        }
    }
}
