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
package io.restest.gen;

import com.github.curiousoddman.rgxgen.RgxGen;
import com.github.curiousoddman.rgxgen.config.RgxGenOption;
import com.github.curiousoddman.rgxgen.config.RgxGenProperties;
import io.restest.core.settings.GenerationSettings;
import java.util.Objects;
import java.util.Optional;
import java.util.random.RandomGenerator;
import java.util.regex.Pattern;

/**
 * Strings that match the regular expression a specification states for a value, built by rgxgen.
 *
 * <p>It adds what rgxgen does not know: the lengths the shape allows, the lengths worth sending, a
 * limit on what it builds, read before building, and a check of every string with java.util.regex,
 * which reads some expressions differently. An expression matches anywhere in a string, as JSON
 * Schema reads {@code pattern}: {@code @} accepts {@code a@b}.
 */
final class MatchingStrings {

    // The draws for one value: 20 for each character of the shortest allowed length, from 200 to
    // 4,000. rgxgen has no option of length, so a length is met by drawing again.
    private static final int LEAST_ATTEMPTS = 200;
    private static final int MOST_ATTEMPTS = 4_000;
    private static final int ATTEMPTS_PER_CHARACTER = 20;

    // A search for one value also stops once its candidates add up to this many characters.
    private static final int CHARACTERS_BUILT = 1_000_000;

    // Trial draws before the two readings are taken to disagree: several, so that a rule they agree
    // on only at times is not dropped on one draw.
    private static final int PROBES = 8;

    // Tried on an expression that builds only the empty string: ^ accepts it, ^$ does not.
    private static final String A_PLAIN_WORD = "aA0";

    private final String expression;
    private final RgxGen builder;
    private final Pattern checked;
    private final MatchLength possible;
    private final MatchLength allowed;
    private final MatchLength preferred;
    private final int attempts;

    private MatchingStrings(String expression, RgxGen builder, Pattern checked, MatchLength possible,
            MatchLength allowed, MatchLength preferred) {
        this.expression = expression;
        this.builder = builder;
        this.checked = checked;
        this.possible = possible;
        this.allowed = allowed;
        this.preferred = preferred;
        this.attempts = (int) Math.min(MOST_ATTEMPTS,
                Math.max(LEAST_ATTEMPTS, ATTEMPTS_PER_CHARACTER * allowed.shortest()));
    }

    private static MatchLength narrowedTo(MatchLength preferred, long shortest, long ceiling) {
        return new MatchLength(Math.min(Math.max(preferred.shortest(), shortest), ceiling),
                Math.max(Math.min(preferred.longest(), ceiling), shortest));
    }

    /**
     * The strings an expression allows within these lengths.
     *
     * @param allowed the lengths the shape allows
     * @param preferred the lengths worth sending; {@link #next} answers another allowed length only
     *     when it draws none of these
     * @param settings the longest string, and the usual repetitions of {@code *} and {@code +}
     * @param random draws the trial strings
     * @return the strings, or nothing when the shortest allowed length passes the longest string,
     *     or the expression cannot be read, may build strings longer than allowed, constrains
     *     nothing, or java.util.regex refuses every trial string
     */
    static Optional<MatchingStrings> reading(String expression, MatchLength allowed,
            MatchLength preferred, GenerationSettings settings, RandomGenerator random) {
        Objects.requireNonNull(expression, "expression");
        Objects.requireNonNull(settings, "settings");
        Objects.requireNonNull(random, "random");
        long shortest = allowed.shortest();
        long ceiling = Math.min(allowed.longest(), settings.longestString());
        if (shortest > ceiling) {
            return Optional.empty();
        }
        int repetitions = repetitionLimit(shortest, ceiling, settings.usualRepetitions());
        // Read before anything is built: a short expression can ask for more characters than memory
        // holds, and the OutOfMemoryError would not be caught below.
        Optional<MatchLength> couldBe = MatchLength.of(expression, repetitions);
        if (couldBe.isEmpty() || couldBe.orElseThrow().longest() > ceiling) {
            return Optional.empty();
        }
        try {
            Pattern checked = Pattern.compile(expression);
            RgxGenProperties howFarRepetitionsRun = new RgxGenProperties();
            RgxGenOption.INFINITE_PATTERN_REPETITION
                    .setInProperties(howFarRepetitionsRun, repetitions);
            MatchingStrings reading = new MatchingStrings(expression,
                    RgxGen.parse(howFarRepetitionsRun, expression), checked, couldBe.orElseThrow(),
                    new MatchLength(shortest, ceiling), narrowedTo(preferred, shortest, ceiling));
            if (reading.seemsUnconstrained()) {
                return Optional.empty();
            }
            return reading.bothReadingsAgree(random) ? Optional.of(reading) : Optional.empty();
        } catch (RuntimeException cannotRead) {
            // rgxgen and Pattern.compile each throw their own exception for an expression they
            // cannot read.
            return Optional.empty();
        }
    }

