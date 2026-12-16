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
package io.restest.cli;

import io.restest.core.auth.AuthGiven;
import io.restest.core.auth.CredentialPlan;
import io.restest.core.auth.CredentialedEngine;
import io.restest.core.event.EventStream;
import io.restest.core.event.RunEvent;
import io.restest.core.event.Unauthorized;
import io.restest.core.exec.EngineSettings;
import io.restest.core.exec.HttpEngine;
import io.restest.core.model.ApiModel;
import io.restest.core.model.Operation;
import io.restest.core.model.SpecificationIssue;
import io.restest.core.settings.ScheduleSettings;
import io.restest.core.settings.SettingKey;
import io.restest.core.settings.Settings;
import io.restest.core.settings.SettingsException;
import io.restest.core.settings.SettingsInEffect;
import io.restest.core.store.InteractionStore;
import io.restest.gen.Campaigns;
import java.util.Optional;
import io.restest.gen.Dictionaries;
import io.restest.gen.RandomTestCaseGenerator;
import io.restest.gen.Scheduler;
import io.restest.oracles.OracleListener;
import io.restest.report.ConsoleReport;
import io.restest.report.HtmlReport;
import io.restest.report.JsonReport;
import io.restest.spec.SwaggerSpecificationParser;
import io.restest.store.SqliteInteractionStore;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.InstantSource;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Function;
import java.util.function.UnaryOperator;
import picocli.CommandLine.Command;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;
import picocli.CommandLine.Spec;

/**
 * Tests an API from one command, and says what is wrong with it.
 *
 * <p>This is the whole tool seen from outside. Given an API's description and an address, it reads
 * the description, invents requests from it, sends them for as long as it was given, judges every
 * reply against what the description promised, and prints each disagreement together with a command
 * anybody can paste into a terminal to see it happen again. What it found is left behind as a file
 * describing the faults, for a program to read. Asked to, it also keeps every request and reply, so
 * the run can be examined afterwards without asking the API anything - but only when asked, because
 * a minute against a fast API is hundreds of megabytes that almost nothing reads back. Stopped
 * before its time is up - with Ctrl-C, say - it makes no new requests and still leaves all of that
 * behind, said to be what a run cut short found.
 *
 * <p>It holds no cleverness of its own. Reading, inventing, sending, judging and reporting each
 * belong to a different part of the tool; what is decided here is the order they happen in, how long
 * they are given, and what the answer means to whoever ran the command.
 */
@Command(
        name = "run",
        description = {
                "Tests an API described by an OpenAPI document and reports what is wrong.",
                "",
                "The requests are real, and so is what they do: an operation that creates, changes "
                        + "or deletes something is tested by creating, changing or deleting "
                        + "something. An API left under test for a whole budget has data in it "
                        + "afterwards. Point this at a deployment you are willing to have written "
                        + "to."},
        mixinStandardHelpOptions = true,
        versionProvider = ToolVersion.class,
        sortOptions = false,
        exitCodeListHeading = "%nExit codes - the number the command ends with:%n",
        exitCodeList = {
                ExitCode.NO_ERRORS + ":The run finished and found no error in the API; any "
                        + "warnings, and any replies it could not check, are counted in its "
                        + "summary and in its report.",
                ExitCode.ERRORS_FOUND + ":The run finished and found at least one error in the "
                        + "API, or a warning when checks.failOnWarnings asks.",
                ExitCode.BAD_COMMAND_LINE + ":The command line was wrong, or a plan, a settings file "
                        + "or a key it named could not be used. Nothing was sent.",
                ExitCode.NOTHING_TO_TEST + ":Nothing was tested: the document describes no "
                        + "operation that can be tried, there is no address to send requests to or "
                        + "nowhere to write the results, or not one request was answered - none "
                        + "could be built, the budget ran out before the first, or nothing at the "
                        + "address replied. The run says which.",
                ExitCode.TOOL_FAILED + ":RESTest itself went wrong - it lost requests on their "
                        + "way, had to keep exchanges without their details, or broke outright - "
                        + "so what it printed may be incomplete. The message and the stack trace "
                        + "are what to report.",
                ExitCode.STOPPED_BY_THE_API + ":The API stopped the run before its time was up: "
                        + "it would not let the run test it. What the run found until then was "
                        + "printed and written, and the verdict in report.json says why - today "
                        + "always unauthorized: the API answered 401 to every request of the "
                        + "opening lap, so the run needs a key it does not have.",
                ExitCode.INTERRUPTED + ":The run was stopped with Ctrl-C. What it found until then "
                        + "was printed and written, and report.json says it was cut short - or "
                        + "the run says what it did not leave behind.",
                ExitCode.TERMINATED + ":The run was stopped with kill or docker stop. What it "
                        + "found until then was printed and written, and report.json says it was "
                        + "cut short - or the run says what it did not leave behind."},
        // Written out line by line, each short enough never to be broken by the framework, which
        // breaks a long line after a colon or a full stop - in the middle of an address, or of the
        // name of a setting, where a person copying it would copy half.
        footerHeading = "%nEnvironment:%n",
        footer = {
                "  RESTEST_AUTH            What one --auth holds, so that a key need not be typed",
                "                          where the shell's history keeps it. One typed with",
                "                          --auth for the same place wins over it.",
                "  RESTEST_<GROUP>_<KEY>   One setting: RESTEST_ENGINE_MAX_CONCURRENCY=1 is",
                "                          engine.maxConcurrency=1. --set wins over it, and it",
                "                          wins over --settings.",
                "",
                "Examples:",
                "  restest run openapi.yaml --url http://localhost:8080 --budget 5m",
                "  restest run openapi.yaml --auth special-key",
                "  restest run openapi.yaml --auth 'header:Authorization=Bearer <token>'",
                "  restest run openapi.yaml --set engine.maxConcurrency=1",
                "  restest run --print-settings > settings.yaml"})
