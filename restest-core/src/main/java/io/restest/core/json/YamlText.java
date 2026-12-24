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
package io.restest.core.json;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;
import org.yaml.snakeyaml.DumperOptions;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.AbstractConstruct;
import org.yaml.snakeyaml.constructor.SafeConstructor;
import org.yaml.snakeyaml.error.YAMLException;
import org.yaml.snakeyaml.nodes.Node;
import org.yaml.snakeyaml.nodes.ScalarNode;
import org.yaml.snakeyaml.nodes.Tag;
import org.yaml.snakeyaml.representer.Representer;
import org.yaml.snakeyaml.resolver.Resolver;

/**
 * Reads the YAML of a file written for RESTest, such as a dictionary, a plan or a file of settings,
 * into a {@link JsonValue}. A file may also be written in JSON, which SnakeYAML reads but for a few
 * cases, such as the escape {@code \/} of a slash and a member whose name, with its quotation marks
 * and any space before its colon, passes 1,024 characters.
 */
public final class YamlText {

    /**
     * The most code points a file may have, the default limit of SnakeYAML, checked first so that
     * the refusal is in the words of RESTest.
     */
    static final int MOST_CHARACTERS = 3 * 1024 * 1024;

    /** How deep one list or map may be inside another: the default limit of SnakeYAML. */
    static final int DEEPEST = 50;

    private YamlText() {
    }

    /**
     * The value the text holds, an empty text being null. A key written twice is refused, where
     * SnakeYAML by default keeps the second, and so is a list or a map that holds itself, and any
     * value but the six kinds JSON has, such as a date or a Java object named by a tag. SnakeYAML
     * builds a key as it builds a value; the key is then turned into text by
     * {@link String#valueOf(Object)}, whatever its kind: {@code 1} and {@code "1"} are one key, the
     * second kept, and {@code 1e1} is {@code 1E+1}.
     *
     * @throws JsonException if the text cannot be read so, with a message that begins with
     *     {@code describedAs}
     */
    public static JsonValue read(String text, String describedAs) {
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(describedAs, "describedAs");
        long characters = text.codePointCount(0, text.length());
        if (characters > MOST_CHARACTERS) {
            throw new JsonException(describedAs + " is " + characters + " characters long, and "
                    + "at most " + MOST_CHARACTERS + " are read");
        }
        LoaderOptions options = new LoaderOptions();
        options.setAllowDuplicateKeys(false);
        options.setCodePointLimit(MOST_CHARACTERS);
        options.setNestingDepthLimit(DEEPEST);
        try {
            DumperOptions writing = new DumperOptions();
            return asValue(new Yaml(new AsWritten(options, describedAs), new Representer(writing),
                    writing, options, new OnlyWhatJsonHas()).load(text), describedAs,
                    Collections.newSetFromMap(new IdentityHashMap<>()));
        } catch (YAMLException notYaml) {
            throw new JsonException(describedAs + " could not be read: " + notYaml.getMessage());
        }
    }

    // Reads an unquoted word as JSON would: only true, false, null and numbers as JSON writes them
    // are not text. The defaults of SnakeYAML would read NO as false, 0x1F as 31 and ~ as null.
    private static final class OnlyWhatJsonHas extends Resolver {

        @Override
        protected void addImplicitResolvers() {
            addImplicitResolver(Tag.BOOL, Pattern.compile("^(?:true|false)$"), "tf");
            addImplicitResolver(Tag.NULL, Pattern.compile("^(?:null)$"), "n");
            // Under no first character: SnakeYAML looks up an empty scalar under the NUL character,
            // where nothing is registered, and tries this list last for every scalar. Only the
            // empty text matches.
            addImplicitResolver(Tag.NULL, Pattern.compile("^$"), null);
            addImplicitResolver(Tag.INT, Pattern.compile("^-?(?:0|[1-9][0-9]*)$"), "-0123456789");
            addImplicitResolver(Tag.FLOAT,
                    Pattern.compile("^-?(?:0|[1-9][0-9]*)(?:\\.[0-9]+)?(?:[eE][-+]?[0-9]+)?$"),
                    "-0123456789");
        }
    }

    // A number with a fraction or an exponent becomes a BigDecimal, not the double SnakeYAML makes,
    // which can round it; a whole number is exact either way.
    private static final class AsWritten extends SafeConstructor {

