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
import io.restest.core.exec.EngineSettings;
import io.restest.core.exec.HttpEngine;
import io.restest.exec.OkHttpEngine;
import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.ParameterException;
import picocli.CommandLine.UnmatchedArgumentException;

/**
 * The {@code restest} command, with {@code run}, {@code version} and {@code help}. Only
 * {@link #main} ends the program, the one place in RESTest that does. {@link #run(String[])}
 * answers the same number without ending anything, for a test or a program that runs RESTest, and
 * answers whatever breaks inside as well, running out of memory included, since a crash that
 * escaped would end the program with 1, the number of an error found in the API.
 */
@Command(
        name = "restest",
        description = "Black-box testing for REST APIs, from an OpenAPI document.",
        mixinStandardHelpOptions = true,
        versionProvider = ToolVersion.class,
        subcommands = {RunCommand.class, VersionCommand.class, CommandLine.HelpCommand.class},
        synopsisSubcommandLabel = "COMMAND",
        footerHeading = "%nStart with:%n",
        footer = {
                "  restest run openapi.yaml --url http://localhost:8080 --budget 30s",
                "  restest help run",
                "",
                "restest help run also lists the exit codes, and what each one means."},
        // What the command-line framework answers when something fails inside the framework itself
        // rather than in a command - while it writes the help, say. Left alone it answers 1, the
        // number that says an error was found in the API.
        exitCodeOnExecutionException = ExitCode.TOOL_FAILED)
public final class Restest {

    private Restest() {
    }

    /**
     * Runs a command and ends the program with what it answered.
     *
     * @param arguments what was typed after {@code restest}
     */
    public static void main(String[] arguments) {
        int exitCode = ExitCode.TOOL_FAILED;
        try {
            exitCode = run(arguments);
        } catch (Throwable escaped) {
            // Running the command answers for whatever escapes it. What could still get here is a
            // failure in the few lines around it - making somewhere to write, and flushing it -
            // which takes memory already gone; it is said if it can be.
            escaped.printStackTrace();
        } finally {
            // RESTest's number, whatever escaped: Java would otherwise end the program with 1, the
            // number of an error found in the API. A program a signal is ending keeps Java's.
            System.exit(exitCode);
        }
    }

    /**
     * Runs a command and answers the number the command ends with, without ending anything: 0, the
     * run found no error in the API, or a command that runs no test, such as {@code version}; 1, an
     * error found, or a warning when warnings fail the run; 2, a command line, plan, settings file
     * or key that cannot be used; 3, nothing tested; 4, RESTest itself went wrong, also the exit
     * code of a failure that escapes the command, running out of memory included, whose stack trace
     * goes to the error output; 5, the API stopped the run; 130, the run was stopped from outside.
     * A program a signal stops ends with Java's number all the same, such as 130 for Ctrl-C or 143
     * for {@code kill}. After a failure that escapes, requests already sent may still be finishing,
     * for as long as the engine waits for a reply.
     *
     * @param arguments what was typed after {@code restest}
     */
    public static int run(String[] arguments) {
        PrintWriter out = new PrintWriter(System.out, true);
        PrintWriter err = new PrintWriter(System.err, true);
        try {
            return run(arguments, out, err);
        } finally {
            // Flushed, never closed: closing these would close the program's own output, and
            // whatever runs next in the same program would have nowhere to write.
            out.flush();
            err.flush();
        }
    }

    /**
     * As {@link #run(String[])}, writing to {@code out} what the command has to say and to
     * {@code err} what went wrong, so that a test can read back what a person would have seen.
     */
    public static int run(String[] arguments, PrintWriter out, PrintWriter err) {
        // The environment is read here, once, and handed to the command rather than read by it, so
        // that the part of the program deciding what the command does can be given another one.
        return run(arguments, out, err, System.getenv());
    }

    /**
     * As {@link #run(String[], PrintWriter, PrintWriter)}, in {@code environment} rather than the
     * program's own: a test sees what a variable does without setting it on the machine.
     */
    static int run(String[] arguments, PrintWriter out, PrintWriter err,
            Map<String, String> environment) {
        return run(arguments, out, err, environment, OkHttpEngine::new);
    }

