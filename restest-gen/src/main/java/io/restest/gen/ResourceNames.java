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

import io.restest.core.model.Operation;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * The rules that read the kind of thing a name or an address of the document is about:
 * {@code /owners/{ownerId}/pets} is about pets, {@code petId} is written the way a pet's
 * identifier is, and {@code productName} the way a product's name is.
 */
final class ResourceNames {

    /** What a thing known only by a word in a list is taken to call that word. */
    static final String A_THINGS_NAME = "name";

    private static final List<String> PLURALS_ENDING_IN_ES =
            List.of("sses", "xes", "zes", "ches", "shes", "uses");

    // How identifiers are written at the end of a name. A fact about spelling, not a choice.
    private static final List<String> IDENTIFIER_ENDINGS =
            List.of("Id", "ID", "_id", "-id", "_ID", "-ID");

    // A fact about spelling too. The ones that begin with _ or - come first, so that what is left
    // of pet_IDS is pet rather than pet_.
    private static final List<String> PLURAL_IDENTIFIER_ENDINGS =
            List.of("_ids", "-ids", "_IDs", "_IDS", "-IDs", "-IDS", "Ids", "IDs", "IDS");

    // A fact about spelling, not a choice. A lower-case "name" run into the word before it is left
    // out, because it is part of that word more often than not; _ and - come first, as above.
    private static final List<String> NAME_ENDINGS =
            List.of("_name", "-name", "_NAME", "-NAME", "Name", "NAME");

    private ResourceNames() {
    }

    /**
     * The kind of thing an address is about: the last fixed part of it, once the gaps at its end
     * are left off. {@code /owners/{ownerId}/pets/{petId}} and {@code /pets} are both about pets.
     */
    static Optional<String> kindOfThingAt(String path) {
        List<String> parts = partsOf(path);
        for (int at = parts.size() - 1; at >= 0; at--) {
            if (!isAGap(parts.get(at))) {
                return kindOfThingNamed(parts.get(at));
            }
        }
        return Optional.empty();
    }

    /**
     * The fixed part of an address just before a gap, as the document writes it: {@code pettypes}
     * before {@code {petTypeId}} in {@code /pettypes/{petTypeId}}. Nothing when the gap is not in
     * the address, comes first or follows another gap.
     */
    static Optional<String> fixedPartBefore(String path, String gap) {
        List<String> parts = partsOf(path);
        int at = parts.indexOf(Operation.placeOf(gap));
        return at > 0 && !isAGap(parts.get(at - 1)) ? Optional.of(parts.get(at - 1))
                : Optional.empty();
    }

    /**
     * The kind of thing whose identifier goes in a gap of an address: what the fixed part just
     * before the gap names. {@code {petTypeId}} in {@code /pettypes/{petTypeId}} is a pet type's.
     */
    static Optional<String> kindOfThingBefore(String path, String gap) {
        return fixedPartBefore(path, gap).flatMap(ResourceNames::kindOfThingNamed);
    }

    /**
     * A name with the ending identifiers are written with taken off: {@code pet} out of
     * {@code petId}, {@code hospital} out of {@code hospital_id}. Nothing for a name that does not
     * end that way, or that is nothing but the ending.
     */
    static Optional<String> nameWithoutTheIdentifierEnding(String name) {
        return withoutTheEnding(name, IDENTIFIER_ENDINGS);
    }

    /**
     * The kind of thing a gap's own name says it is the identifier of: {@code petId} is a pet's.
     * Nothing for a name that does not end in one of the ways identifiers are written.
     */
    static Optional<String> kindOfThingInTheName(String gap) {
        return nameWithoutTheIdentifierEnding(gap).flatMap(ResourceNames::kindOfThingNamed);
    }

    /**
     * One spelling for a kind of thing, whichever way it was written: capitals ignored, anything
     * but letters and digits left out, and plural and singular brought to the same word -
     * {@code pet-types}, {@code PetTypes} and {@code pettype} are all one kind, and so are
     * {@code movies} and {@code movie}, {@code boxes} and {@code box}, {@code statuses} and
     * {@code status}. Nothing for a word with no letter or digit.
     *
     * <p>The word it comes to need not be an English word - {@code movies} becomes {@code movy} -
     * since it is only compared with another word that went through the same rules. A word in
     * another language may keep its plural, as {@code hospitais} does.
     */
    static Optional<String> kindOfThingNamed(String written) {
        StringBuilder kept = new StringBuilder();
        written.toLowerCase(Locale.ROOT).codePoints()
                .filter(Character::isLetterOrDigit)
                .forEach(kept::appendCodePoint);
        String word = singular(kept.toString());
        return word.isEmpty() ? Optional.empty() : Optional.of(word);
    }