        AsWritten(LoaderOptions options, String describedAs) {
            super(options);
            yamlConstructors.put(Tag.FLOAT, new AbstractConstruct() {
                @Override
                public Object construct(Node node) {
                    String written = ((ScalarNode) node).getValue();
                    try {
                        return new BigDecimal(written);
                    } catch (NumberFormatException notANumber) {
                        // Reached by a word tagged as a float that is no decimal number, such as
                        // !!float .inf, and by a number whose exponent BigDecimal cannot hold, such
                        // as 1e99999999999 or 1.5e-2147483647.
                        throw new JsonException(describedAs + " holds '" + written
                                + "' where a number belongs, and that is not a number a request "
                                + "could carry");
                    }
                }
            });
        }
    }

    // Each list and map on the way down is remembered until the way back up: an alias can put one
    // inside itself, such as &a [*a], which SnakeYAML builds as it is.
    private static JsonValue asValue(Object read, String describedAs, Set<Object> onTheWayDown) {
        return switch (read) {
            case null -> JsonValue.NULL;
            case Boolean yesOrNo -> JsonValue.of(yesOrNo);
            case Integer whole -> JsonValue.of(whole.longValue());
            case Long whole -> JsonValue.of(whole);
            case BigInteger whole -> JsonValue.of(new BigDecimal(whole));
            case BigDecimal exact -> JsonValue.of(exact);
            case String text -> JsonValue.of(text);
            case List<?> list -> {
                enter(list, describedAs, onTheWayDown);
                List<JsonValue> elements = new ArrayList<>();
                list.forEach(element -> elements.add(asValue(element, describedAs, onTheWayDown)));
                onTheWayDown.remove(list);
                yield JsonValue.array(elements);
            }
            case Map<?, ?> map -> {
                enter(map, describedAs, onTheWayDown);
                Map<String, JsonValue> members = new LinkedHashMap<>();
                map.forEach((key, held) ->
                        members.put(String.valueOf(key), asValue(held, describedAs, onTheWayDown)));
                onTheWayDown.remove(map);
                yield JsonValue.object(members);
            }
            // Only through a tag, such as !!timestamp, !!set or !!binary: no unquoted word reads as
            // a kind JSON does not have.
            default -> throw new JsonException(describedAs + " holds a "
                    + read.getClass().getSimpleName() + ", which is not something that can be sent");
        };
    }

    private static void enter(Object container, String describedAs, Set<Object> onTheWayDown) {
        if (!onTheWayDown.add(container)) {
            throw new JsonException(describedAs + " holds a list or a map that contains itself, "
                    + "through an alias to something it is inside of, which is not something that "
                    + "can be sent");
        }
    }

    /** The value as an object, or a {@link JsonException} saying that {@code what} is not one. */
    public static JsonValue.JsonObject asObject(JsonValue value, String what, String describedAs) {
        if (value instanceof JsonValue.JsonObject object) {
            return object;
        }
        throw new JsonException(describedAs + ": " + what + " is not an object");
    }

    /** The value as a list, or a {@link JsonException} saying that {@code what} is not one. */
    public static List<JsonValue> asList(JsonValue value, String what, String describedAs) {
        if (value instanceof JsonValue.JsonArray array) {
            return array.elements();
        }
        throw new JsonException(describedAs + ": " + what + " is not a list");
    }

    /** The value as text, or a {@link JsonException} saying that {@code what} is not text. */
    public static String asText(JsonValue value, String what, String describedAs) {
        if (value instanceof JsonValue.JsonString string) {
            return string.value();
        }
        throw new JsonException(describedAs + ": " + what + " is not text");
    }

    /**
     * The value as a whole number within a long, or a {@link JsonException}: 1.9 and 1e30 are
     * refused, not rounded.
     */
    public static long asWholeNumber(JsonValue value, String what, String describedAs) {
        if (value instanceof JsonValue.JsonNumber number) {
            try {
                return number.value().longValueExact();
            } catch (ArithmeticException notWhole) {
                throw new JsonException(describedAs + ": " + what + " is " + number.value()
                        + ", and a whole number belongs there");
            }
        }
        throw new JsonException(describedAs + ": " + what + " is not a number");
    }
}