    /**
     * As {@link #run(String[], PrintWriter, PrintWriter, Map)}, sending through the engine
     * {@code engines} makes from the engine's settings: a test makes a request fail where only a
     * real failure of the tool would, on the thread it is sent on.
     */
    static int run(String[] arguments, PrintWriter out, PrintWriter err,
            Map<String, String> environment, Function<EngineSettings, HttpEngine> engines) {
        return run(arguments, out, err, environment, engines, StopSignals.shutdownHook());
    }

    /**
     * As {@link #run(String[], PrintWriter, PrintWriter, Map, Function)}, hearing a stop from
     * outside from {@code signals} rather than from Java: a test stops a run when it chooses,
     * without stopping the program the tests run in.
     */
    static int run(String[] arguments, PrintWriter out, PrintWriter err,
            Map<String, String> environment, Function<EngineSettings, HttpEngine> engines,
            StopSignals signals) {
        try {
            return exitCodeOf(arguments, out, err, environment, engines, signals);
        } catch (Throwable failure) {
            // What escapes, such as running out of memory, which the framework lets through, would
            // end the program with 1, the number of an error found in the API. Caught here, not
            // only in main, so that a test or a program running RESTest reads 4 too.
            return saysItBroke(failure, err);
        }
    }

    // The command itself; run gives an exit code to whatever escapes the framework.
    private static int exitCodeOf(String[] arguments, PrintWriter out, PrintWriter err,
            Map<String, String> environment, Function<EngineSettings, HttpEngine> engines,
            StopSignals signals) {
        CommandLine restest = commandLine(out, err, environment, engines, signals);
        // No argument is a mistake: the usage and the exit code 2 say so, where a silent success
        // would not.
        if (arguments.length == 0) {
            restest.usage(err);
            return ExitCode.BAD_COMMAND_LINE;
        }
        // A file of arguments that is there and cannot be read is a mistake in what was typed, and
        // answers 2: read by the framework, it would be a stack trace and 4.
        List<FilesOfArguments.Given> given;
        try {
            given = FilesOfArguments.read(List.of(arguments));
        } catch (FilesOfArguments.CannotBeRead mistake) {
            err.println("restest: " + mistake.getMessage() + ". Name a file whose words are the "
                    + "arguments, or write @@ for an argument that begins with @");
            return ExitCode.BAD_COMMAND_LINE;
        }
        if (hasJoinedAuthKey(given, optionsOf(restest))) {
            err.println("restest: an argument begins with " + AuthGiven.OPTION + " and runs straight "
                    + "on into something else, and is not repeated here in case that is a key: "
                    + "write " + AuthGiven.OPTION + " <key> or " + AuthGiven.OPTION + "=<key>. The "
                    + "value of another option that begins with " + AuthGiven.OPTION + " goes after "
                    + "its '=', as in --out=" + AuthGiven.OPTION + "-results");
            return ExitCode.BAD_COMMAND_LINE;
        }
        return restest.execute(FilesOfArguments.words(given).toArray(String[]::new));
    }

    /**
     * The command line as every run builds it: writing to {@code out} and {@code err}, in plain
     * text, answering a mistake with its number, and starting {@code run} in {@code environment}.
     * A test asks it for the options rather than reading the help.
     */
    static CommandLine commandLine(PrintWriter out, PrintWriter err,
            Map<String, String> environment) {
        return commandLine(out, err, environment, OkHttpEngine::new,
                StopSignals.shutdownHook());
    }

