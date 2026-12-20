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

import io.restest.report.Verdict;

/**
 * The numbers {@code restest} ends with. Scripts and build servers act on them first, and often
 * alone, so changing what one means would break them silently. An error found in the API answers 1,
 * so that a build goes red; a warning, where the document may be the one out of date, answers 1
 * only when the run is told that warnings fail it. A run that tested nothing, a failure of RESTest
 * itself and a run the API stopped each have a number of their own, since none of them says that
 * the API is broken. A run stopped from outside ends with Java's number for it, so that it does not
 * pass for one that finished.
 */
final class ExitCode {

    /**
     * The run finished and found no error in the API. Replies it could not check do not change
     * that, nor do warnings unless the run was told that they fail it; both are counted in what it
     * printed and wrote.
     */
    static final int NO_ERRORS = 0;

    /**
     * The run finished and found at least one error in the API, or a warning when it was told that
     * warnings fail it. The API is what is wrong, not the tool.
     */
    static final int ERRORS_FOUND = 1;

    /**
     * The command line was wrong, or a plan, a settings file or a key it named could not be used;
     * nothing was sent. The command-line framework answers a mistyped option with the same number.
     */
    static final int BAD_COMMAND_LINE = 2;

    /**
     * Nothing was tested: no operation of the document can be tried, there is no address to send
     * requests to or nowhere to write the results, or not one request was answered. Not 0, since a
     * report of nothing tested that answered 0 would read as an API with nothing wrong.
     */
    static final int NOTHING_TO_TEST = 3;

    /**
     * RESTest itself went wrong: something failed unexpectedly, a listener or a rule failed, an
     * event never reached the listeners, the engine lost a request, or an exchange was kept without
     * its details. What was printed may be incomplete and is no verdict on the API, so this is
     * neither 0 nor 1.
     */
    static final int TOOL_FAILED = 4;

    /**
     * The API stopped the run before its time was up; what the run found until then was printed and
     * written. The verdict of the report says why: today always {@code unauthorized}, a 401 to
     * every request of the opening lap. A later reason will be a new verdict, not a new number.
     */
    static final int STOPPED_BY_THE_API = 5;

    /**
     * The run was stopped from outside with Ctrl-C. Java ends the program with this number, and the
     * command answers it for a stop that came with no signal too, as in a test. The run wrote what
     * it found until then, unless it had not begun testing or ran out of time to write.
     */
    static final int INTERRUPTED = 130;

    /**
     * The run was stopped from outside with {@code kill} or {@code docker stop}; what it wrote is
     * as for {@link #INTERRUPTED}. Java ends the program with this number itself; the command never
     * answers it, since only the signal tells the two apart.
     */
    static final int TERMINATED = 143;

    private ExitCode() {
    }

    /**
     * The number a finished run ends with. The order of the questions is the contract: stopped from
     * outside first, since a program stopped by a signal ends with Java's number whatever this
     * answers; then a failure of RESTest, a lost request included; then the verdict the report
     * writes, so that neither a broken report nor a run that sent nothing passes for a clean one.
     *
     * @param outcome what the loop did with the time, {@code null} when no loop ran
     * @param warningsFail whether the run was told that warnings fail it, as errors do
     */
    static int of(RunLoop.Outcome outcome, OurSide ourSide, Faults faults, boolean warningsFail) {
        if (outcome != null && outcome.cutShort()) {
            return INTERRUPTED;
        }
        if (ourSide.failures() > 0 || ourSide.eventsNeverHeard() > 0
                || ourSide.keptWithoutTheirDetails() > 0) {
            return TOOL_FAILED;
        }
        // Before asking whether anything was tested: a run in which RESTest lost every request it
        // sent tested nothing, and the reason is RESTest, not the address it was pointed at.
        if (outcome != null && outcome.lost() > 0) {
            return TOOL_FAILED;
        }
        // The rest is the verdict every report writes, asked by the same rule, so that the number a
        // script reads and the word a report says cannot disagree. A run stopped from outside was
        // answered above.
        boolean ran = outcome != null;
        return of(Verdict.of(Verdict.Stop.of(false, ran && outcome.refusedLap().isPresent()),
                ran ? outcome.sent() : 0, ran ? outcome.answered() : 0, faults.errors(),
                faults.warnings(), warningsFail));
    }

    /**
     * The number of a verdict, when RESTest itself went right; the page a run writes gives these
     * numbers too, held to this by a test. For {@code STOPPED} this answers {@link #INTERRUPTED},
     * the number of Ctrl-C; a program stopped by another signal ends with Java's number for it,
     * such as {@link #TERMINATED} for {@code kill}.
     */
    static int of(Verdict verdict) {
        return switch (verdict) {
            case STOPPED -> INTERRUPTED;
            case UNAUTHORIZED -> STOPPED_BY_THE_API;
            case NOTHING_TESTED, NOTHING_ANSWERED -> NOTHING_TO_TEST;
            case ERRORS_FOUND, FAILED_ON_WARNINGS -> ERRORS_FOUND;
            case NO_ERRORS_FOUND -> NO_ERRORS;
        };
    }

    /**
     * What went wrong in RESTest itself during a run.
     *
     * @param failures listeners that threw while being told something, and judgements a rule failed
     *     to make, added together: either means part of the run was not done
     * @param eventsNeverHeard announcements that never reached the listeners
     * @param keptWithoutTheirDetails exchanges kept without their details, because a key could not
     *     be picked out of them
     */
    record OurSide(long failures, long eventsNeverHeard, long keptWithoutTheirDetails) {
    }

    /**
     * What the run reported against the API.
     *
     * @param errors faults of a kind that says the API failed at its job
     * @param warnings faults of a kind that says the API answered something its document does not
     *     describe
     */
    record Faults(long errors, long warnings) {
    }
}
