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
 * How much a run remembers of what the API returned or accepted, to send it again.
 * {@link SettingKey} says what each setting does.
 *
 * <p>{@code longestValueKept} is in characters, and {@code longestReplyRead} in bytes. While
 * {@code identifiersByResource} is false, {@code identifiersByResourceFirst},
 * {@code pluralIdentifiers} and {@code namesByResource} have no effect.
 *
 * <p>To run without this memory, leave the {@code observed} source out of the plan. A limit of zero
 * may not be enough: with {@code longestReplyRead} at zero, the values of accepted requests can
 * still be remembered.
 */
public record MemorySettings(
        int mostValuesUnderOneName,
        int mostNames,
        int longestValueKept,
        int longestReplyRead,
        int asDeepAsAReplyIsRead,
        boolean identifiersByResource,
        boolean identifiersByResourceFirst,
        boolean rememberAcceptedRequests,
        boolean pluralIdentifiers,
        boolean namesByResource) {

    private static final MemorySettings DEFAULTS = new MemorySettings(20, 2_000, 10_000,
            // longestReplyRead: the memory reads a reply on the thread that delivers the events,
            // and the run waits when that thread falls behind.
            512 * 1024,
            6, true, true, true, true, true);

    public MemorySettings {
        checkNotNegative(mostValuesUnderOneName, "mostValuesUnderOneName");
        checkNotNegative(mostNames, "mostNames");
        checkNotNegative(longestValueKept, "longestValueKept");
        checkNotNegative(longestReplyRead, "longestReplyRead");
        checkNotNegative(asDeepAsAReplyIsRead, "asDeepAsAReplyIsRead");
    }

    private static void checkNotNegative(int value, String what) {
        if (value < 0) {
            throw new IllegalArgumentException(what + " cannot be negative, and zero is the least "
                    + "it can be: " + value);
        }
    }

    public static MemorySettings defaults() {
        return DEFAULTS;
    }
}