    private static CommandLine commandLine(PrintWriter out, PrintWriter err,
            Map<String, String> environment, Function<EngineSettings, HttpEngine> engines,
            StopSignals signals) {
        CommandLine restest =
                new CommandLine(new Restest(), new StartedIn(environment, engines, signals));
        // The help ends with the page a coding agent learns RESTest from, since an agent reads
        // first the help of a tool it does not know. The page is this version's, which only the
        // running program knows, so the lines are added here and not in the annotation.
        CommandLine.Model.UsageMessageSpec usage = restest.getCommandSpec().usageMessage();
        List<String> footer = new ArrayList<>(List.of(usage.footer()));
        footer.add("");
        footer.add("A coding agent learns to use RESTest from");
        footer.add("  " + pageForCodingAgents(ToolVersion.describing()));
        usage.footer(footer.toArray(String[]::new));
        return restest
                .setOut(out)
                .setErr(err)
                // Plain text on every machine: the framework would colour its output where it
                // believes the terminal can take it, which differs between systems, and a pasted
                // transcript would carry invisible characters that another would not.
                .setColorScheme(CommandLine.Help.defaultColorScheme(CommandLine.Help.Ansi.OFF))
                .setCaseInsensitiveEnumValuesAllowed(true)
                // Files of arguments are read before the framework is handed anything, and not
                // again by it: what the command looks through and what it acts on are one reading.
                .setExpandAtFiles(false)
                .setParameterExceptionHandler(Restest::saysWhatWasWrong)
                // Anything that reaches here is RESTest going wrong rather than the API under test,
                // and the two must not answer the same.
                .setExecutionExceptionHandler(
                        (failure, command, parsed) -> saysItBroke(failure, err));
    }

    /**
     * The address of the page that teaches a coding agent to use RESTest: as it was at the tag of a
     * released {@code version}, such as {@code 2.5.0}, and as it is on {@code master} for any
     * other.
     */
    static String pageForCodingAgents(String version) {
        String at = version.matches("\\d+\\.\\d+\\.\\d+") ? "v" + version : "master";
        return "https://github.com/isa-group/RESTest/blob/" + at + "/docs/for-coding-agents.md";
    }

    // Names the failure and prints its stack trace, for whoever reports it. Saying so can fail in
    // turn, out of memory say, and the exit code is returned all the same.
    private static int saysItBroke(Throwable failure, PrintWriter err) {
        try {
            err.println("restest: the run could not be completed: " + failure);
            failure.printStackTrace(err);
        } catch (Throwable whileSayingSo) {
            // Nothing is left to say it with. The exit code still goes out.
        }
        return ExitCode.TOOL_FAILED;
    }

    private static List<String> optionsOf(CommandLine restest) {
        List<String> options = new ArrayList<>();
        List<CommandLine> commands = new ArrayList<>(List.of(restest));
        commands.addAll(restest.getSubcommands().values());
        for (CommandLine command : commands) {
            command.getCommandSpec().options()
                    .forEach(option -> options.addAll(List.of(option.names())));
        }
        return options;
    }

