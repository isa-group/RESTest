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

/**
 * What a finished run amounts to, in one word: whether it found errors in the API, found none, or
 * could not say because nothing was tested or the run was stopped.
 *
 * <p>A report writes it, and the exit code is worked out by the same rule, {@link #of}; only the
 * exit code says whether RESTest itself failed.
 */
public enum Verdict {

    /** Stopped from outside, by Ctrl-C for example, before its time ran out. */
    STOPPED("stopped"),

    /**
     * The API answered 401 to every request of the opening lap, so the run stopped sending before
     * its time ran out.
     */
    UNAUTHORIZED("unauthorized"),

    /**
     * Not one request went out: none could be built from the document, or the time ran out before
     * the first.
     */
    NOTHING_TESTED("nothingTested"),

    /** Requests went out and not one of them was answered. */
    NOTHING_ANSWERED("nothingAnswered"),

    /** At least one error was found in the API. */
    ERRORS_FOUND("errorsFound"),

    /** No error, but warnings, and the run was told that warnings fail it. */
    FAILED_ON_WARNINGS("failedOnWarnings"),

    /** No error was found; there may have been warnings, which did not fail the run. */
    NO_ERRORS_FOUND("noErrorsFound");

    private final String word;

    Verdict(String word) {
        this.word = word;
    }

    /** The word a report writes for it. */
    public String word() {
        return word;
    }

    /** What stopped a run before its time ran out, if anything did. */
    public enum Stop {
        /** Nothing did: the run ended when its time, or the requests it was allowed, ran out. */
        NONE,
        /** It was stopped from outside: with Ctrl-C, {@code kill}, a container being stopped. */
        FROM_OUTSIDE,
        /** The API answered 401 to every request of the opening lap, so the run stopped sending. */
        UNAUTHORIZED;

        /**
         * What stopped a run: {@link #FROM_OUTSIDE} when it was stopped from outside, even if the
         * API stopped it too.
         *
         * @param cutShort whether it was stopped from outside
         * @param unauthorized whether it stopped sending because the API refused its opening lap
         */
        public static Stop of(boolean cutShort, boolean unauthorized) {
            if (cutShort) {
                return FROM_OUTSIDE;
            }
            return unauthorized ? UNAUTHORIZED : NONE;
        }
    }

    /**
     * The first verdict that applies: stopped from outside, stopped by the API, nothing sent,
     * nothing answered, errors found, then warnings when they fail the run; otherwise no errors
     * found.
     *
     * @param sent how many requests went out
     * @param answered how many of them came back with a reply
     * @param warningsFail whether warnings fail the run, as errors do
     */
    public static Verdict of(Stop stop, long sent, long answered, long errors, long warnings,
            boolean warningsFail) {
        if (stop == Stop.FROM_OUTSIDE) {
            return STOPPED;
        }
        if (stop == Stop.UNAUTHORIZED) {
            return UNAUTHORIZED;
        }
        if (sent == 0) {
            return NOTHING_TESTED;
        }
        if (answered == 0) {
            return NOTHING_ANSWERED;
        }
        if (errors > 0) {
            return ERRORS_FOUND;
        }
        return warningsFail && warnings > 0 ? FAILED_ON_WARNINGS : NO_ERRORS_FOUND;
    }
}
