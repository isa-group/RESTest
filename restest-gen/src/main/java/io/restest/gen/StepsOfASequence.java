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

import io.restest.core.execution.Intent;
import io.restest.core.model.HttpMethod;
import io.restest.core.model.Operation;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.random.RandomGenerator;

/**
 * The steps of each kind of series after its creation, planned when the series begins.
 *
 * <p>Each kind has a method that returns the steps in order. The creation is step
 * {@link #CREATION} and is not in the list; {@link #step} finds a later step by its number. A step
 * names the steps it follows, and the one it sends again, by number. A method expects a creation
 * its kind can be asked of, judged from the creation's addresses by whatever draws the kind, and
 * throws an unchecked exception for any other.
 */
final class StepsOfASequence {

    static final int CREATION = 1;

    private final Target creation;
    private final List<Planned> steps = new ArrayList<>();

    private StepsOfASequence(Creations.Creation creation) {
        this.creation = new Target(creation.creation(), Optional.empty(), Map.of(), false);
    }

    static List<Planned> readAfterDelete(Creations.Creation creation) {
        Optional<Creations.Address> both = creation.addressWith(HttpMethod.GET, HttpMethod.DELETE);
        Target read = onTheThing(both.flatMap(address -> address.with(HttpMethod.GET))
                .or(() -> creation.first(HttpMethod.GET)).orElseThrow());
        Target delete = onTheThing(both.flatMap(address -> address.with(HttpMethod.DELETE))
                .or(() -> creation.first(HttpMethod.DELETE)).orElseThrow());
        StepsOfASequence plan = new StepsOfASequence(creation);
        int readIt = plan.needed(read, "read what was created: it should be there", CREATION);
        int deleted = plan.needed(delete, "delete it", CREATION);
        plan.again(readIt, Intent.REFUSAL_EXPECTED,
                "read it again: the API said it deleted it, so it should be gone",
                CREATION, deleted);
        for (Creations.Under under : creation.under()) {
            HttpMethod method = under.operation().method();
            if (method == HttpMethod.GET || method == HttpMethod.HEAD) {
                plan.observing(underIt(under), Intent.REFUSAL_EXPECTED, "read "
                        + under.operation().path() + " under what was deleted: it should be gone "
                        + "too", CREATION, deleted);
            }
        }
        return plan.steps();
    }

    static List<Planned> deleteTwice(Creations.Creation creation) {
        Target delete = onTheThing(creation.first(HttpMethod.DELETE).orElseThrow());
        StepsOfASequence plan = new StepsOfASequence(creation);
        int deleted = plan.needed(delete, "delete what was created", CREATION);
        plan.again(deleted, Intent.UNKNOWN, "delete it again: not found and a success are both "
                + "right answers, a server error is not", CREATION, deleted);
        return plan.steps();
    }

    /**
     * The steps of a write under a deleted thing, for a creation with one write under it at least.
     *
     * @param shapes the source the kind of series was drawn from: the write is drawn from it when
     *     the creation has several, and nothing is drawn when it has one
     */
    static List<Planned> writeUnderDeleted(Creations.Creation creation, RandomGenerator shapes) {
        Target delete = onTheThing(creation.first(HttpMethod.DELETE).orElseThrow());
        List<Creations.Under> writes = writesUnder(creation);
        Creations.Under chosen = writes.size() == 1
                ? writes.get(0) : writes.get(shapes.nextInt(writes.size()));
        HttpMethod method = chosen.operation().method();
        StepsOfASequence plan = new StepsOfASequence(creation);
        int deleted = plan.needed(delete, "delete what was created", CREATION);
        plan.observing(underIt(chosen),
                method == HttpMethod.DELETE ? Intent.UNKNOWN : Intent.REFUSAL_EXPECTED,
                method + " " + chosen.operation().path() + " under what was deleted: "
                        + (method == HttpMethod.DELETE
                                ? "not found and a success are both right answers, a server "
                                        + "error is not"
                                : "it should be refused"),
                CREATION, deleted);
        return plan.steps();
    }

    static List<Planned> putTwice(Creations.Creation creation) {
        Optional<Creations.Address> both = creation.addressWith(HttpMethod.PUT, HttpMethod.GET);
        Target put = onTheThing(both.flatMap(address -> address.with(HttpMethod.PUT))
                .or(() -> creation.first(HttpMethod.PUT)).orElseThrow());
        Target read = onTheThing(both.flatMap(address -> address.with(HttpMethod.GET))
                .or(() -> creation.first(HttpMethod.GET)).orElseThrow());
        StepsOfASequence plan = new StepsOfASequence(creation);
        int replaced = plan.needed(put, "replace what was created", CREATION);
        int readIt = plan.observing(read, Intent.UNKNOWN, "read it: it should be what was sent",
                CREATION, replaced);
        int replacedAgain = plan.again(replaced, Intent.UNKNOWN, "the same replacement again",
                CREATION, replaced);
        plan.again(readIt, Intent.UNKNOWN,
                "read it again: it should be as it was after the first replacement",
                CREATION, readIt, replacedAgain);
        return plan.steps();
    }

