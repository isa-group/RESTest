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

/** Holds the name of the list of awkward values that RESTest carries to push at an API with. */
final class FuzzingList {

    /**
     * The {@code name} inside {@code fuzzing-dictionary.yaml}: a change to one needs the same
     * change to the other. Reserved: a person's dictionary file with this {@code name} is refused.
     */
    static final String NAME = "fuzzing";

    private FuzzingList() {
    }
}