final class RunCommand implements Callable<Integer> {

    /** The rate a run keeps to, and the switch that says whether it does. */
    private static final SettingKey RATE = SettingKey.named("engine.mostRequestsPerMinute")
            .orElseThrow();
    private static final SettingKey LIMIT = SettingKey.named("engine.limitTheRate").orElseThrow();

    /** How many unreadable parts of a document to name before saying how many are left. */
    private static final int ISSUES_SHOWN = 5;

    @Parameters(
            index = "0",
            // Not required, so that --print-campaign can answer a question about the tool without
            // being handed a document it is not going to read. Asked for below instead, in the
            // words picocli would have used.
            arity = "0..1",
            paramLabel = "<specification>",
            description = "The OpenAPI document describing the API: a file, a web address, or "
                    + "something on the class path.")
    private String specification;

    @Option(
            names = "--url",
            paramLabel = "<base>",
            description = "Which machine the API is running on, as a web address. Taken from the "
                    + "document when it names a usable address and this is omitted. Given without "
                    + "a path, the directory the document says the API is served from is kept; "
                    + "given with a path of its own, that path is used instead.")
    private String baseUrl;

    @Option(
            names = "--auth",
            paramLabel = "<key>",
            description = "A key the API asks for, sent where its document says - in a header, the "
                    + "query or a cookie - and only with the operations that ask for one. Where the "
                    + "document declares more than one kind of key, name the one this is for, as "
                    + "api_key=<key>. Where it declares none, or for a token or a session cookie "
                    + "you already hold, say where it goes, and it goes with every request: "
                    + "header:<name>=<key>, query:<name>=<key> or cookie:<name>=<key>. A bearer "
                    + "token goes as header:Authorization=Bearer <token>, in quotes for the space. "
                    + "Repeat for several. RESTEST_AUTH may hold one instead. What the run writes "
                    + "shows REDACTED-AUTH where one went, never the key itself.")
    private List<String> keysTyped = new ArrayList<>();

    @Option(
            names = "--budget",
            paramLabel = "<duration>",
            defaultValue = "60s",
            converter = BudgetDuration.class,
            description = "How long to keep testing: 500ms, 30s, 5m, 2h, or a plain number of "
                    + "seconds. "
                    + "All of it is used, reading the document included. Default: ${DEFAULT-VALUE}.")
    private Duration budget;

    @Option(
            names = "--seed",
            paramLabel = "<number>",
            description = "With the plan RESTest carries, the same number gives a similar run "
                    + "rather than the same one, because what a run sends also depends on what "
                    + "the API answers; --store keeps every request and reply of the run you had. "
                    + "The number fixes every random choice, and one is chosen, and printed, when "
                    + "this is omitted. It repeats a run exactly only with a plan that leaves out "
                    + "'observed', mutation.violations set to false, and every sequences setting "
                    + "set to false.")
    private Long seed;

    @Option(
            names = "--out",
            paramLabel = "<directory>",
            defaultValue = "restest-out",
            description = "Where to write this run's files: report.json; report.html, the same "
                    + "run as a page to open in a browser; and run.sqlite with --store. What an "
                    + "earlier run wrote there is replaced, and nothing else in the directory is "
                    + "touched. Default: ${DEFAULT-VALUE}.")
    private Path outputDirectory;

    @Option(
            names = "--dictionary",
            paramLabel = "<file-or-directory>",
            description = "A file of values to send, in YAML, or a directory of them. Repeat for "
                    + "several. Values good enough to be worth keeping belong next to the "
                    + "specification they were worked out for. RESTest always uses its own list of "
                    + "values to push with on top of whatever is given here.")
    private List<Path> dictionaries = new ArrayList<>();

