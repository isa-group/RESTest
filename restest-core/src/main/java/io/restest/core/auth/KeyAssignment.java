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
import io.restest.core.model.Parameter;
import io.restest.core.model.ParameterLocation;
import io.restest.core.model.SecurityRequirement;
import io.restest.core.model.SecurityScheme;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Works out where each key goes in the requests of each operation, and which keys are missing.
 *
 * <ul>
 *   <li>A key given with its place goes with every operation.
 *   <li>An operation gets the keys of the first way it offers, if any, that names a scheme and only
 *       schemes whose key was given.
 *   <li>A key for a scheme the document never asks for goes with every operation but those said to
 *       ask for nothing.
 *   <li>A key also fills the inputs declared under its name in the same part of the request, and in
 *       a web form when it goes in the query.
 * </ul>
 */
final class KeyAssignment {

    private final List<Key> keys;
    private final ApiModel model;
    private final Map<String, SecurityScheme.ApiKey> keySchemes;
    private final Map<String, Key> keyForScheme;
    private final Set<String> referencedSchemes;
    private final Map<OperationId, List<Credential>> credentialsByOperation = new LinkedHashMap<>();
    private final Map<OperationId, CredentialPlan.Trim> trims = new LinkedHashMap<>();
    private final Map<Key, Set<OperationId>> operationsOf = new LinkedHashMap<>();
    private final Map<Key, Set<Place>> placesOf = new LinkedHashMap<>();
    private final List<String> refusals = new ArrayList<>();

    private KeyAssignment(List<Key> keys, ApiModel model) {
        this.keys = keys;
        this.model = model;
        this.keySchemes = KeyReading.keySchemes(model);
        this.keyForScheme = keyForScheme(keys, keySchemes);
        this.referencedSchemes = referencedSchemes(model);
        keys.forEach(key -> {
            operationsOf.put(key, new LinkedHashSet<>());
            placesOf.put(key, new LinkedHashSet<>());
        });
    }

    /** Assigns the keys, of which no two go in the same place. */
    static KeyAssignment of(List<Key> keys, ApiModel model) {
        KeyAssignment assignment = new KeyAssignment(keys, model);
        model.operations().forEach(assignment::assignTo);
        return assignment;
    }

    private static Map<String, Key> keyForScheme(List<Key> keys,
            Map<String, SecurityScheme.ApiKey> keySchemes) {
        Map<String, Key> keyForScheme = new LinkedHashMap<>();
        keys.forEach(key -> key.scheme().ifPresent(scheme -> keyForScheme.put(scheme, key)));
        // A key given with the place a scheme's key goes is that scheme's key.
        keySchemes.forEach((name, scheme) -> {
            if (!keyForScheme.containsKey(name)) {
                Place place = Place.of(scheme);
                keys.stream().filter(key -> key.scheme().isEmpty() && key.place().sameAs(place))
                        .findFirst().ifPresent(key -> keyForScheme.put(name, key));
            }
        });
        return keyForScheme;
    }

    private static Set<String> referencedSchemes(ApiModel model) {
        Set<String> referenced = new HashSet<>();
        model.security().ifPresent(root -> referenced.addAll(root.schemesNamed()));
        model.operations().forEach(operation -> operation.security()
                .ifPresent(own -> referenced.addAll(own.schemesNamed())));
        return referenced;
    }

    // The order of the steps is the order in which the keys are added to a request.
    private void assignTo(Operation operation) {
        OperationKeys here = new OperationKeys(operation);
        assignKeysWithPlace(here);
        if (!asksForNothing(operation)) {
            assignKeysAskedFor(here);
            assignUnreferencedKeys(here);
        }
        fillMatchingInputs(here);
        credentialsByOperation.put(operation.id(), List.copyOf(here.credentials));
    }

    private void assignKeysWithPlace(OperationKeys here) {
        for (Key key : keys) {
            if (key.scheme().isEmpty()) {
                here.put(key, key.place());
            }
        }
    }

