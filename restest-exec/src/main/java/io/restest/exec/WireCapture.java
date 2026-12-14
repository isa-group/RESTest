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
package io.restest.exec;

import io.restest.core.execution.Header;
import io.restest.core.execution.HttpRequestRecord;
import io.restest.core.model.HttpMethod;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import okhttp3.Interceptor;
import okhttp3.Request;
import okhttp3.Response;

/**
 * Records a request that carries a {@link Slot} as it reaches the network, with the headers OkHttp
 * added, and notes while its connection awaits a reply. Installed as a network interceptor, it runs
 * once a connection is open.
 */
final class WireCapture implements Interceptor {

    /**
     * The record of one request: as it left, or as given until then. Its body is the one given,
     * since reading back an OkHttp request body means writing it a second time.
     */
    static final class Slot {

        private final HttpRequestRecord asked;
        private volatile HttpRequestRecord sent;
        private volatile boolean awaitingAReply;

        Slot(HttpRequestRecord asked) {
            this.asked = Objects.requireNonNull(asked, "asked");
        }

        HttpRequestRecord sent() {
            HttpRequestRecord captured = sent;
            return captured == null ? asked : captured;
        }

        /**
         * Whether a connection is open with no status line and headers back on it yet: the latest
         * connection, when redirections are followed.
         */
        boolean awaitingAReply() {
            return awaitingAReply;
        }
    }

    @Override
    public Response intercept(Chain chain) throws IOException {
        Request request = chain.request();
        Slot slot = request.tag(Slot.class);
        if (slot == null) {
            return chain.proceed(request);
        }
        if (slot.sent == null) {
            // The first hop only: with redirections followed, this runs once per hop.
            slot.sent = record(request, slot.asked);
        }
        // Left set if the attempt fails before the status line and headers arrive.
        slot.awaitingAReply = true;
        Response response = chain.proceed(request);
        slot.awaitingAReply = false;
        return response;
    }

    private static HttpRequestRecord record(Request request, HttpRequestRecord asked) {
        List<Header> headers = new ArrayList<>();
        okhttp3.Headers sent = request.headers();
        for (int i = 0; i < sent.size(); i++) {
            headers.add(Header.of(sent.name(i), sent.value(i)));
        }
        HttpMethod method = HttpMethod.named(request.method()).orElse(asked.method());
        return new HttpRequestRecord(method, request.url().toString(), headers, asked.body());
    }
}