    // Both sides of any comparison go through this, so what matters is that movies and movie
    // agree, not what either becomes.
    private static String singular(String word) {
        if (word.length() > 3 && word.endsWith("ies")) {
            return word.substring(0, word.length() - 3) + "y";
        }
        for (String ending : PLURALS_ENDING_IN_ES) {
            if (word.length() > ending.length() && word.endsWith(ending)) {
                return word.substring(0, word.length() - 2);
            }
        }
        String without = word;
        if (word.length() > 1 && word.endsWith("s") && !word.endsWith("ss")
                && !word.endsWith("us") && !word.endsWith("is")) {
            without = word.substring(0, word.length() - 1);
        }
        if (without.length() > 2 && without.endsWith("ie")) {
            return without.substring(0, without.length() - 2) + "y";
        }
        return without;
    }

    /**
     * Whether a name is written the way identifiers are: {@code id} or {@code _id} in any
     * capitals, or something followed by {@code Id}, {@code ID}, {@code _id}, {@code -id},
     * {@code _ID} or {@code -ID}.
     */
    static boolean looksLikeAnIdentifier(String name) {
        return isABareIdentifier(name) || nameWithoutTheIdentifierEnding(name).isPresent();
    }

    /**
     * Whether a property is named the way the identifier of this kind of thing is: {@code id} or
     * {@code _id}, or the kind followed by id - {@code petId}, {@code pet_id} or {@code petID} for
     * a pet.
     */
    static boolean isTheIdentifierOf(String property, String kind) {
        return isABareIdentifier(property)
                || kindOfThingInTheName(property).filter(kind::equals).isPresent();
    }

    static boolean isABareIdentifier(String name) {
        return name.equalsIgnoreCase("id") || name.equalsIgnoreCase("_id");
    }

    /**
     * Whether a name is written the way several identifiers are: {@code ids} or {@code _ids} in
     * any capitals, or something followed by {@code Ids}, {@code IDs}, {@code IDS}, {@code _ids},
     * {@code -ids}, {@code _IDs}, {@code _IDS}, {@code -IDs} or {@code -IDS}.
     *
     * <p>Never asked of what a reply carries: whether an object there has an identifier decides
     * if it is a thing or a wrapper around things, and a pet with a list of its owners'
     * identifiers is still a pet.
     */
    static boolean looksLikeSeveralIdentifiers(String name) {
        return name.equalsIgnoreCase("ids") || name.equalsIgnoreCase("_ids")
                || nameWithoutThePluralIdentifierEnding(name).isPresent();
    }

    /**
     * A name with the ending several identifiers are written with taken off: {@code pet} out of
     * {@code petIds}. Nothing for a name that does not end that way, or that is nothing but the
     * ending.
     */
    static Optional<String> nameWithoutThePluralIdentifierEnding(String name) {
        return withoutTheEnding(name, PLURAL_IDENTIFIER_ENDINGS);
    }

    /**
     * Whether a name is written the way a thing's name is: ending in {@code Name}, {@code _name},
     * {@code -name}, {@code NAME}, {@code _NAME} or {@code -NAME}, with something before it -
     * {@code productName}, {@code topic_name}. Not {@code username} or {@code filename} in lower
     * case, where "name" is part of one word, nor {@code name} on its own, which names no kind of
     * thing.
     */
    static boolean looksLikeAName(String name) {
        return nameWithoutTheNameEnding(name).isPresent();
    }

    /**
     * The kind of thing a gap's name says it is the name of: {@code productName} is a product's,
     * {@code secret_name} a secret's. Nothing for a name that does not end the way names are
     * written.
     */
    static Optional<String> kindOfThingWhoseNameThisIs(String gap) {
        return nameWithoutTheNameEnding(gap).flatMap(ResourceNames::kindOfThingNamed);
    }

    /**
     * A name with the ending a thing's name is written with taken off: {@code product} out of
     * {@code productName}, {@code topic} out of {@code topic_name}.
     */
    static Optional<String> nameWithoutTheNameEnding(String name) {
        return withoutTheEnding(name, NAME_ENDINGS);
    }

    /**
     * Whether a property is named the way the name of this kind of thing is: {@code name}, in any
     * capitals, or the kind followed by name - {@code productName} or {@code product_name} for a
     * product.
     */
    static boolean isTheNameOf(String property, String kind) {
        return property.equalsIgnoreCase(A_THINGS_NAME)
                || kindOfThingWhoseNameThisIs(property).filter(kind::equals).isPresent();
    }

    /** The parts of an address between its slashes, with no empty part. */
    static List<String> partsOf(String path) {
        return Arrays.stream(path.split("/")).filter(part -> !part.isEmpty()).toList();
    }

    private static Optional<String> withoutTheEnding(String name, List<String> endings) {
        for (String ending : endings) {
            if (name.endsWith(ending) && name.length() > ending.length()) {
                return Optional.of(name.substring(0, name.length() - ending.length()));
            }
        }
        return Optional.empty();
    }

    private static boolean isAGap(String part) {
        return part.contains("{");
    }
}
