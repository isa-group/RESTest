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

import java.math.BigDecimal;
import java.util.Objects;

/**
 * How a run builds its requests and invents the values in them. {@link SettingKey} says what each
 * setting does.
 *
 * <p>{@code optionalNestingDepth} may not be over {@code hardNestingDepth}, nor
 * {@code usualLongestString} over {@code longestString}, nor {@code usualMostItems} over
 * {@code mostItems}. At zero, {@code nullInOneIn} sends no null of its own.
 *
 * <p>{@code roomAboveIt} is a width, not a ceiling. Without a stated maximum, it counts up from
 * {@code lowestNumber}, or from a higher number if the document makes the values start there. With
 * only a maximum, and that under {@code lowestNumber}, it counts down from the maximum.
 */
public record GenerationSettings(
        int optionalNestingDepth,
        int hardNestingDepth,
        int usualLongestString,
        int longestString,
        BigDecimal lowestNumber,
        BigDecimal roomAboveIt,
        int decimalPlaces,
        int usualMostItems,
        int mostItems,
        double optionalPropertyChance,
        double optionalBodyChance,
        double optionalParameterContinueChance,
        boolean optionalParametersBySize,
        int nullInOneIn,
        int uniqueAttempts,
        int sendableAttempts,
        int writableBodyAttempts,
        boolean impliedFormats,
        double impliedFormatChance,
        boolean omitHalProperties,
        boolean freshWhereMade,
        double freshWhereMadeChance,
        int changedValueAttempts,
        int usualRepetitions) {

    private static final GenerationSettings DEFAULTS = new GenerationSettings(
            4, 8, 64, 10_000, BigDecimal.ZERO, BigDecimal.valueOf(1000), 2, 4, 100,
            0.8, 0.9, 0.5, true, 8, 8, 8, 8, true, 0.5, true, true, 0.3, 4,
            // usualRepetitions: four nested repetitions can build a word of this number to the
            // fourth power. A pattern that could pass longestString, or a stated maxLength, is
            // ignored (ADR-0022).
            8);

    public GenerationSettings {
        Objects.requireNonNull(lowestNumber, "lowestNumber");
        Objects.requireNonNull(roomAboveIt, "roomAboveIt");
        checkWritable(lowestNumber, "lowestNumber");
        checkWritable(roomAboveIt, "roomAboveIt");
        // BigDecimal.equals tells 1000 from 1E+3. Without trailing zeros, these settings read back
        // from a printed file equal the ones printed.
        lowestNumber = lowestNumber.stripTrailingZeros();
        roomAboveIt = roomAboveIt.stripTrailingZeros();
        checkAtLeastOne(optionalNestingDepth, "optionalNestingDepth");
        checkAtLeastOne(hardNestingDepth, "hardNestingDepth");
        checkAtLeastOne(usualLongestString, "usualLongestString");
        checkAtLeastOne(longestString, "longestString");
        checkAtLeastOne(usualMostItems, "usualMostItems");
        checkAtLeastOne(mostItems, "mostItems");
        checkAtLeastOne(uniqueAttempts, "uniqueAttempts");
        checkAtLeastOne(sendableAttempts, "sendableAttempts");
        checkAtLeastOne(writableBodyAttempts, "writableBodyAttempts");
        checkAtLeastOne(changedValueAttempts, "changedValueAttempts");
        checkAtLeastOne(usualRepetitions, "usualRepetitions");
        checkProbability(optionalPropertyChance, "optionalPropertyChance");
        checkProbability(optionalBodyChance, "optionalBodyChance");
        checkProbability(optionalParameterContinueChance, "optionalParameterContinueChance");
        checkProbability(impliedFormatChance, "impliedFormatChance");
        checkProbability(freshWhereMadeChance, "freshWhereMadeChance");
        if (decimalPlaces < 0) {
            throw new IllegalArgumentException("decimalPlaces cannot be negative; zero invents "
                    + "whole numbers where decimals are allowed: " + decimalPlaces);
        }
        if (nullInOneIn < 0) {
            throw new IllegalArgumentException("nullInOneIn cannot be negative; zero never sends "
                    + "nothing at all where nothing is allowed: " + nullInOneIn);
        }
        if (hardNestingDepth < optionalNestingDepth) {
            throw new IllegalArgumentException("hardNestingDepth (" + hardNestingDepth + ") is "
                    + "below optionalNestingDepth (" + optionalNestingDepth + "), which would stop "
                    + "generation before it stopped adding what is optional");
        }
        if (longestString < usualLongestString) {
            throw new IllegalArgumentException("longestString (" + longestString + ") is below "
                    + "usualLongestString (" + usualLongestString + "), so an ordinary invented "
                    + "word would be longer than the longest one allowed");
        }
        if (mostItems < usualMostItems) {
            throw new IllegalArgumentException("mostItems (" + mostItems + ") is below "
                    + "usualMostItems (" + usualMostItems + "), so an ordinary invented list would "
                    + "be longer than the longest one allowed");
        }
        if (roomAboveIt.signum() < 0) {
            throw new IllegalArgumentException("roomAboveIt is how far above the lowest an "
                    + "invented number may go, so it cannot be negative; zero invents the lowest "
                    + "and nothing else: " + roomAboveIt);
        }
    }

    private static void checkAtLeastOne(int value, String what) {
        if (value < 1) {
            throw new IllegalArgumentException(what + " must be at least 1, or nothing could be "
                    + "invented at all: " + value);
        }
    }

    private static void checkProbability(double value, String what) {
        if (!(value >= 0) || value > 1) {
            throw new IllegalArgumentException(what + " is how often something happens, so it lies "
                    + "between 0 and 1: " + value);
        }
    }

    private static void checkWritable(BigDecimal value, String what) {
        if (WrittenNumber.tooLongToWrite(value)) {
            throw new IllegalArgumentException(what + " takes more than " + WrittenNumber.LONGEST
                    + " characters to write down, which is longer than anything a request could "
                    + "carry");
        }
    }

    public static GenerationSettings defaults() {
        return DEFAULTS;
    }
}
