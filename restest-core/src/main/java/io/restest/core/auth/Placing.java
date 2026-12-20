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
package io.restest.core.auth;

import io.restest.core.execution.BodyValue;
import io.restest.core.execution.Header;
import io.restest.core.execution.HttpRequestRecord;
import io.restest.core.execution.Payload;
import io.restest.core.execution.TestCase;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

/**
 * Writes keys into a request already built, the only place a key is written into one. A header of
 * the name of the key is replaced; so is a parameter of that name in the query, the key written as
 * the generator writes an address; a cookie joins the one {@code Cookie} header as it was given,
 * since RFC 6265 gives a cookie no encoding; a field goes at the end of a web form.
 *
 * <p>A field is added only to a body that is a form written from its fields. A body sent as a text
 * of its own, such as one a mutation broke on purpose, is sent as the test case says it was.
 */
final class Placing {

    private Placing() {
    }

    /** The request with every key in its place. */
    static HttpRequestRecord placed(List<Credential> credentials, TestCase testCase,
            HttpRequestRecord request) {
        if (credentials.isEmpty()) {
            return request;
        }
        String url = request.url();
        List<Header> headers = new ArrayList<>(request.headers());
        Optional<Payload> body = request.body();
        for (Credential credential : credentials) {
            String name = credential.place().name();
            String value = credential.secret().value();
            switch (credential.place().where()) {
                case HEADER -> {
                    headers.removeIf(header -> header.name().equalsIgnoreCase(name));
                    headers.add(Header.of(name, value));
                }
                case QUERY -> url = withParameter(url, name, value);
                case COOKIE -> headers = withCookie(headers, name, value);
                case FORM_FIELD -> body = withField(body, testCase, name, value);
            }
        }
        return new HttpRequestRecord(request.method(), url, headers, body);
    }

    /**
     * The address with the parameter in its query, and no other of that name: before a fragment if
     * the address has one, since what follows a {@code #} is never sent.
     */
    static String withParameter(String url, String name, String value) {
        int hash = url.indexOf('#');
        String fragment = hash < 0 ? "" : url.substring(hash);
        String beforeTheFragment = hash < 0 ? url : url.substring(0, hash);
        int question = beforeTheFragment.indexOf('?');
        String address = question < 0 ? beforeTheFragment : beforeTheFragment.substring(0, question);
        String query = question < 0 ? "" : beforeTheFragment.substring(question + 1);
        List<String> pairs = withoutTheName(query, name, "&");
        pairs.add(Encoding.percent(name) + "=" + Encoding.percent(value));
        return address + "?" + String.join("&", pairs) + fragment;
    }

    /**
     * The headers with the cookie added to the one {@code Cookie} header, or in one of its own.
     * Every other cookie stays exactly as it was written, so that what a test case says was sent is
     * what was sent; only a cookie of the same name goes.
     */
    static List<Header> withCookie(List<Header> headers, String name, String value) {
        List<Header> written = new ArrayList<>(headers);
        String pair = name + "=" + value;
        for (int i = 0; i < written.size(); i++) {
            Header header = written.get(i);
            if (header.name().equalsIgnoreCase("Cookie")) {
                List<String> others = new ArrayList<>();
                for (String cookie : header.value().split(";", -1)) {
                    if (!nameOf(cookie).trim().equals(name)) {
                        others.add(cookie);
                    }
                }
                String kept = String.join(";", others);
                written.set(i, Header.of(header.name(),
                        kept.isBlank() ? pair : kept + "; " + pair));
                return written;
            }
        }
        written.add(Header.of("Cookie", pair));
        return written;
    }

    private static Optional<Payload> withField(Optional<Payload> body, TestCase testCase,
            String name, String value) {
        Optional<BodyValue> chosen = testCase.body();
        boolean aFormOfFields = body.isPresent() && chosen.isPresent()
                && ModelToFillIn.FORM.equals(chosen.get().mediaType())
                && chosen.get().sentAs().isEmpty();
        if (!aFormOfFields) {
            return body;
        }
        Payload payload = body.get();
        String text = new String(payload.content(), StandardCharsets.UTF_8);
        List<String> fields = withoutTheName(text, name, "&");
        fields.add(Encoding.percent(name) + "=" + Encoding.percent(value));
        return Optional.of(Payload.of(String.join("&", fields).getBytes(StandardCharsets.UTF_8),
                payload.mediaType()));
    }

    private static List<String> withoutTheName(String written, String name, String separator) {
        List<String> pieces = new ArrayList<>();
        if (written.isEmpty()) {
            return pieces;
        }
        for (String piece : Arrays.asList(written.split(separator, -1))) {
            if (piece.isEmpty() || !Encoding.decoded(nameOf(piece)).equals(name)) {
                pieces.add(piece);
            }
        }
        return pieces;
    }

    private static String nameOf(String piece) {
        int equals = piece.indexOf('=');
        return equals < 0 ? piece : piece.substring(0, equals);
    }
}