    @Option(
            names = "--campaign",
            paramLabel = "<file>",
            description = "A plan, in YAML, saying where this run's values should come from and "
                    + "which operations it may touch. Without one, RESTest follows the plan it "
                    + "carries; --print-campaign writes that out as a starting point.")
    private Path campaignFile;

    @Option(
            names = "--print-campaign",
            description = "Write out the plan RESTest follows when it is given none, and stop. "
                    + "Save it, change a line, and hand it back with --campaign.")
    private boolean printTheCampaign;

    @Option(
            names = "--settings",
            paramLabel = "<file>",
            description = "A file of settings, in YAML, saying how the tool itself should behave - "
                    + "how hard it pushes, how much it keeps, how deep it goes. "
                    + "--print-settings writes out the ones in force as a starting point.")
    private Path settingsFile;

    @Option(
            names = "--set",
            paramLabel = "<group.key=value>",
            description = "One setting, named the way --print-settings names it. Setting "
                    + "engine.maxConcurrency to 1 is the answer to an API too fragile to be asked "
                    + "two things at once. Repeat for several. Wins over --settings and over the "
                    + "environment.")
    private List<String> settingsTyped = new ArrayList<>();

    @Option(
            names = "--print-settings",
            description = "Write out the settings this command would use, each with where its "
                    + "value came from, and stop. Save it, change a line, and hand it back with "
                    + "--settings.")
    private boolean printTheSettings;

    @Option(
            names = "--store",
            description = "Keep every request and reply in run.sqlite, so the run can be examined "
                    + "again later without asking the API anything. Off unless asked for: a minute "
                    + "against a fast API keeps hundreds of megabytes that almost nothing reads.")
    private boolean keepTheRun;

    /**
     * The environment the command was started in, read for the settings and for a key left in it.
     * Handed in rather than read here, so that two commands in one program can be started in two
     * environments; and held as it was handed over, never copied, because on some systems the
     * names in it are looked up whatever their capitals, and a copy would not be.
     */
    private final Map<String, String> environment;

    /**
     * What sends the requests, made from the engine's settings once they are known. The engine that
     * talks HTTP, except in a test that needs a run to break where only a real one ever would: on
     * the thread a request is sent on.
     */
    private final Function<EngineSettings, HttpEngine> engines;

    /**
     * Where a run hears that the program has been told to stop from outside. Java's own, except in
     * a test that stops a run at a moment it chooses.
     */
    private final StopsFromOutside stops;

    /**
     * A command started in the given environment, sending through the given engine.
     *
     * @param environment the variables the command was started with
     * @param engines what makes the engine requests are sent through, from its settings
     * @param stops where a run hears that the program has been told to stop
     */
    RunCommand(Map<String, String> environment, Function<EngineSettings, HttpEngine> engines,
            StopsFromOutside stops) {
        this.environment = Objects.requireNonNull(environment, "environment");
        this.engines = Objects.requireNonNull(engines, "engines");
        this.stops = Objects.requireNonNull(stops, "stops");
    }

    @Spec
    private CommandSpec spec;

    @Override
    public Integer call() {
        PrintWriter out = spec.commandLine().getOut();
        PrintWriter err = spec.commandLine().getErr();

        if (printTheCampaign && campaignFile != null) {
            // Printing the plan RESTest carries while being handed another one is two questions
            // at once, and answering the first silently would look like an answer to the second.
            err.println("restest: --print-campaign writes out the plan RESTest follows when it is "
                    + "given none, so there is nothing for it to say about " + campaignFile
                    + ". Ask for one or the other");
            return ExitCode.BAD_COMMAND_LINE;
        }
        if (printTheCampaign && printTheSettings) {
            // Two questions, and printing either answer alone would read as an answer to both.
            // Unlike --settings, which --print-settings is happy to be given: the settings it
            // prints are the ones this command would use, file and all, which is the useful
            // answer. A plan is printed instead of being read, so the two cannot be combined.
            err.println("restest: --print-campaign writes out a plan and --print-settings writes "
                    + "out the settings. Ask for one or the other");
            return ExitCode.BAD_COMMAND_LINE;
        }
        // Gathered before anything else is decided, and before anything is printed, because
        // everything after this - how the engine behaves, what an invented value looks like, how
        // much the report keeps - is read out of it. A settings file or a --set this version cannot
        // accept ends the command here, with nothing sent and nothing printed: running with
        // different numbers from the ones somebody asked for would produce a result that answers a
        // question nobody put, and answering some other question of theirs while ignoring the
        // mistake would leave them to find it later.
        SettingsInEffect configuration;
        try {
            configuration = SettingsFromEverywhere.gather(Optional.ofNullable(settingsFile),
                    environment, settingsTyped);
        } catch (SettingsException refused) {
            err.println("restest: " + refused.getMessage());
            return ExitCode.BAD_COMMAND_LINE;
        }
        Settings settings = configuration.settings();
        if (printTheCampaign) {
            // Before the document is read, and before the clock starts: this asks what RESTest
            // would do, not that it do anything.
            try {
                out.print(Campaigns.shippedText());
                return ExitCode.NO_ERRORS;
            } catch (IOException cannotRead) {
                err.println("restest: " + cannotRead.getMessage());
                return ExitCode.TOOL_FAILED;
            }
        }
        if (printTheSettings) {
            // Like --print-campaign: a question about the tool, answered without a document and
            // without starting the clock. Printed after the four layers have been gathered, so
            // what it shows is what this very command would have used.
            out.print(configuration.asAFile());
            return ExitCode.NO_ERRORS;
        }
        if (specification == null) {
            err.println("Missing required parameter: '<specification>'");
            spec.commandLine().usage(err);
            return ExitCode.BAD_COMMAND_LINE;
        }

        // From here until everything is written, being told to stop is heard. A run told while it
        // is still reading the document does not begin; one told while it tests is given the time
        // to leave behind what it found - and no more.
        StopFromOutside stop = new StopFromOutside();
        StopsFromOutside.Arrangement heard = stops.whenStopped(() -> stoppedFromOutside(stop,
                settings.schedule(), RunDirectory.reportsOf(settings), err));
        try (heard) {
            try {
                int answer = readAndTest(configuration, stop, out, err);
                // Stopped while it was still reading, a run can go on to find something else to
                // answer - a key refused, nothing to test. A program stopped from outside ends with
                // Java's number whatever it answers, and so, here, does the command.
                return stop.stoppedBeforeTesting() ? ExitCode.INTERRUPTED : answer;
            } finally {
                // Before saying it is done, since the program may end the moment it has: what was
                // printed has to have reached the screen by then.
                out.flush();
                err.flush();
                stop.wrappedUp();
            }
        }
    }

