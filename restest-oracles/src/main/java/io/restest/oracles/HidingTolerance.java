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
 * Decides which objections of the schema checker to a reply body the hiding of a key may have
 * caused, so that the body is judged on the others. A hidden key leaves text starting with
 * {@link Secrets#MARKER} where the key was.
 */
final class HidingTolerance {

    // The objections about a kind of value, a number or a count. Hiding a key changes none of these
    // unless the key holds JSON punctuation such as a quote, and a body with a key hidden inside a
    // number never reaches the checker.
    private static final Set<String> ABOUT_KIND_NUMBER_OR_COUNT = Set.of("type", "minimum",
            "maximum", "exclusiveMinimum", "exclusiveMaximum", "multipleOf", "minItems", "maxItems",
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

    // The words of a shape followed by a name the document chose. dependentSchemas is one too,
    // and DEPENDS_ON_THE_REST, tested first, holds it.
    private static final Set<String> FOLLOWED_BY_A_NAME = Set.of("properties", "patternProperties");

    private final boolean keyWasHidden;

    private HidingTolerance(boolean keyWasHidden) {
        this.keyWasHidden = keyWasHidden;
    }

    static HidingTolerance of(String body) {
        return new HidingTolerance(body.contains(Secrets.MARKER));
    }

    /** Whether the body holds {@link Secrets#MARKER}. */
    boolean keyWasHidden() {
        return keyWasHidden;
    }

    /**
     * Whether the hidden key, rather than the API, may explain an objection; never when no key was
     * hidden. It may when the way to the objection goes through a member of the reply whose name
     * holds the marker, or through a keyword of the shape that depends on the rest of the reply,
     * such as a choice between shapes, or when the checker gave no way. Otherwise it may when the
     * value objected to holds the marker, unless the objection is about a kind of value, a number
     * or a count, or about the names of an object's members none of which holds the marker.
     */
    boolean excuses(Error error) {
        return keyWasHidden && hidingMayExplain(error);
    }

    private static boolean hidingMayExplain(Error error) {
        if (anySegment(error.getInstanceLocation(), segment -> segment.contains(Secrets.MARKER))
                || dependsOnTheRest(error.getEvaluationPath())) {
            return true;
        }
        String keyword = String.valueOf(error.getKeyword());
        if (ABOUT_KIND_NUMBER_OR_COUNT.contains(keyword)) {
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

    // A null path means the checker gave none, so the hiding may explain the objection. A member
    // may be called else or dependencies, so a segment that names a member is told apart from a
    // word of the shape by the word before it.
    private static boolean dependsOnTheRest(NodePath path) {
        if (path == null) {
            return true;
        }
        boolean isName = false;
        for (int segment = 0; segment < path.getNameCount(); segment++) {
            String word = String.valueOf(path.getName(segment));
            if (isName) {
                isName = false;
            } else if (DEPENDS_ON_THE_REST.contains(word)) {
                return true;
            } else {
                isName = FOLLOWED_BY_A_NAME.contains(word);
            }
        }
        return false;
    }

    // A null path means the checker gave none, so the hiding may explain the objection.
    private static boolean anySegment(NodePath path, Predicate<String> test) {
        if (path == null) {
            return true;
        }
        for (int segment = 0; segment < path.getNameCount(); segment++) {
            if (test.test(String.valueOf(path.getName(segment)))) {
                return true;
            }
        }
        return false;
    }
}
