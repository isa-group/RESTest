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

import java.time.Duration;
import java.util.Objects;

/**
 * Limits on reading the document of an API. {@code fetchTimeout} is for a web address: it applies
 * separately to connecting and to each read, so a server that sends slowly can take longer in all.
 * {@code mostBytesRead} is for a file as well.
 */
public record DocumentSettings(Duration fetchTimeout, int mostBytesRead) {

    private static final DocumentSettings DEFAULTS =
            new DocumentSettings(Duration.ofSeconds(10), 64 * 1024 * 1024);

    public DocumentSettings {
        Objects.requireNonNull(fetchTimeout, "fetchTimeout");
        if (fetchTimeout.isNegative() || fetchTimeout.isZero()) {
            throw new IllegalArgumentException("fetchTimeout must be greater than zero, or no "
                    + "description could ever be fetched: " + fetchTimeout);
        }
        if (mostBytesRead < 1) {
            throw new IllegalArgumentException("mostBytesRead must be at least 1; reading none of "
                    + "a description leaves nothing to test: " + mostBytesRead);
        }
    }

    public static DocumentSettings defaults() {
        return DEFAULTS;
    }
}