    private int readAndTest(SettingsInEffect configuration, StopFromOutside stop, PrintWriter out,
            PrintWriter err) {
        Settings settings = configuration.settings();
        Instant startedAt = Instant.now();
        // The engine is built before a single line of the document has been read, and that ordering
        // is the point rather than an accident. The engine starts its own clock when it is built,
        // and everything this run reports about how much of its time nothing was happening is
        // measured against that clock. Reading a large document takes real time, during which the
        // API is being asked nothing - and a tool that spends its time preparing instead of testing
        // is exactly what that measurement exists to catch. Start the clock afterwards, and such a
        // run reports itself as flawless.
        try (HttpEngine engine = engines.apply(settings.engine())) {
            ApiModel model = new SwaggerSpecificationParser(settings.document()).parse(specification);
            // Read against the document as soon as there is one, and before anything else is said
            // about it. A key typed that cannot be placed ends the command here with nothing sent:
            // a run of a protected API without the key somebody meant it to have is a run of
            // refusals, answering a question nobody asked. A document with nothing in it to test is
            // left to say so in its own words, whatever keys came with it.
            CredentialPlan credentials = CredentialPlan.none();
            if (!model.operations().isEmpty()) {
                CredentialPlan.Found keys = CredentialPlan.gather(keysGiven(), model,
                        settings.engine().followRedirects());
                keys.warnings().forEach(warning -> err.println("restest: " + warning));
                if (!keys.refusals().isEmpty()) {
                    keys.refusals().forEach(refusal -> err.println("restest: " + refusal));
                    return ExitCode.BAD_COMMAND_LINE;
                }
                credentials = keys.plan();
            }
            Dictionaries.Found found = Dictionaries.gather(dictionaries, model);
            found.problems().forEach(problem -> err.println("restest: " + problem));
            // Every list this run holds, not only the ones somebody handed over: the question a
            // plan is judged against is whether the source it names will find anything, and the
            // list RESTest carries is there whether or not anybody asked for it.
            Campaigns.Found plan;
            try {
                plan = Campaigns.gather(Optional.ofNullable(campaignFile), model,
                        found.dictionaries().stream().map(io.restest.gen.Dictionary::name)
                                .collect(java.util.stream.Collectors.toSet()));
            } catch (io.restest.core.json.JsonException cannotRead) {
                // A plan somebody named and this version cannot read. Running a different one
                // instead would answer "keep to the operations that only read" by writing to the
                // API, so the run does not start.
                err.println("restest: " + cannotRead.getMessage());
                return ExitCode.BAD_COMMAND_LINE;
            }
            plan.problems().forEach(problem -> err.println("restest: " + problem));
            RandomTestCaseGenerator generator;
            try {
                // The one part of the run that sees the API without the inputs a key fills, so that
                // nothing is invented for them; everything else keeps the document as it is.
                generator = new RandomTestCaseGenerator(credentials.modelToFillIn(model),
                        seed == null ? new java.util.SplittableRandom().nextLong() : seed,
                        found.dictionaries(), plan.campaign(), settings);
            } catch (IllegalArgumentException cannotBeFollowed) {
                // A plan that cannot be followed with the lists this run holds - a strategy whose
                // every source is a list nobody handed over. Running some other plan instead would
                // answer a question nobody put, so nothing is sent.
                err.println("restest: " + cannotBeFollowed.getMessage());
                return ExitCode.BAD_COMMAND_LINE;
            }
            List<Operation> testable = generator.testableOperations();
            if (testable.isEmpty()) {
                return nothingToTest(err, model, generator);
            }
            String address;
            RunDirectory directory;
            try {
                address = BaseAddress.resolve(baseUrl, model);
                // Settled before anything in the directory is touched: a run stopped before this
                // leaves what an earlier run wrote there as it was, and has been told so.
                if (!stop.beginTesting()) {
                    return ExitCode.INTERRUPTED;
                }
                directory = RunDirectory.prepare(outputDirectory);
            } catch (IllegalArgumentException | IOException cannotStart) {
                err.println("restest: " + cannotStart.getMessage());
                return ExitCode.NOTHING_TO_TEST;
            }
            return testing(model, generator, found, testable, address, directory, startedAt,
                    engine, credentials, configuration, stop, out, err);
        }
    }

