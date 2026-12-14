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

import io.restest.core.auth.AuthGiven;
import io.restest.core.auth.CredentialPlan;
import io.restest.core.auth.Place;
import io.restest.core.model.ApiModel;
import io.restest.core.model.Operation;
import io.restest.core.model.OperationId;
import io.restest.core.model.SecurityScheme;
import io.restest.report.JsonReport;
import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * How a run uses the keys it was handed: where each one goes, and which keys the document asks for
 * that nobody handed over. The screen and report.json both count only the operations the run can
 * test, by the same rule.
 */
final class KeyUsage {

    // What a token from OAuth 2 or OpenID Connect is sent as, once somebody holds one.
    private static final SecurityScheme.Http A_BEARER_TOKEN =
            new SecurityScheme.Http("bearer", Optional.empty());

    private KeyUsage() {
    }

    /**
     * Prints one indented line for each key handed over, saying where it goes, and one for each key
     * nobody handed over that would go with a testable operation. The lines say "of them" of the
     * testable operations, so they belong straight under the line that counts those.
     */
    static void describe(PrintWriter out, ApiModel model, CredentialPlan credentials,
            List<Operation> testable) {
        Set<OperationId> tested = idsOf(testable);
        for (CredentialPlan.Placed placed : credentials.placed()) {
            long with = placed.operations().stream().filter(tested::contains).count();
            if (with == 0) {
                out.println("  " + placed.named() + " goes with none of them: "
                        + placed.whyWithNone().orElse("the operations it would go with cannot be "
                                + "tested"));
            } else {
                out.println("  " + placed.named() + " goes with " + ofThem(with, tested.size())
                        + ", in " + inWords(placed.places()) + "; what the run writes says "
                        + placed.mask() + " in its place");
            }
        }
        long apiKeySchemeCount = countApiKeySchemes(model);
        for (CredentialPlan.Missing missing : credentials.missing()) {
            long asking = asking(missing, tested);
            if (asking == 0) {
                continue;
            }
            String option = howToGive(missing, apiKeySchemeCount);
            String which = "(" + missing.scheme() + ", in " + missing.place().described() + ")";
            if (missing.askedForNowhere()) {
                out.println("  the document declares an API key it asks for on no operation "
                        + which + ": " + option + " sends it with " + ofThem(asking, tested.size()));
            } else {
                out.println("  " + (asking == tested.size() && asking > 1 ? "all " : "") + asking
                        + " of them " + (asking == 1 ? "asks" : "ask") + " for an API key that was "
                        + "not given " + which + ": " + option + " gives it");
            }
        }
    }

    /**
     * What a run the API refused at its opening lap is told about its keys: each key it held, which
     * the API refused or which was never sent, and how to hand over what the operations no key went
     * with ask for. Each sentence begins with a space, to follow the one that says what happened.
     */
    static String afterARefusedLap(ApiModel model, CredentialPlan credentials,
            List<Operation> testable) {
        StringBuilder said = new StringBuilder();
        List<CredentialPlan.Placed> sent = keysSent(credentials, idsOf(testable));
        for (CredentialPlan.Placed placed : credentials.placed()) {
            if (sent.contains(placed)) {
                said.append(" It held ").append(placed.named()).append(", in ")
                        .append(inWords(placed.places())).append(", and the API refused it: check "
                                + "that it is the right one and that it has not expired.");
            } else {
                // Never sent, so not what the API refused, and checking it would not help.
                said.append(" ").append(capitalised(placed.named())).append(" was never sent: ")
                        .append(placed.whyWithNone().orElse("the operations it would go with "
                                + "cannot be tested")).append(".");
            }
        }
        // The operations no key went with were refused for want of one.
        Set<OperationId> withAKey = sent.stream().flatMap(placed -> placed.operations().stream())
                .collect(Collectors.toSet());
        Set<String> askedFor = testable.stream()
                .filter(operation -> !withAKey.contains(operation.id()))
                .map(model::securityFor).flatMap(Optional::stream)
                .flatMap(requirement -> requirement.schemesNamed().stream())
                .collect(Collectors.toCollection(LinkedHashSet::new));
        List<String> how = new ArrayList<>();
        boolean aToken = false;
        long apiKeySchemeCount = countApiKeySchemes(model);
        for (Map.Entry<String, SecurityScheme> scheme : model.securitySchemes().entrySet()) {
            if (askedFor.contains(scheme.getKey())) {
                howToHandOver(scheme.getKey(), scheme.getValue(), credentials, apiKeySchemeCount)
                        .ifPresent(how::add);
                aToken |= scheme.getValue() instanceof SecurityScheme.Other other
                                && !isACertificate(other)
                        || scheme.getValue() instanceof SecurityScheme.Http http && isBearer(http);
            }
        }
        // Handed none is not sent none: a key that goes with no operation was handed over, and is
        // said above.
        boolean handedNone = credentials.placed().isEmpty();
        if (!how.isEmpty()) {
            said.append(handedNone ? " It was handed no key, and the document asks for "
                    : " The operations no key went with ask for ")
                    .append(String.join("; and ", how)).append(".");
            if (aToken) {
                said.append(" RESTest does not yet sign in by itself to get a token.");
            }
        } else if (handedNone) {
            said.append(" It was handed no key, and the document declares "
                    + (model.securitySchemes().isEmpty() ? "none" : "none RESTest can say how to "
                            + "hand over")
                    + ": " + AuthGiven.OPTION + " 'header:<name>=<value>' sends one with every "
                    + "request.");
        }
        return said.toString();
    }