    // A word such as --authKEY, no option but --auth with a key typed on to it: the framework would
    // repeat it whole. Words in files count. A -- ends the looking, but one in a file only for the
    // rest of that file: more than the framework takes as options, so no key it repeats is missed.
    private static boolean hasJoinedAuthKey(List<FilesOfArguments.Given> given,
            List<String> options) {
        String option = AuthGiven.OPTION;
        for (FilesOfArguments.Given argument : given) {
            switch (argument) {
                case FilesOfArguments.ReadFrom file -> {
                    if (hasJoinedAuthKey(file.holds(), options)) {
                        return true;
                    }
                }
                case FilesOfArguments.Word word -> {
                    String text = word.text();
                    if (text.equals("--")) {
                        return false;
                    }
                    boolean stuck = text.length() > option.length()
                            && text.regionMatches(true, 0, option, 0, option.length())
                            && text.charAt(option.length()) != '=';
                    boolean anOption = options.stream().anyMatch(name -> text.equals(name)
                            || text.startsWith(name + "="));
                    if (stuck && !anOption) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    // As the framework says it, with no key repeated: of what it did not understand, only the
    // names of unknown options are said, up to any =, with its suggestions; any other complaint has
    // every key taken out, since an option missing its value is told what came next.
    private static int saysWhatWasWrong(ParameterException wrong, String[] arguments) {
        CommandLine command = wrong.getCommandLine();
        PrintWriter err = command.getErr();
        if (wrong instanceof UnmatchedArgumentException unmatched) {
            List<String> options = unmatched.getUnmatched().stream()
                    .filter(argument -> argument.startsWith("--"))
                    .map(argument -> argument.contains("=")
                            ? argument.substring(0, argument.indexOf('=')) : argument)
                    .map(Restest::redactAuthSuffix)
                    .toList();
            long others = unmatched.getUnmatched().size() - options.size();
            StringBuilder said = new StringBuilder();
            if (!options.isEmpty()) {
                said.append("Unknown option").append(options.size() == 1 ? "" : "s").append(": ")
                        .append(String.join(", ", options));
            }
            if (others > 0) {
                said.append(said.isEmpty() ? "" : "; ").append(others)
                        .append(others == 1 ? " argument was" : " arguments were")
                        .append(" not understood, and not repeated here in case one is a key");
            }
            err.println(said);
            if (!UnmatchedArgumentException.printSuggestions(unmatched, err)) {
                command.usage(err, command.getColorScheme());
            }
        } else {
            err.println(withoutTheKeys(String.valueOf(wrong.getMessage()), arguments));
            command.usage(err, command.getColorScheme());
        }
        return command.getCommandSpec().exitCodeOnInvalidInput();
    }

    // Of an unknown option that begins with --auth and runs on, only --auth... is said: the rest
    // may be a key.
    private static String redactAuthSuffix(String name) {
        String option = AuthGiven.OPTION;
        return name.length() > option.length()
                && name.regionMatches(true, 0, option, 0, option.length())
                ? name.substring(0, option.length()) + "..." : name;
    }

    /**
     * A complaint with every key typed after {@code --auth} taken out, wherever the framework
     * quoted it: whole, as {@code '<key>'}, or after the option, as {@code --auth=<key>}. The
     * arguments are the words the framework was handed, those of every file of arguments included;
     * whatever follows {@code --auth=} to the end of a line is taken out as well, for a key quoted
     * in some other way than the one it was handed over in.
     */
    static String withoutTheKeys(String complaint, String[] arguments) {
        String hidden = AuthGiven.OPTION + "=<key>";
        List<String> keys = new ArrayList<>();
        for (int i = 0; i < arguments.length; i++) {
            if (arguments[i].equals(AuthGiven.OPTION) && i + 1 < arguments.length) {
                keys.add(arguments[i + 1]);
            } else if (arguments[i].startsWith(AuthGiven.OPTION + "=")) {
                keys.add(arguments[i].substring(AuthGiven.OPTION.length() + 1));
            }
        }
        keys.sort(Comparator.comparingInt(String::length).reversed());
        String said = complaint;
        for (String key : keys) {
            if (!key.isEmpty()) {
                said = said.replace(AuthGiven.OPTION + "=" + key, hidden)
                        .replace("'" + key + "'", "'<key>'");
            }
        }
        int from = said.indexOf(AuthGiven.OPTION + "=");
        while (from >= 0) {
            if (!said.startsWith(hidden, from)) {
                int end = said.indexOf('\n', from);
                end = end < 0 ? said.length() : end;
                boolean quoted = said.charAt(end - 1) == '\'';
                said = said.substring(0, from) + hidden + (quoted ? "'" : "") + said.substring(end);
            }
            from = said.indexOf(AuthGiven.OPTION + "=", from + hidden.length());
        }
        return said;
    }

    // Builds the run command from what it was handed and the clock of the computer, and anything
    // else as the command-line framework would. A class rather than a record, so that printing it
    // never prints the environment, a key left in it included.
    private static final class StartedIn implements CommandLine.IFactory {

        private final Map<String, String> environment;
        private final Function<EngineSettings, HttpEngine> engines;
        private final StopSignals signals;

        StartedIn(Map<String, String> environment, Function<EngineSettings, HttpEngine> engines,
                StopSignals signals) {
            this.environment = Objects.requireNonNull(environment, "environment");
            this.engines = Objects.requireNonNull(engines, "engines");
            this.signals = Objects.requireNonNull(signals, "signals");
        }

        @Override
        public <K> K create(Class<K> kind) throws Exception {
            return kind == RunCommand.class
                    ? kind.cast(new RunCommand(environment, engines, signals,
                            WaitingClock.system()))
                    : CommandLine.defaultFactory().create(kind);
        }
    }
}
