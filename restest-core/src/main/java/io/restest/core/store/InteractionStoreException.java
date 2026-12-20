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
package io.restest.core.store;

/**
 * Thrown when a store cannot write or read the interactions of a run, such as when the disk is full
 * or the file is corrupt. A store throws it rather than lose an interaction without a word.
 */
public class InteractionStoreException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public InteractionStoreException(String message, Throwable cause) {
        super(message, cause);
    }

    public InteractionStoreException(String message) {
        super(message);
    }
}
