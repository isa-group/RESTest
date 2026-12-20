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

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * One attempt to send a {@link TestCase}: the request, how it ended, when, and how long it took. An
 * engine gives one back for a test case handed to it, sent or not; a test case never handed to an
 * engine has none. The oracles judge it, and a store can keep it. A later test case names it by its
 * identifier when a value is {@link ValueOrigin.Derived} from it.
 *
 * @param id its identifier, kept when it is stored and read back
 * @param outcome a whole reply, part of one, or none
 * @param sentAt when the request went out, or, for one never sent, when the engine gave it up
 * @param elapsed how long the attempt took, from sending to its outcome
 */
public record Interaction(
        InteractionId id,
        TestCase testCase,
        HttpRequestRecord request,
        InteractionOutcome outcome,
        Instant sentAt,
        Duration elapsed) {

    public Interaction {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(testCase, "testCase");
        Objects.requireNonNull(request, "request");
        Objects.requireNonNull(outcome, "outcome");
        Objects.requireNonNull(sentAt, "sentAt");
        Objects.requireNonNull(elapsed, "elapsed");
        if (elapsed.isNegative()) {
            throw new IllegalArgumentException("elapsed time cannot be negative: " + elapsed);
        }
    }

    /** A fresh interaction that received a well-formed response. */
    public static Interaction answered(TestCase testCase, HttpRequestRecord request,
            HttpResponseRecord response, Instant sentAt, Duration elapsed) {
        return new Interaction(InteractionId.generate(), testCase, request,
                new InteractionOutcome.Answered(response), sentAt, elapsed);
    }

    /** A fresh interaction that got part of a reply, as {@code outcome} says. */
    public static Interaction malformedResponse(TestCase testCase, HttpRequestRecord request,
            InteractionOutcome.MalformedResponse outcome, Instant sentAt, Duration elapsed) {
        return new Interaction(InteractionId.generate(), testCase, request, outcome, sentAt,
                elapsed);
    }

    /**
     * A fresh interaction that got no reply, and did not end with one of the engine's time limits
     * running out.
     */
    public static Interaction transportFailure(TestCase testCase, HttpRequestRecord request,
            String reason, Instant sentAt, Duration elapsed) {
        return transportFailure(testCase, request, reason, Optional.empty(), sentAt, elapsed);
    }

    /**
     * A fresh interaction that got no reply, saying what the engine was still waiting for when one
     * of its time limits ran out, if one did.
     */
    public static Interaction transportFailure(TestCase testCase, HttpRequestRecord request,
            String reason, Optional<InteractionOutcome.TransportFailure.Wait> timedOutWaitingFor,
            Instant sentAt, Duration elapsed) {
        return new Interaction(InteractionId.generate(), testCase, request,
                new InteractionOutcome.TransportFailure(reason, timedOutWaitingFor), sentAt,
                elapsed);
    }

    /** The response received, if the attempt got a well-formed one. */
    public Optional<HttpResponseRecord> response() {
        return outcome instanceof InteractionOutcome.Answered answered
                ? Optional.of(answered.response())
                : Optional.empty();
    }

    /** Whether this attempt received a well-formed response. */
    public boolean isAnswered() {
        return outcome instanceof InteractionOutcome.Answered;
    }

    /**
     * Whether one of the engine's time limits ran out while it waited for a reply on a connection
     * open to the API, {@link InteractionOutcome.TransportFailure.Wait#REPLY}: the API had the
     * request and kept it.
     */
    public boolean timedOutWaitingForAReply() {
        return outcome instanceof InteractionOutcome.TransportFailure failure
                && failure.timedOutWaitingFor().orElse(null)
                        == InteractionOutcome.TransportFailure.Wait.REPLY;
    }

    /**
     * The status code of the reply, a broken one included, whose status line came before the body
     * that broke off; empty with no reply, or with a broken one whose status line did not parse.
     */
    public Optional<Integer> statusCode() {
        return switch (outcome) {
            case InteractionOutcome.Answered answered ->
                    Optional.of(answered.response().statusCode());
            case InteractionOutcome.MalformedResponse malformed ->
                    malformed.statusLine().map(StatusLine::statusCode);
            case InteractionOutcome.TransportFailure ignored -> Optional.empty();
        };
    }

    /**
     * Every value of the header {@code name}, such as {@code Retry-After}, in the reply, without
     * regard to case and in the order received: a broken reply has the headers that came before its
     * body, and no reply has none.
     */
    public List<String> responseHeaderValues(String name) {
        Objects.requireNonNull(name, "name");
        return switch (outcome) {
            case InteractionOutcome.Answered answered -> answered.response().headerValues(name);
            case InteractionOutcome.MalformedResponse malformed ->
                    Headers.valuesOf(malformed.headers(), name);
            case InteractionOutcome.TransportFailure ignored -> List.of();
        };
    }
}
