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

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * A reply read whole: its status line, headers and body as the engine delivered them, a compressed
 * body possibly decompressed. {@link InteractionOutcome.Answered} carries it; a reply that could
 * not be read whole is an {@link InteractionOutcome.MalformedResponse}. The status code is kept
 * with no check of range, so that a code outside 100 to 599 can be reported.
 *
 * @param statusLine the status code and whatever else of the status line the engine reports
 * @param headers in the order received, repeats kept
 * @param body the body, absent or empty when the reply carried none
 */
public record HttpResponseRecord(StatusLine statusLine, List<Header> headers,
        Optional<Payload> body) {

    public HttpResponseRecord {
        Objects.requireNonNull(statusLine, "statusLine");
        Objects.requireNonNull(headers, "headers");
        Objects.requireNonNull(body, "body");
        headers = List.copyOf(headers);
    }

    /** A response with the given status, nothing else recorded. */
    public static HttpResponseRecord of(int statusCode) {
        return new HttpResponseRecord(StatusLine.of(statusCode), List.of(), Optional.empty());
    }

    public int statusCode() {
        return statusLine.statusCode();
    }

    /** Every value of the header {@code name}, without regard to case, in the order received. */
    public List<String> headerValues(String name) {
        return Headers.valuesOf(headers, name);
    }

    /** The status line and the names of the headers, never the value of a header. */
    @Override
    public String toString() {
        List<String> names = headers.stream().map(Header::name).toList();
        return "HttpResponseRecord[" + statusLine.statusCode()
                + statusLine.reasonPhrase().map(r -> " " + r).orElse("") + ", headers=" + names
                + ", body=" + body.map(Object::toString).orElse("none") + "]";
    }
}