    // Runs on a thread of its own once the program is told to stop. The two graces it waits and
    // the moment it then looks at the directory must fit in the patience of whoever stopped the
    // run: ten seconds for a container.
    private void stoppedFromOutside(StopFromOutside stop, ScheduleSettings schedule,
            List<RunDirectory.ReportFile> reports, PrintWriter err) {
        Duration atMost = schedule.interruptGrace().plus(schedule.interruptWritingGrace());
        switch (stop.askAndWait(atMost)) {
            case DONE -> {
                return;
            }
            case NOTHING_BEGUN -> {
                err.println("restest: the run was stopped before it began testing, so it sent "
                        + "nothing and wrote nothing, and " + outputDirectory + " is as it was, "
                        + "with whatever an earlier run left there");
                err.flush();
                return;
            }
            case NOT_DONE -> {
                // Said below.
            }
        }
        // Looked at on a thread of its own, and for a moment at most. Writing may have run out of
        // time because the directory stopped answering, and a look that waited on it for ever
        // would keep the program from ending, when a second Ctrl-C does nothing.
        FutureTask<List<String>> look = new FutureTask<>(
                () -> RunDirectory.whatWasNotLeftBehind(outputDirectory, reports, keepTheRun));
        Thread.ofVirtual().name("restest-looking").start(look);
        String missing;
        try {
            List<String> found = look.get(
                    StopFromOutside.nanosIn(schedule.interruptLookingGrace()),
                    TimeUnit.NANOSECONDS);
            missing = found.isEmpty() ? "" : ": " + String.join("; ", found);
        } catch (TimeoutException notAnswering) {
            missing = ": " + outputDirectory + " did not answer, so what of it was written is not "
                    + "known";
        } catch (ExecutionException couldNotLook) {
            missing = "";
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
            missing = "";
        }
        err.println("restest: the run was stopped from outside and had not finished writing what "
                + "it found " + DurationText.human(atMost) + " later, so it ends here" + missing);
        err.flush();
    }