    /**
     * The keys the document asks for that nobody handed over, for report.json. A key no testable
     * operation asks for is left out, and so is one the document declares and asks for nowhere,
     * which the screen still names.
     */
    static List<JsonReport.KeyNotGiven> keysNotGiven(CredentialPlan credentials,
            List<Operation> testable) {
        Set<OperationId> tested = idsOf(testable);
        return credentials.missing().stream()
                .filter(missing -> !missing.askedForNowhere())
                .map(missing -> new JsonReport.KeyNotGiven(missing.scheme(), missing.place(),
                        asking(missing, tested)))
                .filter(key -> key.operations() > 0)
                .toList();
    }

    /** Where the keys that go with at least one testable operation are sent, for report.json. */
    static List<Place> placesOfKeysSent(CredentialPlan credentials, List<Operation> testable) {
        return keysSent(credentials, idsOf(testable)).stream()
                .flatMap(placed -> placed.places().stream()).toList();
    }

    // Words that end a sentence, or nothing when RESTest cannot say how the scheme is handed over.
    private static Optional<String> howToHandOver(String name, SecurityScheme scheme,
            CredentialPlan credentials, long apiKeySchemeCount) {
        return switch (scheme) {
            case SecurityScheme.ApiKey ignored -> credentials.missing().stream()
                    .filter(missing -> missing.scheme().equals(name)).findFirst()
                    .map(missing -> "an API key (" + name + ", in " + missing.place().described()
                            + "): " + howToGive(missing, apiKeySchemeCount) + " gives it");
            case SecurityScheme.Http http -> CredentialPlan.heldAlready(http)
                    .map(option -> isBearer(http)
                            ? "a bearer token (" + name + "): " + option + " gives it"
                            : "a user and password (" + name + ", HTTP " + http.scheme() + "): "
                                    + option + " gives them");
            // A certificate the client presents goes in no header, and RESTest cannot present one.
            case SecurityScheme.Other other when isACertificate(other) -> Optional.of(
                    "a client certificate (" + name + ", " + other.type() + "), which RESTest "
                            + "cannot present");
            case SecurityScheme.Other other -> CredentialPlan.heldAlready(A_BEARER_TOKEN)
                    .map(option -> "a token for " + name + " (" + other.type() + "): " + option
                            + " gives one you already have");
            case SecurityScheme.Unreadable ignored -> Optional.empty();
        };
    }

    private static boolean isBearer(SecurityScheme.Http http) {
        return "bearer".equals(http.scheme());
    }

    private static boolean isACertificate(SecurityScheme.Other other) {
        return "mutualtls".equalsIgnoreCase(other.type());
    }

    private static List<CredentialPlan.Placed> keysSent(CredentialPlan credentials,
            Set<OperationId> tested) {
        return credentials.placed().stream()
                .filter(placed -> placed.operations().stream().anyMatch(tested::contains))
                .toList();
    }

    private static long countApiKeySchemes(ApiModel model) {
        return model.securitySchemes().values().stream()
                .filter(SecurityScheme.ApiKey.class::isInstance).count();
    }

    // A key typed alone goes to the document's only API key; with several, it has to name one.
    private static String howToGive(CredentialPlan.Missing missing, long apiKeySchemeCount) {
        return AuthGiven.OPTION + " "
                + (apiKeySchemeCount == 1 ? "<key>" : asAShellWord(missing.scheme() + "=<key>"));
    }

    private static String capitalised(String text) {
        return text.isEmpty() ? text
                : Character.toUpperCase(text.charAt(0)) + text.substring(1);
    }

    private static long asking(CredentialPlan.Missing missing, Set<OperationId> tested) {
        return missing.operations().stream().filter(tested::contains).count();
    }

    private static Set<OperationId> idsOf(List<Operation> operations) {
        return operations.stream().map(Operation::id).collect(Collectors.toSet());
    }

    private static String ofThem(long some, int all) {
        return some == all && all > 1 ? "every one of them" : some + " of them";
    }

    private static String inWords(List<Place> places) {
        List<String> described = places.stream().map(Place::described).toList();
        if (described.size() <= 1) {
            return String.join("", described);
        }
        return String.join(", ", described.subList(0, described.size() - 1)) + " and "
                + described.get(described.size() - 1);
    }

    private static String asAShellWord(String word) {
        return word.matches("[A-Za-z0-9._=<>-]+") ? word : "'" + word.replace("'", "'\\''") + "'";
    }
}
