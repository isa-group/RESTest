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
 * The number {@code restest} leaves behind when it finishes, and what each one means.
 *
 * <p>Whatever ran the command - a person, a build server, a script looping over several APIs - reads
 * this number before it reads anything else, and usually instead of reading anything else. So the
 * six values here are a promise to those callers rather than an implementation detail: changing
 * what one of them means breaks somebody's pipeline silently, which is why they are written down in
 * one place with the reasoning attached.
 *
 * <p>The important distinction is between *the API is wrong* and *RESTest is wrong*. Finding an
 * error - the API falling over, never answering, accepting what its document forbids - is the tool
 * working, and it answers 1 so that a build goes red when the software under test is broken. A
 * warning - the API answering something its document does not describe, where the document may be
 * the one out of date - is counted and said, and answers 1 only when the run is told to treat
 * warnings as errors. Not being able to test anything at all, or breaking internally, are different
 * answers, because reacting to them by opening a bug report about the API would waste somebody's
 * afternoon.
 *
 * <p>A run the API itself stopped is another answer again. When the API refuses every request of
 * the run's first round, for want of a key or because the key is wrong, the run stops sending rather
 * than flood it with requests it will refuse, and ends with a number of its own: the API is not
 * broken, and nothing went wrong in RESTest, but there is something to put right before the API can
 * be tested.
 *
 * <p>An operation that had to be skipped is none of these. Documents are written by people about
 * software that has changed since, so skipping part of one is ordinary; the run says what it
 * skipped and carries on.
 *
 * <p>Two more numbers are Java's rather than RESTest's, and are kept rather than replaced: the ones
 * a program stopped from outside ends with, which every shell and every build server already reads
 * as "interrupted". A run stopped that way writes what it found before it ends, and says it was cut
 * short; ending with 0 or 1 afterwards would let a run that was stopped half-way pass for one that
 * finished.
 */
final class ExitCode {

    /**
     * The run finished and found no error in the API. It may have found warnings, and replies it
     * could not check; both are counted in what it printed and wrote. A reply it could not check
     * never changes this, and a warning only when the run is told that warnings fail it.
     */
    static final int NO_ERRORS = 0;

    /**
     * The run finished and found at least one error in the API, or a warning when it was told that
     * warnings fail it. The API is what is wrong, not the tool.
     */
    static final int ERRORS_FOUND = 1;

    /**
     * The command line was wrong. This is the number the command-line framework itself uses for a
     * mistyped option, kept rather than replaced so that both kinds of "you asked for something
     * impossible" read the same.
     */
    static final int BAD_COMMAND_LINE = 2;

    /**
     * There was nothing to test: no operation in the document could be tried, or there is nowhere to
     * send the requests. Nothing was sent, so any report would be empty - and an empty report that
     * exits successfully reads as "this API is fine", which would be a lie.
     */
    static final int NOTHING_TO_TEST = 3;

    /**
     * RESTest itself went wrong. Something failed unexpectedly, part of the reporting broke, a
     * request was lost by the part of the tool that sends it, or an exchange had to be kept without
     * its details, so what was printed may be missing things. A wrong answer presented as a right one
     * is the single failure a testing tool cannot afford, so this is deliberately not reported as
     * either 0 or 1.
     */
    static final int TOOL_FAILED = 4;

    /**
     * The API stopped the run before its time was up: it would not let the run test it. What the
     * run found until then was printed and written, and the report's verdict says why it stopped.
     * Today there is one reason, {@code unauthorized}: the API answered 401 to every request of the
     * opening lap, so whatever key the run held, or not holding one, kept it out of the whole API.
     * The number means the API stopped the run, whatever the reason, so that a later reason is a new
     * word in the report rather than a new number.
     */
    static final int STOPPED_BY_THE_API = 5;

    /**
     * The run was stopped from outside with Ctrl-C, and wrote what it had found until then. This is
     * the number Java ends such a program with, and the one it answers when the order to stop was
     * not a signal at all - in a test, or in a program running RESTest inside itself.
     */
    static final int INTERRUPTED = 130;

    /**
     * The run was stopped from outside with {@code kill} or {@code docker stop}, and wrote what it
     * had found until then. Java ends the program with this number itself; RESTest never answers it,
     * because nothing but the signal tells the two apart.
     */
    static final int TERMINATED = 143;

    private ExitCode() {
    }

    /**
     * Which of the above a finished run deserves. The order of the questions is the contract. "Was
     * the run stopped from outside" comes first, since a program stopped that way ends with Java's
     * number whatever this says. "Did anything break on our side" comes next, before "did we test
     * anything", before "was anything wrong with the API": neither a broken report nor a run that
     * sent nothing can pass for a clean bill of health.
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
     * The number a run ends with when RESTest itself went right, for what the run amounts to.
     *
     * <p>The page a run writes says this number too, read from the verdict in the report, so the
     * two are held to each other. A run stopped from outside ends with Java's number for how it was
     * stopped: {@link #INTERRUPTED} for Ctrl-C, {@link #TERMINATED} otherwise.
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
     * What the run reported against the API. The compiler refuses an {@link OurSide} passed in
     * its place, but not errors and warnings swapped.
     *
     * @param errors faults of a kind that says the API failed at its job
     * @param warnings faults of a kind that says the API answered something its document does not
     *     describe
     */
    record Faults(long errors, long warnings) {
    }
}
