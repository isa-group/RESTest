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
package io.restest.report;

import io.restest.core.execution.Header;
import io.restest.core.execution.HttpRequestRecord;
import io.restest.core.execution.Payload;
import io.restest.core.model.HttpMethod;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

/**
 * Writes a request as a {@code curl} command for a Unix shell, each value in single quotes and
 * the headers the HTTP client adds by itself left out.
 */
public final class CurlCommand {

    // A copied Content-Length, Host or Connection can be wrong for the new request, and curl does
    // not decompress a reply to Accept-Encoding: gzip, which the client adds and decompresses.
    private static final List<String> HEADERS_LEFT_OUT =
            List.of("content-length", "host", "connection", "accept-encoding");

    private CurlCommand() {
    }

    /**
     * The command that sends this request again, written from the record: a key masked in the
     * record is masked in the command.
     */
    public static String of(HttpRequestRecord request) {
        Objects.requireNonNull(request, "request");
        StringBuilder command = new StringBuilder("curl ")
                .append(methodOptions(request.method()))
                .append(' ')
                .append(quoted(request.url()));
        for (Header header : request.headers()) {
            String name = header.name().toLowerCase(Locale.ROOT);
            if (HEADERS_LEFT_OUT.contains(name)) {
                continue;
            }
            command.append(" -H ").append(quoted(header.name() + ": " + header.value()));
        }
        request.body().ifPresent(body -> command.append(' ').append(bodyOptions(body)));
        return command.toString();
    }

    // -i shows the status line and headers. HEAD takes --head: with -X HEAD, curl waits for a body
    // that never comes.
    private static String methodOptions(HttpMethod method) {
        return method == HttpMethod.HEAD ? "--head" : "-i -X " + method.name();
    }

    // A body that is not UTF-8 goes through Base64 and command substitution, which drops NUL bytes
    // and trailing newlines: a body holding either arrives changed.
    private static String bodyOptions(Payload body) {
        return asText(body.content())
                .map(text -> "--data-binary " + quoted(text))
                .orElseGet(() -> "--data-binary \"$(printf %s "
                        + quoted(Base64.getEncoder().encodeToString(body.content()))
                        + " | base64 -d)\"");
    }

    private static Optional<String> asText(byte[] bytes) {
        try {
            return Optional.of(StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes))
                    .toString());
        } catch (CharacterCodingException notText) {
            return Optional.empty();
        }
    }

    // No single quote can be escaped inside single quotes: '\'' closes them, writes one, and
    // opens them again.
    private static String quoted(String value) {
        return "'" + value.replace("'", "'\\''") + "'";
    }
}