    private int testing(ApiModel model, RandomTestCaseGenerator generator,
            Dictionaries.Found found, List<Operation> testable, String address,
            RunDirectory directory, Instant startedAt, HttpEngine engine,
            CredentialPlan credentials, SettingsInEffect configuration, StopFromOutside stop,
            PrintWriter out, PrintWriter err) {
        Settings settings = configuration.settings();
        // Each key goes into a request as it leaves, and comes out of each exchange before anything
        // else sees it. A run handed no key sends through the engine itself, exactly as it did
        // before keys could be handed over. Nothing here needs closing: the engine behind it is
        // closed where it was opened.
        HttpEngine sending = credentials.isEmpty()
                ? engine : new CredentialedEngine(engine, credentials);
        List<RunDirectory.ReportFile> reports = RunDirectory.reportsOf(settings);
        // What this command has to say about the run before it begins - the count, the seed, the
        // budget, what could not be read - is handed to the report that owns the screen while the
        // run lasts, and printed by it under the line naming the API. Printed from here, it was
        // written alongside that line rather than after it, and the two reached the screen in
        // either order, now and then one inside the other: one command explaining itself two ways.
        StringWriter introduction = new StringWriter();
        describe(new PrintWriter(introduction), model, generator, configuration, testable,
                credentials);
        ConsoleReport console = ConsoleReport.to(out, settings.report(), settings.checks(),
                introduction.toString());

        RunLoop.Outcome outcome = null;
        EventStream events = null;
        // Held on to because what the rules failed to do is part of what the run is allowed to
        // claim at the end, and that is only readable once everything has been judged.
        OracleListener rules = null;
        // Opened only when the run is to be kept, and closed in a finally rather than as a
        // resource, so that a reader sees there may be no store.
        InteractionStore store = keepTheRun ? SqliteInteractionStore.at(directory.runFile()) : null;
        try {
            events = new EventStream();
            // Closed first, and separately, so that everything announced has reached the reports and
            // the stored run before either is shut - and so that what the stream says about itself
            // afterwards is a finished run's answer rather than a mid-flight one.
            try (EventStream drained = events) {
                if (store != null) {
                    drained.subscribe(event -> {
                        if (event instanceof RunEvent.InteractionCompleted completed) {
                            store.record(completed.interaction());
                        }
                    });
                }
                // Before the rules and the reports, because these are what the next request is
                // built from: the sooner an identifier the API has just handed back, or a request
                // it has just accepted, is in hand, the sooner a request can use it. Nothing here
                // is subscribed at all unless the plan asked for something that learns from the
                // replies.
                generator.whatListensToTheRun().forEach(drained::subscribe);
                rules = OracleListener.standard(model, settings.checks(), drained);
                drained.subscribe(rules);
                drained.subscribe(console);
                JsonReport json = JsonReport.to(directory.fileOf(RunDirectory.THE_REPORT),
                        configuration, new JsonReport.Invocation(
                                Optional.ofNullable(campaignFile).map(Path::toString),
                                Optional.ofNullable(settingsFile).map(Path::toString),
                                keepTheRun, KeyUsage.keysNotGiven(credentials, testable),
                                KeyUsage.placesOfKeysSent(credentials, testable)));
                // The page is written from the JSON report's own text, so it goes around it and
                // hands it every event, rather than being subscribed beside it.
                drained.subscribe(reports.contains(RunDirectory.THE_PAGE)
                        ? HtmlReport.around(json, directory.fileOf(RunDirectory.THE_PAGE)) : json);

                drained.publish(new RunEvent.RunStarted(startedAt, model.title(), address,
                        budget));

                try {
                    // Every operation this run will never try, and why, announced before anything
                    // is sent: first the ones the document could not be read for, in the order it
                    // was read, then the ones the generator keeps - so that the reports name them,
                    // and name them the same way each time the same command is run. The count
                    // printed above includes them; their names reach the screen with the summary.
                    // Inside this block so that an announcement going wrong still leaves the
                    // summary and the report.
                    Instant said = Instant.now();
                    // What the document describes, so that a report can name every operation
                    // beside what happened to it, the ones that went well and the ones never sent
                    // included, with what of the document could not be used.
                    drained.publish(new RunEvent.DocumentRead(said, model.operations(),
                            model.issues()));
                    // Which lists of values the run holds, and which it was handed and could not
                    // read: said on the screen as the files were read, and said again here so that
                    // both reports carry it beside the verdict. A run made without a list somebody
                    // meant it to have finishes like any other, and nothing else would tell them.
                    found.read().forEach(read -> drained.publish(
                            new RunEvent.DictionaryRead(said, read.name(), read.from())));
                    found.refused().forEach(refused -> drained.publish(
                            new RunEvent.DictionaryRefused(said, refused.from(),
                                    refused.reason())));
                    model.unreadableOperations().forEach(issue -> drained.publish(
                            new RunEvent.OperationSkipped(said, issue.operation().orElseThrow(),
                                    whyNot(issue))));
                    generator.untestableOperations().forEach((operation, reason) ->
                            drained.publish(new RunEvent.OperationSkipped(said, operation, reason)));
                    // And the ones the plan keeps the run away from, which are not skipped: they
                    // were never wanted, and a report keeps them apart from what could not be done.
                    generator.operationsThePlanSetAside().forEach(operation ->
                            drained.publish(new RunEvent.OperationSetAside(said, operation)));
                    // The deadline is the moment the command started plus the budget, not the
                    // moment testing starts: reading the document was paid for out of the same
                    // budget, and so is the first round the scheduler may open with.
                    Scheduler scheduler = new Scheduler(generator, settings.schedule(),
                            startedAt.plus(budget), InstantSource.system(), drained::publish);
                    outcome = RunLoop.run(scheduler, address,
                            settings.schedule().workAheadFactor() * settings.engine()
                                    .maxConcurrency(),
                            settings.schedule().announcementsAllowedToPileUp(),
                            settings.schedule().stopAfterRequests()
                                    ? settings.schedule().requestsBeforeStopping()
                                    : Long.MAX_VALUE,
                            settings.howLongToWaitForStragglers(),
                            settings.schedule().interruptGrace(), stop,
                            RefusedOpeningLap.watching(
                                    settings.schedule().stopWhenTheOpeningLapIsRefused()),
                            ToldToWait.watching(settings.schedule(), scheduler.deadline()),
                            sending, drained);
                } finally {
                    // Even if the loop fails, what already happened is worth reporting. Without
                    // this, the run's summary and its report file would both be missing, and the
                    // evidence of whatever went wrong would go with them.
                    Instant finishedAt = Instant.now();
                    drained.publish(new RunEvent.RunFinished(finishedAt,
                            Duration.between(startedAt, finishedAt), sending.statistics(),
                            outcome == null ? stop.asked() : outcome.cutShort(),
                            outcome == null ? Optional.empty() : outcome.refusedLap(),
                            outcome == null ? Optional.empty() : outcome.waited()));
                }
            }
        } finally {
            if (store != null) {
                store.close();
            }
        }

        // Read once, so that the sentence and the number are about the same exchanges however late
        // the last of them arrives.
        long keptWithoutTheirDetails = sending instanceof CredentialedEngine door
                ? door.hiddenWhole() : 0;
        if (keptWithoutTheirDetails > 0) {
            err.println("restest: " + keptWithoutTheirDetails + " exchange(s) were kept without "
                    + "their details, because RESTest could not pick the key out of them; this is "
                    + "a fault of RESTest rather than of the API");
        }
        RunEnding.OurOwnFailures ours = new RunEnding.OurOwnFailures(events.listenerFailures(),
                rules == null ? 0 : rules.failures(),
                rules == null ? 0 : rules.rulesThatFailed(),
                events.undelivered());
        int answer = ExitCode.of(outcome, ours.forTheExitCode(keptWithoutTheirDetails),
                new ExitCode.Faults(console.errors(), console.warnings()),
                settings.checks().failOnWarnings());
        long repeated = sending instanceof CredentialedEngine door
                ? door.repliesThatRepeatedAKey() : 0;
        UnaryOperator<String> hidden = sending instanceof CredentialedEngine door
                ? door::withTheKeysHidden : UnaryOperator.identity();
        Optional<Duration> stoppedAfter = outcome != null && outcome.cutShort()
                ? stop.askedAt().map(at -> Duration.between(startedAt, at))
                : Optional.empty();
        Optional<String> refused = Optional.ofNullable(outcome)
                .flatMap(RunLoop.Outcome::refusedLap)
                .map(lap -> refusedLap(lap, startedAt, model, credentials, testable));
        new RunEnding(answer, outcome, address, directory, reports, budget,
                settings.schedule().interruptGrace(), keepTheRun, ours, repeated, hidden,
                stoppedAfter, refused).print(new Terminal(out, err));
        return answer;
    }