    // An empty expression, ^ or (?:) builds only the empty string and accepts any value: honouring
    // it would send only empty values. ^$ asks for the empty string, and is kept.
    private boolean seemsUnconstrained() {
        return possible.longest() == 0 && accepts(A_PLAIN_WORD);
    }

    // rgxgen does not read every expression as java.util.regex does, and may build strings it
    // refuses. Only the spelling is judged here; next judges the length.
    private boolean bothReadingsAgree(RandomGenerator random) {
        for (int probe = 0; probe < PROBES; probe++) {
            if (accepts(builder.generate(random))) {
                return true;
            }
        }
        return false;
    }

    /**
     * One string the expression accepts, of an allowed length, and of a preferred one where it
     * draws one.
     *
     * @return the string, or nothing when no string of an allowed length was found
     */
    Optional<String> next(RandomGenerator random) {
        Objects.requireNonNull(random, "random");
        // No string rgxgen can build has an allowed length.
        if (possible.longest() < allowed.shortest() || possible.shortest() > allowed.longest()) {
            return Optional.empty();
        }
        // When no preferred length is possible, the first string of an allowed length is the
        // answer.
        boolean somethingPreferableExists = possible.shortest() <= preferred.longest()
                && possible.longest() >= preferred.shortest();

        String best = null;
        long built = 0;
        for (int attempt = 0; attempt < attempts && built < CHARACTERS_BUILT; attempt++) {
            String candidate;
            try {
                candidate = builder.generate(random);
            } catch (RuntimeException broke) {
                break;
            }
            built += candidate.length();
            if (candidate.length() < allowed.shortest() || candidate.length() > allowed.longest()
                    || !accepts(candidate)) {
                continue;
            }
            if (candidate.length() >= preferred.shortest()
                    && candidate.length() <= preferred.longest()) {
                return Optional.of(candidate);
            }
            if (best == null || closerToPreferredLength(candidate, best)) {
                best = candidate;
            }
            if (!somethingPreferableExists) {
                return Optional.of(best);
            }
        }
        return Optional.ofNullable(best);
    }

    /** Whether the expression accepts a value made elsewhere. */
    boolean allows(String value) {
        return accepts(value);
    }

    private boolean closerToPreferredLength(String candidate, String best) {
        return distanceFromPreferred(candidate.length()) < distanceFromPreferred(best.length());
    }

    private long distanceFromPreferred(int length) {
        if (length < preferred.shortest()) {
            return preferred.shortest() - length;
        }
        return Math.max(0, length - preferred.longest());
    }

    private boolean accepts(String candidate) {
        return checked.matcher(candidate).find();
    }

    /**
     * Whether a stated expression accepts a value: always when none is stated, or when
     * java.util.regex cannot compile it.
     */
    static boolean allows(Optional<String> expression, String value) {
        if (expression.isEmpty()) {
            return true;
        }
        try {
            return Pattern.compile(expression.get()).matcher(value).find();
        } catch (RuntimeException cannotRead) {
            return true;
        }
    }

    // The usual number, raised to the shortest allowed length, which needs that many, and capped by
    // the longest; at least 1.
    private static int repetitionLimit(long shortest, long longest, int usual) {
        long wanted = Math.min(Math.max(shortest, usual), longest);
        return (int) Math.max(1, wanted);
    }

    @Override
    public String toString() {
        return "strings matching " + expression;
    }
}
