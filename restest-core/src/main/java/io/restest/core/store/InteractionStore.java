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

import io.restest.core.execution.Interaction;
import io.restest.core.execution.InteractionId;
import java.util.List;
import java.util.Optional;

/**
 * Keeps the interactions of a run recorded in it, and gives them back by question or by identifier.
 * Its methods may be called from several threads at once, and several stores may be open in one
 * process.
 *
 * <p>A store that cannot write or read its interactions throws {@link InteractionStoreException},
 * and interactions recorded before and not yet written out may be lost with it.
 */
public interface InteractionStore extends AutoCloseable {

    /**
     * Records {@code interaction}, in place of one recorded under the same identifier. A later
     * {@link #find}, {@link #count} or {@link #byId} sees it, though it may not be written out
     * until {@link #close()}. It may block, such as on a disk: a caller that must not wait hands
     * its interactions to another thread.
     */
    void record(Interaction interaction);

    /**
     * The interactions {@code query} asks for, oldest first by {@link Interaction#sentAt()}, each
     * as it was recorded.
     */
    List<Interaction> find(InteractionQuery query);

    /**
     * How many interactions match the conditions of {@code query}, counted without building them.
     */
    long count(InteractionQuery query);

    /** The interaction recorded under {@code id}, if any. */
    Optional<Interaction> byId(InteractionId id);

    /**
     * Writes out what is recorded and releases what the store holds. A store kept in a file then
     * holds every interaction recorded, except those lost to a failure an earlier call threw. A
     * second call does nothing.
     */
    @Override
    void close();
}