    private String refusedLap(Unauthorized lap, Instant startedAt, ApiModel model,
            CredentialPlan credentials, List<Operation> testable) {
        return "restest: the API answered 401 to "
                + (lap.lapRequests() == 1 ? "the one request" : "each of the " + lap.lapRequests()
                        + " requests")
                + " of the opening lap, so the run stopped sending after "
                + DurationText.seconds(Duration.between(startedAt, lap.at())) + " of its "
                + DurationText.human(budget)
                + " budget (schedule.stopWhenTheOpeningLapIsRefused)."
                + KeyUsage.afterARefusedLap(model, credentials, testable);
    }

    /**
     * Explains a document nothing can be done with.
     *
     * <p>Having nothing to test is not the same as having found nothing wrong, and the two must not
     * produce the same answer: an empty report that exits successfully reads as "this API is fine".
     */
    private int nothingToTest(PrintWriter err, ApiModel model, RandomTestCaseGenerator generator) {
        var refused = generator.untestableOperations();
        List<SpecificationIssue> unreadable = model.unreadableOperations();
        int setAside = generator.operationsThePlanSetAside().size();
        // The plan is asked about first, and only about what could be read: an operation the plan
        // set aside is one somebody asked to leave alone, and blaming the document for it would
        // report a plan working exactly as intended as a problem with the API. One that could not
        // be read is said as well, because the plan had nothing to judge there.
        if (refused.isEmpty() && setAside > 0) {
            err.println("restest: the plan keeps this run to no operation at all - the document "
                    + "describes " + setAside + " that could have been tested, and its "
                    + "'operations' filter matches none of them"
                    + (unreadable.isEmpty() ? ""
                            : "; " + unreadable.size() + " more could not be read at all"));
        } else if (refused.isEmpty() && unreadable.isEmpty()) {
            err.println("restest: the document describes no operation that could be tested");
        } else if (refused.isEmpty()) {
            err.println("restest: none of the " + unreadable.size() + " operations in the document "
                    + "can be tested; the first says: " + whyNot(unreadable.get(0)));
        } else {
            // The reason quoted is one the generator gave, whenever it gave one: that operation
            // was read and kept by the plan, so its reason is why this run is empty. One that could
            // not be read may be one the plan would have left alone, and is counted beside it.
            err.println("restest: none of the " + refused.size() + " operations in the document "
                    + "can be tested; the first says: " + refused.values().iterator().next()
                    + (unreadable.isEmpty() ? ""
                            : "; " + unreadable.size() + " more could not be read at all"));
        }
        report(err, model.issues());
        return ExitCode.NOTHING_TO_TEST;
    }

