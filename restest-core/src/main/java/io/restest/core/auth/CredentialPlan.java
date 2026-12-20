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
import io.restest.core.model.OperationId;
import io.restest.core.model.SecurityScheme;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Where the keys of a run go, those given with {@code --auth} or left in {@code RESTEST_AUTH}, and
 * which keys the document declares that nobody handed over.
 *
 * <p>{@link #gather} reads the keys, keeps one for each place and checks that each can be sent; if
 * none is refused, it assigns them to operations. {@link CredentialedEngine} adds them to each
 * request as it leaves, never to a test case. {@link #modelToFillIn} leaves out the inputs a key
 * fills, but for a form behind a choice that leads back to itself or behind more than 32 references
 * and choices, where the key replaces the field as the request leaves.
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
     * @param mask what everything the run writes shows in place of the key
     * @param places every place in a request it goes, in the order they were found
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
     * An API key the document declares that nobody handed over.
     *
     * @param scheme the name the document declares it under
     * @param place where it would go
     * @param operations the operations that ask for it in a way made of API keys alone, where no
     *     way they offer is open to anybody or met by the keys given; when it is asked for nowhere,
     *     every operation that does not say it asks for nothing
     * @param askedForNowhere whether neither the document as a whole nor any operation RESTest
     *     could read asks for it
     */
    public record Missing(String scheme, Place place, Set<OperationId> operations,
            boolean askedForNowhere) {

        public Missing {
            Objects.requireNonNull(scheme, "scheme");
            Objects.requireNonNull(place, "place");
            operations = Set.copyOf(operations);
        }
    }

    /**
     * What the generator must leave out for one operation: parameters as their location and name,
     * and fields of a form.
     */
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

    /** The plan of no key, with none missing. */
    public static CredentialPlan none() {
        return NOTHING;
    }

    /**
     * Reads every key handed over against the document, and works out where each goes.
     *
     * @param given every key handed over, those left in the environment first, then those typed in
     *     their order; one typed for the place of one left in the environment replaces it
     * @param followRedirects whether requests follow a redirection, which would carry a key in a
     *     header or a cookie wherever it points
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
        // After oneForEachPlace and withUniqueMasks: a replaced key is never objected to, and the
        // masks are compared as they will be written.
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
        CredentialPlan plan = new CredentialPlan(assignment.credentialsByOperation(),
                assignment.trims(), assignment.placed(), assignment.missing(),
                new Secrets(secrets));
        return new Found(plan, refusals, warnings);
    }

    /** Whether no key handed over is usable, so that a run goes as it would with none. */
    public boolean isEmpty() {
        return credentials.values().stream().allMatch(List::isEmpty) && placed.isEmpty();
    }

    /** Where each usable key goes, in the order they were handed over. */
    public List<Placed> placed() {
        return placed;
    }

    /**
     * The API keys the document declares that nobody handed over, in the order it declares them.
     */
    public List<Missing> missing() {
        return missing;
    }

    /**
     * The model without the inputs a key fills, so that the generator invents nothing for them; the
     * same model when no key fills any.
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
     * The option that sends a token the person already holds for an HTTP scheme, in the header it
     * travels in, with a placeholder for the token: for {@code bearer} and {@code basic} alone,
     * since a scheme such as {@code digest} is worked out afresh for each request.
     * {@link KeyReading} gives it when it refuses a key for such a scheme, or a key alone where the
     * document declares no API key; {@code KeyUsage}, in {@code restest-cli}, after the API refused
     * the opening lap.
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
}
