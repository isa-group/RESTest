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
package io.restest.core.execution;

import java.util.Objects;
import java.util.Optional;

/**
 * The status line of a reply: the status code, with the reason phrase and the protocol version that
 * come with it. They are one record because neither of the other two arrives without the code, and
 * so that the records that take one, a reply's and a broken reply's, do not take two
 * {@code Optional<String>} side by side, which a caller could swap unseen.
 *
 * @param reasonPhrase present when the protocol carries one and it parsed: HTTP/2 and HTTP/3 carry
 *     none
 * @param protocolVersion the protocol as the engine names it, such as {@code http/1.1}
 */
public record StatusLine(int statusCode, Optional<String> reasonPhrase,
        Optional<String> protocolVersion) {

    public StatusLine {
        Objects.requireNonNull(reasonPhrase, "reasonPhrase");
        Objects.requireNonNull(protocolVersion, "protocolVersion");
    }

    /** A status line with only the code, nothing else known. */
    public static StatusLine of(int statusCode) {
        return new StatusLine(statusCode, Optional.empty(), Optional.empty());
    }
}