    private void assignKeysAskedFor(OperationKeys here) {
        model.securityFor(here.operation)
                .flatMap(requirement -> requirement.alternatives().stream()
                        .filter(this::isSatisfied)
                        .findFirst())
                .ifPresent(alternative -> alternative.forEach(scheme ->
                        here.put(keyForScheme.get(scheme), Place.of(keySchemes.get(scheme)))));
    }

    private void assignUnreferencedKeys(OperationKeys here) {
        keyForScheme.forEach((scheme, key) -> {
            if (!isReferenced(scheme)) {
                here.put(key, Place.of(keySchemes.get(scheme)));
            }
        });
    }

    private void fillMatchingInputs(OperationKeys here) {
        Operation operation = here.operation;
        Set<String> parametersFilled = new HashSet<>();
        Set<String> fieldsFilled = new HashSet<>();
        for (Key key : keys) {
            for (Parameter parameter : matchingKeyParameters(operation, key.place())) {
                here.put(key, new Place(Place.Where.of(parameter.location()), parameter.name()));
                parametersFilled.add(parameter.location() + " " + parameter.name());
            }
            String name = key.place().name();
            if (key.place().where() == Place.Where.QUERY
                    && ModelToFillIn.formFields(operation, model).contains(name)) {
                here.put(key, new Place(Place.Where.FORM_FIELD, name));
                fieldsFilled.add(name);
            }
        }
        if (!parametersFilled.isEmpty() || !fieldsFilled.isEmpty()) {
            trims.put(operation.id(), new CredentialPlan.Trim(Set.copyOf(parametersFilled),
                    Set.copyOf(fieldsFilled)));
        }
    }

    // Never a part of the path, where no key can be given or declared.
    private static List<Parameter> matchingKeyParameters(Operation operation, Place place) {
        return switch (place.where()) {
            case HEADER -> operation.parameters(ParameterLocation.HEADER).stream()
                    .filter(parameter -> parameter.name().equalsIgnoreCase(place.name()))
                    .toList();
            case QUERY -> operation.parameters(ParameterLocation.QUERY).stream()
                    .filter(parameter -> parameter.name().equals(place.name()))
                    .toList();
            case COOKIE -> operation.parameters(ParameterLocation.COOKIE).stream()
                    .filter(parameter -> parameter.name().equals(place.name()))
                    .toList();
            case FORM_FIELD -> List.of();
        };
    }

    Map<OperationId, List<Credential>> credentialsByOperation() {
        return Map.copyOf(credentialsByOperation);
    }

    /** The inputs a key fills, only for the operations that have one. */
    Map<OperationId, CredentialPlan.Trim> trims() {
        return Map.copyOf(trims);
    }

    /** Where each key goes, in the order of the keys. */
    List<CredentialPlan.Placed> placed() {
        List<CredentialPlan.Placed> placed = new ArrayList<>();
        for (Key key : keys) {
            Set<OperationId> operations = operationsOf.get(key);
            placed.add(new CredentialPlan.Placed(key.given().named(), key.secret().mask(),
                    new ArrayList<>(placesOf.get(key)), operations,
                    operations.isEmpty() ? Optional.of(whyWithNone(key)) : Optional.empty()));
        }
        return placed;
    }

    private String whyWithNone(Key key) {
        if (model.operations().isEmpty()) {
            return "the document describes no operation";
        }
        return key.scheme()
                .map(scheme -> "every operation that asks for " + scheme + " asks for something "
                        + "else with it that is not a key RESTest was given, or says it asks for "
                        + "nothing")
                .orElse("every operation says it asks for nothing");
    }

