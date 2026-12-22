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
package io.restest.gen;

import io.restest.core.model.HttpMethod;
import io.restest.core.model.Operation;
import io.restest.core.model.OperationId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Where the thing each {@code POST} of a run makes lives, and which operations are under it, read
 * from the paths alone. {@link Sequences} decides what to send.
 *
 * <p>The thing's own address is the creation's path with one more parameter, matched by position
 * whatever the names: {@code /owners/{id}/pets/{petId}} for {@code POST /owners/{ownerId}/pets}.
 * It may also live at a path that ends in a parameter named like an identifier, whose kind, read
 * from the fixed part before that parameter or else from its name, is the creation's: so not at
 * {@code /user/repository_invitations/{invitation_id}} for {@code POST /orgs/{org}/invitations}.
 * An operation is under the thing when its path continues past one of those. A {@code POST} whose
 * path ends in a parameter makes nothing. One that adds an existing thing, such as
 * {@code POST .../restrictions/teams}, reads as one that makes it.
 */
final class Creations {

    private static final List<HttpMethod> ON_AN_ADDRESS = List.of(HttpMethod.GET, HttpMethod.HEAD,
            HttpMethod.PUT, HttpMethod.PATCH, HttpMethod.DELETE, HttpMethod.POST);

    private final Map<OperationId, Creation> byCreation;

    private Creations(Map<OperationId, Creation> byCreation) {
        this.byCreation = byCreation;
    }

    /**
     * What every {@code POST} among these operations makes.
     *
     * @param operations the operations a run can attempt, in the order the document declares them
     */
    static Creations among(List<Operation> operations) {
        Objects.requireNonNull(operations, "operations");
        Map<OperationId, Creation> byCreation = new LinkedHashMap<>();
        for (Operation creation : operations) {
            if (creation.method() == HttpMethod.POST) {
                byCreation.put(creation.id(), creationOf(creation, operations));
            }
        }
        return new Creations(Collections.unmodifiableMap(byCreation));
    }

    /** Empty for an operation that is not a {@code POST} among those given. */
    Optional<Creation> of(Operation operation) {
        return Optional.ofNullable(byCreation.get(Objects.requireNonNull(operation, "operation").id()));
    }

    private static Creation creationOf(Operation creation, List<Operation> operations) {
        List<String> theirs = ResourceNames.partsOf(creation.path());
        if (!theirs.isEmpty() && gapNamed(theirs.get(theirs.size() - 1)).isPresent()) {
            return new Creation(creation, List.of(), List.of(), Optional.empty());
        }
        List<Address> own = new ArrayList<>();
        // Its address with one more gap first: that is where the creation says the thing goes,
        // and the gaps before it are the ones the creation itself was sent.
        addressAt(theirs, operations).ifPresent(own::add);
        ResourceNames.kindOfThingAt(creation.path()).ifPresent(kind ->
                own.addAll(addressesOfKind(kind, own, operations)));
        List<Under> under = new ArrayList<>();
        for (Operation operation : operations) {
            if (operation.id().equals(creation.id())) {
                continue;
            }
            for (Address address : own) {
                Optional<Under> found = under(operation, address, theirs);
                if (found.isPresent()) {
                    under.add(found.get());
                    break;
                }
            }
        }
        // The list the thing joins, read at the creation's own address: GET /owners beside
        // POST /owners.
        Optional<Operation> list = operations.stream()
                .filter(operation -> operation.method() == HttpMethod.GET
                        && operation.path().equals(creation.path()))
                .findFirst();
        return new Creation(creation, own, under, list);
    }

