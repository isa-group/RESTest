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

/**
 * Which changes a run makes to requests that the API has accepted, and how large they are.
 * {@link SettingKey} says what each setting does.
 *
 * <p>A kind of change is made only while its own switch and {@code violations} are both on. A run
 * changes requests only if its plan has a strategy for that. With every change off, that strategy
 * builds ordinary requests.
 */
public record MutationSettings(
        boolean violations,
        boolean dropRequired,
        boolean wrongLocation,
        boolean wrongType,
        boolean outsideABound,
        boolean breakAnEnumeration,
        boolean breakAPattern,
        boolean breakAFormat,
        boolean sendNull,
        boolean sendEmpty,
        boolean oversize,
        boolean wrongRoot,
        boolean emptyBody,
        boolean notJson,
        boolean wrongContentType,
        boolean beyondItsWidth,
        int acceptedKept,
        int oversizedLength,
        int oversizedItems) {

    private static final MutationSettings DEFAULTS = new MutationSettings(
            true,
            true, true, true, true, true, true, true, true, true, true,
            true, true, true, true, true,
            16, 10_000, 1_000);

    public MutationSettings {
        checkAtLeastOne(acceptedKept, "acceptedKept");
        checkAtLeastOne(oversizedLength, "oversizedLength");
        checkAtLeastOne(oversizedItems, "oversizedItems");
    }

    public static MutationSettings defaults() {
        return DEFAULTS;
    }

    public MutationSettings withNothingChanged() {
        return new MutationSettings(false, dropRequired, wrongLocation, wrongType, outsideABound,
                breakAnEnumeration, breakAPattern, breakAFormat, sendNull, sendEmpty, oversize,
                wrongRoot,
                emptyBody, notJson, wrongContentType, beyondItsWidth, acceptedKept,
                oversizedLength, oversizedItems);
    }

    private static void checkAtLeastOne(int value, String name) {
        if (value < 1) {
            throw new IllegalArgumentException(name + " must be at least 1: " + value);
        }
    }
}
