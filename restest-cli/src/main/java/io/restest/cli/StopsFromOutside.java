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
package io.restest.cli;

import java.util.Objects;

/**
 * Lets a run hear that the program is told to stop from outside, such as by Ctrl-C, {@code kill}
 * or {@code docker stop}. A run is given {@link #shutdownHook()}. A test gives it one that the test
 * sets off itself, since a real signal would end the tests too.
 */
@FunctionalInterface
interface StopsFromOutside {

    /**
     * Arranges for {@code stop} to run when the program is told to stop, until the arrangement is
     * closed. Unless the program is killed outright, it ends only once {@code stop} has returned.
     */
    Arrangement whenStopped(Runnable stop);

    /** An arrangement to hear that the program has been told to stop. */
    interface Arrangement extends AutoCloseable {

        /** Undoes it. Doing so twice, or once the program has begun to end, does nothing. */
        @Override
        void close();
    }

    /**
     * Runs {@code stop} as a shutdown hook, on a thread of its own, once Java begins to end the
     * program: on Ctrl-C, {@code kill}, {@code docker stop} or a closed terminal, for example.
     * {@code kill -9} ends the program at once, a hook still running included, and so does
     * {@code docker stop} once its time is up. In a JVM started with {@code -Xrs}, a signal runs no
     * hook.
     */
    static StopsFromOutside shutdownHook() {
        return stop -> {
            Objects.requireNonNull(stop, "stop");
            Runtime runtime = Runtime.getRuntime();
            Thread hook = Thread.ofPlatform().name("restest-stopped").unstarted(stop);
            try {
                runtime.addShutdownHook(hook);
            } catch (IllegalStateException alreadyEnding) {
                // Java is already ending the program and takes no new hook: nothing to undo.
                return () -> { };
            }
            return () -> {
                try {
                    runtime.removeShutdownHook(hook);
                } catch (IllegalStateException alreadyEnding) {
                    // Java has begun to end the program and has started the hook, which can no
                    // longer be removed and needs no undoing.
                }
            };
        };
    }
}
