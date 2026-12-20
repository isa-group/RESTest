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
package io.restest.core.event;

/**
 * A listener of the events of a run, such as a report, the store or an oracle, subscribed to an
 * {@link EventStream}.
 *
 * <p>It is told one event at a time, on the one thread of the stream, so it may keep a total in a
 * plain field. A slow listener holds up the requests only where the run waits for the listeners,
 * such as when too many events have piled up. A {@link RuntimeException}, a {@link LinkageError} or
 * a {@link StackOverflowError} it throws is counted, and the other listeners still hear the event.
 */
@FunctionalInterface
public interface RunListener {

    void on(RunEvent event);
}