    private static Optional<Address> addressAt(List<String> creation, List<Operation> operations) {
        Map<HttpMethod, Operation> at = new EnumMap<>(HttpMethod.class);
        String gap = null;
        String path = null;
        Map<String, String> shared = new LinkedHashMap<>();
        for (Operation operation : operations) {
            List<String> parts = ResourceNames.partsOf(operation.path());
            if (parts.size() != creation.size() + 1 || !sameShape(parts, creation)) {
                continue;
            }
            Optional<String> last = gapNamed(parts.get(parts.size() - 1));
            if (last.isEmpty() || !ON_AN_ADDRESS.contains(operation.method())
                    || at.containsKey(operation.method())) {
                continue;
            }
            if (path == null) {
                path = operation.path();
                gap = last.get();
                shared.putAll(sharedGaps(parts, creation, creation.size()));
            } else if (!ResourceNames.partsOf(path).equals(parts)) {
                // Another spelling of the same address - {id} here, {ownerId} there - is the
                // same place, but its gap names differ; only the first spelling is kept, so that
                // every operation kept here fills the same gap.
                continue;
            }
            at.put(operation.method(), operation);
        }
        return path == null ? Optional.empty()
                : Optional.of(new Address(path, gap, shared, at, true));
    }

    // An address found by kind shares none of the creation's parameters: nothing says they match.
    private static List<Address> addressesOfKind(String kind, List<Address> already,
            List<Operation> operations) {
        Map<String, Map<HttpMethod, Operation>> byPath = new LinkedHashMap<>();
        Map<String, String> gapOf = new LinkedHashMap<>();
        for (Operation operation : operations) {
            if (!ON_AN_ADDRESS.contains(operation.method())
                    || already.stream().anyMatch(own -> own.path().equals(operation.path()))) {
                continue;
            }
            List<String> parts = ResourceNames.partsOf(operation.path());
            if (parts.isEmpty()) {
                continue;
            }
            Optional<String> last = gapNamed(parts.get(parts.size() - 1));
            if (last.isEmpty() || !ResourceNames.looksLikeAnIdentifier(last.get())
                    || !kindOfThingFor(operation.path(), last.get()).filter(kind::equals)
                            .isPresent()) {
                continue;
            }
            byPath.computeIfAbsent(operation.path(), ignored -> new EnumMap<>(HttpMethod.class))
                    .putIfAbsent(operation.method(), operation);
            gapOf.putIfAbsent(operation.path(), last.get());
        }
        List<Address> found = new ArrayList<>();
        byPath.forEach((path, at) -> found.add(new Address(path, gapOf.get(path), Map.of(), at,
                false)));
        return found;
    }

    // The fixed part before the parameter first: it is the path's own word for what it holds.
    private static Optional<String> kindOfThingFor(String path, String gap) {
        return ResourceNames.kindOfThingBefore(path, gap)
                .or(() -> ResourceNames.kindOfThingInTheName(gap));
    }

    private static Optional<Under> under(Operation operation, Address address,
            List<String> creation) {
        List<String> parts = ResourceNames.partsOf(operation.path());
        List<String> own = ResourceNames.partsOf(address.path());
        if (parts.size() <= own.size() || !sameShape(parts, own)) {
            return Optional.empty();
        }
        String gap = gapNamed(parts.get(own.size() - 1)).orElseThrow();
        // Only the gaps before the thing's own are shared with the creation, and only when the
        // address was found by being the creation's with one more gap.
        Map<String, String> shared = address.byPrefix()
                ? sharedGaps(parts, creation, creation.size())
                : Map.of();
        return Optional.of(new Under(operation, gap, shared));
    }

    private static boolean sameShape(List<String> longer, List<String> prefix) {
        if (longer.size() < prefix.size()) {
            return false;
        }
        for (int at = 0; at < prefix.size(); at++) {
            boolean theirsIsAGap = gapNamed(prefix.get(at)).isPresent();
            boolean oursIsAGap = gapNamed(longer.get(at)).isPresent();
            if (theirsIsAGap != oursIsAGap
                    || !theirsIsAGap && !prefix.get(at).equals(longer.get(at))) {
                return false;
            }
        }
        return true;
    }

    private static Map<String, String> sharedGaps(List<String> parts, List<String> creation,
            int howMany) {
        Map<String, String> shared = new LinkedHashMap<>();
        for (int at = 0; at < howMany; at++) {
            Optional<String> ours = gapNamed(parts.get(at));
            Optional<String> theirs = gapNamed(creation.get(at));
            if (ours.isPresent() && theirs.isPresent()) {
                shared.put(ours.get(), theirs.get());
            }
        }
        return Collections.unmodifiableMap(shared);
    }