    /**
     * The keys nobody gave that count as missing, in the order the document declares them: those an
     * operation asks for in a way made of keys alone, unless anybody may call it or the keys given
     * satisfy it; and those the document never asks for, unless one of these was given.
     */
    List<CredentialPlan.Missing> missing() {
        Map<String, Set<OperationId>> asking = new LinkedHashMap<>();
        for (Operation operation : model.operations()) {
            Optional<SecurityRequirement> requirement = model.securityFor(operation);
            // Unlike asksForNothing, this also skips an operation with no requirement: it can miss
            // only a key that the document never asks for, which is added below.
            if (requirement.isEmpty() || requirement.get().asksForNothing()) {
                continue;
            }
            List<Set<String>> alternatives = requirement.get().alternatives();
            // A way that names no scheme lets anybody call, so none of the keys the operation asks
            // for is missing. isSatisfied is false for that way, so it is looked for apart.
            boolean anybody = alternatives.stream().anyMatch(Set::isEmpty);
            boolean satisfied = alternatives.stream().anyMatch(this::isSatisfied);
            if (anybody || satisfied) {
                continue;
            }
            for (Set<String> alternative : alternatives) {
                if (keySchemes.keySet().containsAll(alternative)) {
                    alternative.stream().filter(name -> !hasKeyFor(name))
                            .forEach(name -> asking.computeIfAbsent(name,
                                    ignored -> new LinkedHashSet<>()).add(operation.id()));
                }
            }
        }
        List<String> unreferencedKeySchemes = keySchemes.keySet().stream()
                .filter(name -> !isReferenced(name))
                .toList();
        boolean hasUnreferencedKey = unreferencedKeySchemes.stream()
                .anyMatch(this::hasKeyFor);

        List<CredentialPlan.Missing> missing = new ArrayList<>();
        keySchemes.forEach((name, scheme) -> {
            if (hasKeyFor(name)) {
                return;
            }
            if (asking.containsKey(name)) {
                missing.add(new CredentialPlan.Missing(name, Place.of(scheme), asking.get(name),
                        false));
            } else if (unreferencedKeySchemes.contains(name) && !hasUnreferencedKey) {
                Set<OperationId> everyOperation = new LinkedHashSet<>();
                for (Operation operation : model.operations()) {
                    if (!asksForNothing(operation)) {
                        everyOperation.add(operation.id());
                    }
                }
                missing.add(new CredentialPlan.Missing(name, Place.of(scheme), everyOperation,
                        true));
            }
        });
        return missing;
    }

    /** Why two keys cannot go in the same place of one operation; empty when every key can go. */
    List<String> refusals() {
        return List.copyOf(refusals);
    }

    private boolean hasKeyFor(String scheme) {
        return keyForScheme.containsKey(scheme);
    }

    // False for a way that names no scheme. Were it true, assignKeysAskedFor would take that way,
    // and the keys of a later one would not go.
    private boolean isSatisfied(Set<String> alternative) {
        return !alternative.isEmpty() && alternative.stream().allMatch(this::hasKeyFor);
    }

    private boolean isReferenced(String scheme) {
        return referencedSchemes.contains(scheme);
    }

    // False for an operation with no requirement, its own or the document's.
    private boolean asksForNothing(Operation operation) {
        return model.securityFor(operation).map(SecurityRequirement::asksForNothing).orElse(false);
    }

    // What one operation gets. put also records, in the assignment around it, the operations and
    // the places of each key, and the refusals.
    private final class OperationKeys {

        private final Operation operation;
        private final List<Credential> credentials = new ArrayList<>();
        private final Map<String, Key> keyByPlace = new HashMap<>();

        private OperationKeys(Operation operation) {
            this.operation = operation;
        }

        private void put(Key key, Place place) {
            Key already = keyByPlace.putIfAbsent(place.identity(), key);
            if (already == null) {
                credentials.add(new Credential(place, key.secret()));
                operationsOf.get(key).add(operation.id());
                placesOf.get(key).add(place);
            } else if (!already.secret().equals(key.secret())) {
                // Not reached from gather: oneForEachPlace and checkName leave no two keys that
                // meet in one place.
                String problem = key.given().named() + " and " + already.given().named()
                        + " would both go in " + place.described() + " of " + operation.id().value()
                        + ": one key for each place";
                if (!refusals.contains(problem)) {
                    refusals.add(problem);
                }
            }
        }
    }
}
