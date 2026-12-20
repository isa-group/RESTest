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

import io.restest.core.model.HttpMethod;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * One request with every value filled in: the method, the URL, the headers and the body, as an
 * engine sent it, or, when it never left, as it was to be sent. Which headers an engine adds, and
 * which request of a redirect it records, are the engine's.
 *
 * <p>An engine behind {@link io.restest.core.auth.CredentialedEngine} records a key handed over
 * with {@code --auth} as sent. In an interaction {@code CredentialedEngine} passes on, text such as
 * {@code REDACTED-AUTH.api_key} stands in its place, or, when the key could not be picked out,
 * {@code REDACTED-AUTH} stands for the URL and every header value, and the body is left out.
 *
 * @param url the URL, the path parameters filled in and the query string added
 * @param headers in the order sent, repeats kept
 */
public record HttpRequestRecord(HttpMethod method, String url, List<Header> headers,
        Optional<Payload> body) {

    public HttpRequestRecord {
        Objects.requireNonNull(method, "method");
        Objects.requireNonNull(url, "url");
        Objects.requireNonNull(headers, "headers");
        Objects.requireNonNull(body, "body");
        if (url.isBlank()) {
            throw new IllegalArgumentException("a request has a URL");
        }
        headers = List.copyOf(headers);
    }

    /** A request with no headers and no body. */
    public static HttpRequestRecord of(HttpMethod method, String url) {
        return new HttpRequestRecord(method, url, List.of(), Optional.empty());
    }

    /** Every value of the header {@code name}, without regard to case, in the order sent. */
    public List<String> headerValues(String name) {
        return Headers.valuesOf(headers, name);
    }

    /**
     * The method, the URL, the names of the headers and a summary of the body. The URL is printed
     * whole, so a key in it shows; no value of a header and no byte of the body is printed.
     */
    @Override
    public String toString() {
        List<String> names = headers.stream().map(Header::name).toList();
        return "HttpRequestRecord[" + method + " " + url + ", headers=" + names + ", body="
                + body.map(Object::toString).orElse("none") + "]";
    }
}
