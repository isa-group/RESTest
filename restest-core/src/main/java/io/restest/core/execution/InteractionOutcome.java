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
 * How an attempt to send a {@link TestCase} ended: with a whole reply, with part of one, or with
 * none. Most checks need a whole reply. Part of one is mostly the API's doing, such as a body
 * shorter than its declared length; no reply is mostly a fact of the attempt, such as a refused
 * connection or a request never sent.
 */
public sealed interface InteractionOutcome {

    /** A whole reply came back. */
    record Answered(HttpResponseRecord response) implements InteractionOutcome {
        public Answered {
            Objects.requireNonNull(response, "response");
        }
    }

    /**
     * Part of a reply came back, but not a whole one, such as a body shorter than its declared
     * length, or a chunked body without its last chunk. The status line is kept whole, since which
     * failures can happen depends on the protocol: chunked encoding exists only under HTTP/1.1.
     * {@code partial} says how many bytes came, not how many were declared: {@code Content-Length}
     * among {@code headers} says that.
     *
     * @param reason what was wrong, fit to print in a report, not a stack trace
     * @param statusLine the status line, when it parsed
     * @param headers the headers that parsed, in the order received, repeats kept
     * @param partial the bytes of the body that came, if any; under
     *     {@link Payload#UNKNOWN_MEDIA_TYPE} when no {@code Content-Type} said what they were
     */
    record MalformedResponse(String reason, Optional<StatusLine> statusLine, List<Header> headers,
            Optional<Payload> partial) implements InteractionOutcome {
        public MalformedResponse {
            Objects.requireNonNull(reason, "reason");
            Objects.requireNonNull(statusLine, "statusLine");
            Objects.requireNonNull(headers, "headers");
            Objects.requireNonNull(partial, "partial");
            if (reason.isBlank()) {
                throw new IllegalArgumentException(
                        "a malformed response must say what was wrong with it");
            }
            headers = List.copyOf(headers);
        }
    }

    /**
     * No reply came back: a connection refused or cut, an address not found, a request never sent,
     * or a time limit of the engine run out. For a time limit, {@code timedOutWaitingFor} says what
     * for: with no connection open, the request never reached the API, as with an address whose
     * packets go nowhere; with one open and no reply, the API had the request and kept it.
     *
     * @param reason what went wrong, fit to print in a report, such as "connection refused", not a
     *     stack trace
     * @param timedOutWaitingFor empty when the attempt ended other than by a time limit
     */
    record TransportFailure(String reason, Optional<Wait> timedOutWaitingFor)
            implements InteractionOutcome {
        public TransportFailure {
            Objects.requireNonNull(reason, "reason");
            Objects.requireNonNull(timedOutWaitingFor, "timedOutWaitingFor");
            if (reason.isBlank()) {
                throw new IllegalArgumentException(
                        "a transport failure must say what went wrong");
            }
        }

        /** What RESTest was still waiting for when one of its time limits ran out. */
        public enum Wait {

            /**
             * A connection to the API: none was open yet, because connecting or agreeing on
             * encryption took longer than RESTest waits. The request never reached the API.
             */
            CONNECTION,

            /**
             * The reply: a connection to the API was open, and no reply's status line and headers
             * had come back, whether the request was still being sent or had been sent in full. The
             * two cannot be told apart, and a request still being sent is rare: the bodies RESTest
             * sends are far smaller than what the computer holds back for a connection, so sending
             * stalls only when the API stops reading a connection it keeps open.
             */
            REPLY
        }
    }
}