    private void describe(PrintWriter out, ApiModel model, RandomTestCaseGenerator generator,
            SettingsInEffect configuration, List<Operation> testable, CredentialPlan credentials) {
        int setAside = generator.operationsThePlanSetAside().size();
        // Every operation the document describes, including the ones it could not be read for.
        out.println(testable.size() + " of "
                + (testable.size() + generator.untestableOperations().size()
                        + model.unreadableOperations().size() + setAside)
                + " operations can be tested, seed " + generator.seed()
                + ", budget " + DurationText.human(budget));
        // Straight under the count, so that "of them" is read against it.
        KeyUsage.describe(out, model, credentials, testable);
        // Said as its own line rather than folded into the count, because the two are different
        // things: one is what the document makes impossible, the other is what somebody asked for.
        if (setAside > 0) {
            out.println("  " + setAside + " left alone by the plan");
        }
        // The seed has just been printed, and for this plan it promises less than it usually does.
        // Saying so here rather than leaving somebody to find out by running the same command
        // twice and getting two different runs. A run that leaves alone what the API asks it to
        // skips turns when and where the API says, so it is one of those too.
        if (generator.dependsOnTheApisAnswers()
                || configuration.settings().schedule().waitWhenToldTo()) {
            out.println("  what it sends depends on the API's own replies, so the seed alone does "
                    + "not repeat this run" + (keepTheRun ? "" : "; --store keeps what it sent"));
        }
        // An environment variable is invisible in the command somebody typed and in the transcript
        // they paste into a bug report, so a run configured by one has to say so somewhere a person
        // will look. All of them are in report.json; this is the line that sends them there.
        long changed = configuration.rows().stream()
                .filter(row -> row.source() != io.restest.core.settings.SettingSource.DEFAULT)
                .count();
        if (changed > 0) {
            out.println("  " + changed + " setting(s) are not what RESTest does by default; "
                    + "--print-settings lists them with where each came from");
        }
        // A rate somebody changed in a printed file, or gave over one, beside a switch the file
        // still says is off, would let the run go as fast as it can while they believe they
        // promised the rate. An untouched printed file names both and says nothing here.
        EngineSettings engine = configuration.settings().engine();
        if (!engine.limitTheRate() && (engine.mostRequestsPerMinute()
                != EngineSettings.defaults().mostRequestsPerMinute()
                || configuration.sourceOf(RATE).compareTo(configuration.sourceOf(LIMIT)) > 0)) {
            out.println("  engine.mostRequestsPerMinute is " + engine.mostRequestsPerMinute()
                    + ", but engine.limitTheRate is false, so no rate is kept to");
        }
        report(out, model.issues());
        out.println();
    }

    /**
     * Every key handed over: the one left in the environment first, then each one typed, in the
     * order typed - which is the order in which a key typed wins over one left in the environment
     * for the same place. An empty variable is how a shell says a variable is not there for one
     * command, so it counts as none, and so does one holding nothing but a line break.
     */
    private List<AuthGiven> keysGiven() {
        List<AuthGiven> given = new ArrayList<>();
        String left = environment.get(AuthGiven.VARIABLE);
        if (left != null && !AuthGiven.fromTheEnvironment(left).isEmpty()) {
            given.add(AuthGiven.fromTheEnvironment(left));
        }
        for (int position = 0; position < keysTyped.size(); position++) {
            given.add(AuthGiven.typed(keysTyped.get(position), position + 1));
        }
        return given;
    }

    /**
     * Why an operation the document could not be read for is not tested, with where it is.
     *
     * <p>Where, because it never became an operation and nothing else about it is known: a document
     * can give two operations one name, and the place in the document is what tells the one that
     * could not be read from the one that could. These are counted and named beside the operations
     * the generator refused, but kept apart from them, because the generator's list is also what it
     * checks before building a request, and the readable one must not be taken for this.
     */
    private static String whyNot(SpecificationIssue unreadable) {
        return unreadable.message() + " (" + unreadable.location() + ")";
    }

    /** Names what could not be read, because skipping something silently is the same as losing it. */
    private static void report(PrintWriter where, List<SpecificationIssue> issues) {
        if (issues.isEmpty()) {
            return;
        }
        where.println(issues.size() + " part(s) of the document could not be read:");
        issues.stream().limit(ISSUES_SHOWN).forEach(issue -> where.println("  " + issue));
        if (issues.size() > ISSUES_SHOWN) {
            where.println("  ... and " + (issues.size() - ISSUES_SHOWN) + " more");
        }
    }
}
