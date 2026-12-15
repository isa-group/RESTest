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
package io.restest.oracles;

import com.networknt.schema.Error;
import com.networknt.schema.path.NodePath;
import io.restest.core.auth.Secrets;
import io.restest.core.json.JsonException;
import io.restest.core.json.JsonText;
import io.restest.core.json.JsonValue;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Decides which of the checker's objections to a reply body the hiding of a key may have caused,
 * so that the body is judged on the rest.
 *
 * <p>A key the API repeated back is hidden before anything sees the reply, so the body holds text
 * that begins with {@link Secrets#MARKER} where the key was. That text can be longer than a length
 * the document allows, or not one of the values it allows, and can make the reply fail the shape
 * it really has so that another shape of a choice objects instead. A key hidden inside a number
 * stops the body being JSON at all.
 */
final class HidingTolerance {

    // Hiding a key never changes the kind of a value or how many members or items there are, and
    // a body with a key hidden inside a number never reaches the checker.
    private static final Set<String> NEVER_THE_HIDING = Set.of("type", "minimum", "maximum",
            "exclusiveMinimum", "exclusiveMaximum", "multipleOf", "minItems", "maxItems",
            "minProperties", "maxProperties", "items", "additionalItems");

    // The objections about the names of an object's members rather than about their values.
    private static final Set<String> ABOUT_NAMES = Set.of("required", "dependentRequired",
            "additionalProperties", "propertyNames");

    // A choice between shapes, a condition, a count of the items that fit, and the members or items
    // no other part accepted: what is objected to through one of these depends on another part of
    // the reply, which may hold the marker when the part objected to holds none.
    private static final Set<String> DEPENDS_ON_THE_REST = Set.of("oneOf", "anyOf", "not", "if",
            "then", "else", "contains", "minContains", "maxContains", "dependentSchemas",
            "dependencies", "unevaluatedProperties", "unevaluatedItems", "discriminator");

    // The words of a shape followed, on the way to an objection, by a name the document chose.
    private static final Set<String> FOLLOWED_BY_A_NAME = Set.of("properties",
            "patternProperties", "dependentSchemas");

    private final boolean hidesAKey;

    private HidingTolerance(boolean hidesAKey) {
        this.hidesAKey = hidesAKey;
    }

    /** The tolerance for one reply body: it hides a key when it holds {@link Secrets#MARKER}. */
    static HidingTolerance of(String body) {
        return new HidingTolerance(body.contains(Secrets.MARKER));
    }

    boolean hidesAKey() {
        return hidesAKey;
    }

    /**
     * Whether an objection may be the doing of the hidden key rather than of the API; never when
     * the body hides no key. It may when the way to it, in the reply or in the shape, goes through
     * a member whose name holds the marker or through a choice between shapes or a condition, or
     * when the checker gave no way. Otherwise it may when the value objected to holds the marker,
     * unless the objection is about a kind of value, a number or a count, or about the names of an
     * object's members none of which holds the marker.
     */
    boolean excuses(Error error) {
        return hidesAKey && mayBeTheHidingsDoing(error);
    }

    private static boolean mayBeTheHidingsDoing(Error error) {
        if (anyStep(error.getInstanceLocation(), step -> step.contains(Secrets.MARKER))
                || throughAChoice(error.getEvaluationPath())) {
            return true;
        }
        String keyword = String.valueOf(error.getKeyword());
        if (NEVER_THE_HIDING.contains(keyword)) {
            return false;
        }
        String instance = String.valueOf(error.getInstanceNode());
        if (!instance.contains(Secrets.MARKER)) {
            return false;
        }
        if (!ABOUT_NAMES.contains(keyword)) {
            return true;
        }
        try {
            return !(JsonText.readFromAnApi(instance) instanceof JsonValue.JsonObject object)
                    || object.members().keySet().stream()
                            .anyMatch(name -> name.contains(Secrets.MARKER));
        } catch (JsonException unreadable) {
            return true;
        }
    }

    // A member of an object may be called else or dependencies, so a step that names a member is
    // told apart from a word of the shape by the word before it.
    private static boolean throughAChoice(NodePath path) {
        if (path == null) {
            return true;
        }
        boolean aName = false;
        for (int step = 0; step < path.getNameCount(); step++) {
            String word = String.valueOf(path.getName(step));
            if (aName) {
                aName = false;
            } else if (DEPENDS_ON_THE_REST.contains(word)) {
                return true;
            } else {
                aName = FOLLOWED_BY_A_NAME.contains(word);
            }
        }
        return false;
    }

    private static boolean anyStep(NodePath path, Predicate<String> test) {
        if (path == null) {
            return true;
        }
        for (int step = 0; step < path.getNameCount(); step++) {
            if (test.test(String.valueOf(path.getName(step)))) {
                return true;
            }
        }
        return false;
    }
}
