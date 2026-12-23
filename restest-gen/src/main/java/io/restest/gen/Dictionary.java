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

import io.restest.core.gen.ValueRequest;
import io.restest.core.json.JsonValue;
import java.util.List;

/**
 * A named list of values, and the ones it offers for one input.
 *
 * <p>{@link ValueDictionary} holds a dictionary a person gives, by operation and place;
 * {@link ValuesByKind} holds the fuzzing list RESTest carries, by kind of value;
 * {@link ObservedValues.Remembered} keeps the values {@link ObservedValues} records in a run, by
 * name or by shape. A plan names a dictionary by {@link #name}. Which of the values offered suit a
 * request is decided by whoever asks.
 */
public interface Dictionary {

    /**
     * The values this dictionary offers for one input, in the order it holds them.
     *
     * @param request what a value is wanted for
     * @return the values, or an empty list when this dictionary knows nothing about it
     */
    List<JsonValue> valuesFor(ValueRequest request);

    /** What this dictionary is called, by which a plan names it. */
    String name();
}