    /** The name inside a part of an address that is one whole gap, such as {@code petId}. */
    static Optional<String> gapNamed(String part) {
        return part.length() > 2 && part.startsWith("{") && part.endsWith("}")
                && part.indexOf('{', 1) < 0
                ? Optional.of(part.substring(1, part.length() - 1)) : Optional.empty();
    }

    /**
     * One creation and what is about the thing it makes.
     *
     * @param creation the {@code POST}
     * @param own the thing's own addresses, the creation's with one more gap first, then any found
     *     by kind, in the order the document declares them
     * @param under the operations whose addresses carry on past one of those, in document order
     * @param list the read of the list the thing joins, at the creation's own address, when the
     *     document declares one
     */
    record Creation(Operation creation, List<Address> own, List<Under> under,
            Optional<Operation> list) {

        Creation {
            Objects.requireNonNull(creation, "creation");
            Objects.requireNonNull(list, "list");
            own = List.copyOf(own);
            under = List.copyOf(under);
        }

        /**
         * The first of the thing's own addresses where every one of these methods is declared.
         *
         * @param methods what has to be askable there
         * @return the address, or nothing when no single address offers them all
         */
        Optional<Address> addressWith(HttpMethod... methods) {
            return own.stream()
                    .filter(address -> Arrays.stream(methods)
                            .allMatch(method -> address.operations().containsKey(method)))
                    .findFirst();
        }

        /**
         * The first operation with this method at any of the thing's own addresses.
         *
         * @param method the method
         * @return the operation and the address it is at, or nothing when none declares it
         */
        Optional<Placed> first(HttpMethod method) {
            for (Address address : own) {
                Operation operation = address.operations().get(method);
                if (operation != null) {
                    return Optional.of(new Placed(operation, address.gap(), address.shared()));
                }
            }
            return Optional.empty();
        }
    }

    /**
     * One of a thing's own addresses.
     *
     * @param path the address as the document writes it
     * @param gap the gap its identifier goes in, such as {@code ownerId}
     * @param shared the gaps before it that stand where the creation's own address has gaps, by
     *     the name each has here and the name it has in the creation's address; empty for an
     *     address found by kind
     * @param operations the operations declared at it, by method
     * @param byPrefix whether it is the creation's own address with one more gap, rather than one
     *     found by the kind of thing it is about
     */
    record Address(String path, String gap, Map<String, String> shared,
            Map<HttpMethod, Operation> operations, boolean byPrefix) {

        Address {
            Objects.requireNonNull(path, "path");
            Objects.requireNonNull(gap, "gap");
            shared = Collections.unmodifiableMap(new LinkedHashMap<>(shared));
            Map<HttpMethod, Operation> copied = new EnumMap<>(HttpMethod.class);
            copied.putAll(operations);
            operations = Collections.unmodifiableMap(copied);
        }

        /** The operation declared at this address with this method, placed. */
        Optional<Placed> with(HttpMethod method) {
            return Optional.ofNullable(operations.get(method))
                    .map(operation -> new Placed(operation, gap, shared));
        }
    }

    /**
     * An operation that takes the thing's identifier, and where.
     *
     * @param operation the operation
     * @param gap the gap in its address the thing's identifier goes in
     * @param shared the gaps before it that take what the creation was sent, by the name each has
     *     here and the name it has in the creation's address
     */
    record Placed(Operation operation, String gap, Map<String, String> shared) {

        Placed {
            Objects.requireNonNull(operation, "operation");
            Objects.requireNonNull(gap, "gap");
            shared = Collections.unmodifiableMap(new LinkedHashMap<>(shared));
        }
    }

    /**
     * An operation under the thing: its address carries on past one of the thing's own.
     *
     * @param operation the operation
     * @param gap the gap in its address the thing's identifier goes in
     * @param shared the gaps before that one that take what the creation was sent
     */
    record Under(Operation operation, String gap, Map<String, String> shared) {

        Under {
            Objects.requireNonNull(operation, "operation");
            Objects.requireNonNull(gap, "gap");
            shared = Collections.unmodifiableMap(new LinkedHashMap<>(shared));
        }

        /** The same, as an operation that takes the thing's identifier. */
        Placed placed() {
            return new Placed(operation, gap, shared);
        }
    }
}