    static List<Planned> safeGet(Creations.Creation creation) {
        Creations.Address at = creation.own().stream()
                .filter(address -> address.operations().containsKey(HttpMethod.GET))
                .findFirst().orElseThrow();
        Target read = onTheThing(at.with(HttpMethod.GET).orElseThrow());
        StepsOfASequence plan = new StepsOfASequence(creation);
        int readIt = plan.needed(read, "read what was created", CREATION);
        if (read.operation().parameters().stream().anyMatch(declared -> !declared.required())) {
            plan.withSomeOptionalParameters(read, "read it with some of its optional parameters",
                    CREATION);
        }
        at.with(HttpMethod.HEAD).ifPresent(head -> plan.observing(onTheThing(head),
                Intent.UNKNOWN, "ask for its headers only", CREATION));
        creation.list().ifPresent(list -> plan.observing(theListOf(creation, list),
                Intent.UNKNOWN, "read the list it belongs to", CREATION));
        plan.again(readIt, Intent.UNKNOWN,
                "read it once more: reading should have changed nothing", CREATION, readIt);
        return plan.steps();
    }

    static List<Planned> createTwice(Creations.Creation creation) {
        StepsOfASequence plan = new StepsOfASequence(creation);
        plan.again(CREATION, Intent.UNKNOWN, "the same creation again: refused as a duplicate or "
                + "made twice, but not a server error", CREATION);
        return plan.steps();
    }

    /** What may be written under the thing: an addition, a change, or a deletion under it. */
    static List<Creations.Under> writesUnder(Creations.Creation creation) {
        return creation.under().stream()
                .filter(under -> switch (under.operation().method()) {
                    case POST, PUT, PATCH, DELETE -> true;
                    default -> false;
                })
                .toList();
    }

    /** The planned step of this number, which is later than {@link #CREATION}. */
    static Planned step(List<Planned> plan, int number) {
        return plan.get(number - (CREATION + 1));
    }

    /** The number of the last step of a plan: {@link #CREATION} for an empty one. */
    static int lastStep(List<Planned> plan) {
        return plan.size() + CREATION;
    }

    // A step the question needs: the series ends when it is not answered with a success, and
    // nothing is expected of it but that success.
    private int needed(Target target, String description, int... follows) {
        return add(new Planned(target, 0, false, true, earlier(follows), Intent.UNKNOWN,
                description));
    }

    // A step that only adds an observation, left out when it cannot be built.
    private int observing(Target target, Intent intent, String description, int... follows) {
        return add(new Planned(target, 0, false, false, earlier(follows), intent, description));
    }

    // A read that only adds an observation, with some of its optional parameters drawn.
    private int withSomeOptionalParameters(Target target, String description, int... follows) {
        return add(new Planned(target, 0, true, false, earlier(follows), Intent.UNKNOWN,
                description));
    }

    // An earlier step sent again unchanged, to that step's target, left out when that one was
    // never sent.
    private int again(int copyOf, Intent intent, String description, int... follows) {
        requireEarlier(copyOf);
        Target target = copyOf == CREATION ? creation : step(steps, copyOf).target();
        return add(new Planned(target, copyOf, false, false, earlier(follows), intent,
                description));
    }

    private int add(Planned step) {
        steps.add(step);
        return lastStep(steps);
    }

    private List<Integer> earlier(int... numbers) {
        List<Integer> named = new ArrayList<>();
        for (int number : numbers) {
            requireEarlier(number);
            named.add(number);
        }
        return List.copyOf(named);
    }

    private void requireEarlier(int number) {
        if (number < CREATION || number > lastStep(steps)) {
            throw new IllegalArgumentException("step " + (lastStep(steps) + 1)
                    + " can only name an earlier step, not " + number);
        }
    }

    private List<Planned> steps() {
        return List.copyOf(steps);
    }

    private static Target onTheThing(Creations.OperationOnTheThing operationOnTheThing) {
        return new Target(operationOnTheThing.operation(), Optional.of(operationOnTheThing.gap()),
                operationOnTheThing.shared(), true);
    }

    private static Target underIt(Creations.Under under) {
        return new Target(under.operation(), Optional.of(under.gap()), under.shared(), false);
    }

    // The list the thing joins: its gaps are the creation's own, sent what the creation was sent.
    private static Target theListOf(Creations.Creation creation, Operation list) {
        Map<String, String> same = new LinkedHashMap<>();
        for (String part : ResourceNames.partsOf(creation.creation().path())) {
            Creations.gapNamed(part).ifPresent(gap -> same.put(gap, gap));
        }
        return new Target(list, Optional.empty(), same, false);
    }

    /**
     * Where a step goes.
     *
     * @param operation the operation it sends
     * @param gap the gap in its address the thing's identifier goes in; nothing for the list the
     *     thing joins, and for a step that repeats the creation
     * @param shared the gaps that are sent what the creation was sent, by the name each has here
     *     and the name it has in the creation's address
     * @param aboutTheThingItself whether it is at one of the thing's own addresses, rather than
     *     under one, so that a body's {@code id} is the thing's own
     */
    record Target(Operation operation, Optional<String> gap, Map<String, String> shared,
            boolean aboutTheThingItself) {
    }

    /**
     * One step after the creation, decided when the series begins.
     *
     * @param target where it goes
     * @param copyOf the earlier step it sends again unchanged, or zero for one built afresh
     * @param optionalParameters whether its optional parameters are drawn rather than left out
     * @param essential whether the series ends when this step is not answered with a success
     * @param follows the earlier steps it is built on or compared with
     * @param intent what is expected of it
     * @param description what it does, and what it should show
     */
    record Planned(Target target, int copyOf, boolean optionalParameters,
            boolean essential, List<Integer> follows, Intent intent, String description) {
    }
}
