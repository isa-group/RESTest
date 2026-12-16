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

import io.restest.core.auth.KeyReading.Key;
import io.restest.core.model.ApiModel;
import io.restest.core.model.Operation;
import io.restest.core.model.OperationId;
import io.restest.core.model.SecurityRequirement;
import io.restest.core.model.SecurityScheme;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Which of the keys given with {@code --auth}, or left in {@code RESTEST_AUTH}, goes with which
 * operation, and where in each request; and the keys the document asks for and nobody gave.
 *
 * <p>No test case holds a key. {@link #modelToFillIn(ApiModel)} leaves out the inputs a key fills,
 * so that no value is invented for them, and {@link CredentialedEngine} adds the keys to each
 * request as it leaves.
 */
public final class CredentialPlan {

    /**
     * What reading the keys against the document gave: the plan, what was refused, and what was
     * left out with a warning.
     *
     * @param plan which key goes where; nothing at all when anything was refused
     * @param refusals why a key typed on the command line cannot be used. Any at all, and the run
     *     does not start, because it would test the API without a key somebody meant it to have
     * @param warnings why a key left in the environment is not used. The run goes on without it: a
     *     variable can outlive the command it was set for, and a key that fits nothing in this
     *     document is no reason not to test the API
     */
    public record Found(CredentialPlan plan, List<String> refusals, List<String> warnings) {

        public Found {
            Objects.requireNonNull(plan, "plan");
            refusals = List.copyOf(refusals);
            warnings = List.copyOf(warnings);
        }
    }

    /**
     * Where one key handed over goes.
     *
     * @param named how a message names the key without repeating it
     * @param mask what everything the run writes shows in the key's place
     * @param places every place in a request it goes, in the order they were found
     * @param operations the operations it goes with
     * @param whyWithNone when it goes with none, why not
     */
    public record Placed(String named, String mask, List<Place> places,
            Set<OperationId> operations, Optional<String> whyWithNone) {

        public Placed {
            Objects.requireNonNull(named, "named");
            Objects.requireNonNull(mask, "mask");
            Objects.requireNonNull(whyWithNone, "whyWithNone");
            places = List.copyOf(places);
            operations = Set.copyOf(operations);
        }
    }

    /**
     * A key the document asks for that nobody handed over.
     *
     * @param scheme the name the document declares it under
     * @param place where it would go
     * @param operations the operations that ask for it and got no other key they would take instead
     * @param askedForNowhere whether the document declares it without asking for it on any operation,
     *     in which case it would go with every operation that does not say it asks for nothing
     */
    public record Missing(String scheme, Place place, Set<OperationId> operations,
            boolean askedForNowhere) {

        public Missing {
            Objects.requireNonNull(scheme, "scheme");
            Objects.requireNonNull(place, "place");
            operations = Set.copyOf(operations);
        }
    }

    /** What the part of the tool that invents values must leave out for one operation. */
    record Trim(Set<String> parameters, Set<String> formFields) {
    }

    private static final CredentialPlan NOTHING = new CredentialPlan(Map.of(), Map.of(), List.of(),
            List.of(), Secrets.none());

    private final Map<OperationId, List<Credential>> credentials;
    private final Map<OperationId, Trim> trims;
    private final List<Placed> placed;
    private final List<Missing> missing;
    private final Secrets secrets;

    private CredentialPlan(Map<OperationId, List<Credential>> credentials,
            Map<OperationId, Trim> trims, List<Placed> placed, List<Missing> missing,
            Secrets secrets) {
        this.credentials = credentials;
        this.trims = trims;
        this.placed = List.copyOf(placed);
        this.missing = List.copyOf(missing);
        this.secrets = secrets;
    }

    /** The plan of a run handed no key, for a document asking for none either. */
    public static CredentialPlan none() {
        return NOTHING;
    }

    /**
     * Reads every key handed over against the document, and works out where each goes.
     *
     * @param given every key handed over, the ones left in the environment first and then the ones
     *     typed, in the order they were typed; one typed for the same place as one left in the
     *     environment wins over it
     * @param model the API as its document describes it
     * @param followRedirects whether requests follow a redirection to wherever it points, which a
     *     key in a header or a cookie would then be carried to
     * @return the plan, what was refused, and what was left out
     */
    public static Found gather(List<AuthGiven> given, ApiModel model, boolean followRedirects) {
        Objects.requireNonNull(given, "given");
        Objects.requireNonNull(model, "model");
        List<String> refusals = new ArrayList<>();
        List<String> warnings = new ArrayList<>();

        List<Key> read = new ArrayList<>();
        for (AuthGiven key : given) {
            Objects.requireNonNull(key, "a key given");
            try {
                read.add(KeyReading.read(key, model));
            } catch (KeyReading.Refused refused) {
                problem(key, refused.getMessage(), refusals, warnings);
            }
        }
        List<Key> keys = KeyReading.withUniqueMasks(oneForEachPlace(read, refusals, warnings));
        List<Key> usable = new ArrayList<>();
        for (Key key : keys) {
            Optional<String> wrong = KeyObjections.against(key, keys, followRedirects);
            if (wrong.isPresent()) {
                problem(key.given(), wrong.get(), refusals, warnings);
            } else {
                usable.add(key);
            }
        }
        if (!refusals.isEmpty()) {
            return new Found(NOTHING, refusals, warnings);
        }
        KeyAssignment assignment = KeyAssignment.of(usable, model);
        if (!assignment.refusals().isEmpty()) {
            return new Found(NOTHING, assignment.refusals(), warnings);
        }
        List<Secret> secrets = usable.stream().map(Key::secret).toList();
        return new Found(new CredentialPlan(assignment.credentials(), assignment.trims(),
                assignment.placed(), missing(model, assignment), new Secrets(secrets)), refusals,
                warnings);
    }

    /** Whether there is no key to send: a run that goes exactly as it would with none of this. */
    public boolean isEmpty() {
        return credentials.values().stream().allMatch(List::isEmpty) && placed.isEmpty();
    }

    /** Where each key handed over goes, in the order they were handed over. */
    public List<Placed> placed() {
        return placed;
    }

    /** The keys the document asks for and nobody handed over, in the order it declares them. */
    public List<Missing> missing() {
        return missing;
    }

    /**
     * The API as the part of the tool that invents values should see it: without the inputs a key
     * fills, so that nothing is invented for them. The very same model when no key fills any input,
     * which is what keeps a run handed no key the run it always was.
     */
    public ApiModel modelToFillIn(ApiModel model) {
        return trims.isEmpty() ? model : ModelToFillIn.without(model, trims);
    }

    /** What goes with a request for this operation. */
    List<Credential> forOperation(OperationId operation) {
        return credentials.getOrDefault(operation, List.of());
    }

    /** The keys, and how each appearance of one is hidden. */
    Secrets secrets() {
        return secrets;
    }

    /** What each operation must have left out, for the model {@link #modelToFillIn} gives. */
    Map<OperationId, Trim> trims() {
        return trims;
    }

    /**
     * How what an HTTP scheme asks for goes anyway, when the person already holds it: in the header
     * it travels in, given with its place, which sends it with every request. Nothing for a scheme
     * whose header has to be worked out afresh for every request, as a digest's is.
     *
     * <p>Said when a key typed alone cannot be placed, and when a run the API refused was handed
     * nothing it could have sent.
     *
     * @param http the scheme the document declares
     * @return the option, written as it would be typed, with a placeholder for the token
     */
    public static Optional<String> heldAlready(SecurityScheme.Http http) {
        String how = AuthGiven.OPTION + " 'header:Authorization=";
        return switch (http.scheme().toLowerCase(Locale.ROOT)) {
            case "bearer" -> Optional.of(how + "Bearer <token>'");
            case "basic" -> Optional.of(how + "Basic <user:password in Base64>'");
            default -> Optional.empty();
        };
    }

    private static void problem(AuthGiven given, String why, List<String> refusals,
            List<String> warnings) {
        if (given.source() == AuthGiven.Source.ENVIRONMENT) {
            warnings.add(why + "; the run goes on without it");
        } else {
            refusals.add(why);
        }
    }

    // A key typed replaces one the environment holds for the same place, and nothing is said of it.
    // Two typed for one place are refused, since nothing says which was meant.
    private static List<Key> oneForEachPlace(List<Key> read, List<String> refusals,
            List<String> warnings) {
        Map<String, Key> byPlace = new LinkedHashMap<>();
        for (Key key : read) {
            String place = key.place().identity();
            Key earlier = byPlace.get(place);
            if (earlier == null) {
                byPlace.put(place, key);
            } else if (earlier.given().source() == AuthGiven.Source.ENVIRONMENT
                    && key.given().source() == AuthGiven.Source.COMMAND_LINE) {
                byPlace.put(place, key);
            } else if (key.given().source() == AuthGiven.Source.COMMAND_LINE) {
                refusals.add(key.given().named() + " goes in " + key.place().described()
                        + ", and so does " + earlier.given().named() + ": one key for each place");
            }
        }
        return new ArrayList<>(byPlace.values());
    }

    // Only the ways made of keys alone count: no key would satisfy the others. A key the document
    // never asks for is missing only when no other such key was given.
    private static List<Missing> missing(ApiModel model, KeyAssignment assignment) {
        Map<String, SecurityScheme.ApiKey> keySchemes = KeyReading.keySchemes(model);
        Map<String, Set<OperationId>> asking = new LinkedHashMap<>();
        for (Operation operation : model.operations()) {
            Optional<SecurityRequirement> requirement = model.securityFor(operation);
            if (requirement.isEmpty() || requirement.get().asksForNothing()) {
                continue;
            }
            List<Set<String>> alternatives = requirement.get().alternatives();
            boolean anybody = alternatives.stream().anyMatch(Set::isEmpty);
            boolean satisfied = alternatives.stream().anyMatch(assignment::isSatisfied);
            if (anybody || satisfied) {
                continue;
            }
            for (Set<String> alternative : alternatives) {
                if (keySchemes.keySet().containsAll(alternative)) {
                    alternative.stream().filter(name -> !assignment.hasKeyFor(name))
                            .forEach(name -> asking.computeIfAbsent(name,
                                    ignored -> new LinkedHashSet<>()).add(operation.id()));
                }
            }
        }
        List<String> unreferencedKeySchemes = keySchemes.keySet().stream()
                .filter(name -> !assignment.isReferenced(name))
                .toList();
        boolean hasUnreferencedKey = unreferencedKeySchemes.stream()
                .anyMatch(assignment::hasKeyFor);

        List<Missing> missing = new ArrayList<>();
        keySchemes.forEach((name, scheme) -> {
            if (assignment.hasKeyFor(name)) {
                return;
            }
            if (asking.containsKey(name)) {
                missing.add(new Missing(name, Place.of(scheme), asking.get(name), false));
            } else if (unreferencedKeySchemes.contains(name) && !hasUnreferencedKey) {
                Set<OperationId> everyOperation = new LinkedHashSet<>();
                for (Operation operation : model.operations()) {
                    if (!assignment.asksForNothing(operation)) {
                        everyOperation.add(operation.id());
                    }
                }
                missing.add(new Missing(name, Place.of(scheme), everyOperation, true));
            }
        });
        return missing;
    }
}
