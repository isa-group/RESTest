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

import io.restest.core.execution.BodyValue;
import io.restest.core.execution.Header;
import io.restest.core.execution.HttpRequestRecord;
import io.restest.core.execution.ParameterValue;
import io.restest.core.execution.Payload;
import io.restest.core.execution.TestCase;
import io.restest.core.json.JsonText;
import io.restest.core.json.JsonValue;
import io.restest.core.model.HttpMethod;
import io.restest.core.model.Operation;
import io.restest.core.model.Parameter;
import io.restest.core.model.ParameterLocation;
import io.restest.core.model.ParameterStyle;
import io.restest.core.model.RequestBodyModel;
import io.restest.core.model.ResponseModel;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.StringJoiner;

/**
 * Builds the request that sends a test case to an operation: the URL with its path filled in and
 * its query string, the headers, the cookies and the body.
 *
 * <p>Parameters are written in the styles simple and form, the defaults of OpenAPI, and
 * {@link #whatCannotBeAssembled} names an operation that asks for another; a list in a cookie is
 * one value joined by commas, exploded or not. A list in the query is {@code tags=a&tags=b} when
 * exploded and {@code tags=a%2Cb} when not. The names and values a test case puts in the URL, and
 * cookie values, are percent-encoded but for the unreserved characters of RFC 3986.
 *
 * <p>A body is written as JSON or as the fields of a web form, unless it holds the text it is sent
 * as. Unless the test case holds a header of that name, the request carries {@code Accept}, and
 * {@code Content-Type} with a body.
 */
public final class RequestBuilder {

    private static final String FORM = "application/x-www-form-urlencoded";

    private RequestBuilder() {
    }

    /**
     * The request that sends these values to this operation.
     *
     * @param baseUrl where the API is, such as {@code https://example.com/api/v3}, with no query or
     *     fragment
     * @throws IllegalArgumentException if a path parameter has no value or an empty one, the base
     *     URL is blank or carries a query or a fragment, the value of a header other than
     *     {@code Cookie} holds a character the HTTP client refuses, or a body sent as a web form is
     *     not an object
     */
    public static HttpRequestRecord build(Operation operation, TestCase testCase, String baseUrl) {
        Objects.requireNonNull(operation, "operation");
        Objects.requireNonNull(testCase, "testCase");
        Objects.requireNonNull(baseUrl, "baseUrl");

        String path = fillIn(operation, testCase);
        String query = queryString(operation, testCase);
        String url = base(baseUrl) + path + (query.isEmpty() ? "" : "?" + query);
        Optional<Payload> body = testCase.body().map(RequestBuilder::written);
        return new HttpRequestRecord(operation.method(), url,
                headers(operation, testCase, body), body);
    }

    /**
     * What stops any request for this operation from being assembled, read from the document alone.
     *
     * @return empty when nothing stops it; otherwise the reason, as a sentence for a report: a
     *     parameter written as content of a media type or in a style other than simple and form, or
     *     a body the operation requires on a {@code GET} or a {@code HEAD}, which the HTTP client
     *     refuses. A body it only accepts does not count.
     */
    public static Optional<String> whatCannotBeAssembled(Operation operation) {
        Objects.requireNonNull(operation, "operation");
        for (Parameter parameter : operation.parameters()) {
            if (parameter.isContentSerialised()) {
                return Optional.of("the parameter '" + parameter.name() + "' is written as "
                        + parameter.mediaType().orElseThrow() + " inside the request, which is not "
                        + "assembled yet");
            }
            if (!isUnderstood(parameter.style())) {
                return Optional.of("the parameter '" + parameter.name() + "' is written in the '"
                        + parameter.style().written() + "' style, which is not assembled yet");
            }
        }
        // After the parameters, so that an operation one of them already stops is told about that
        // parameter, whatever its body.
        if (operation.requiresBody() && cannotBeSentWithABody(operation.method())) {
            return Optional.of("it requires a request body, and RESTest cannot send one with a "
                    + operation.method() + " request");
        }
        return Optional.empty();
    }

    private static boolean isUnderstood(ParameterStyle style) {
        return style == ParameterStyle.SIMPLE || style == ParameterStyle.FORM;
    }

    /**
     * Whether the HTTP client refuses a request with this method and a body: for {@code GET} and
     * {@code HEAD}. It sends one with any other method, {@code DELETE} and {@code TRACE} among
     * them; RFC 9110 gives a body on {@code GET}, {@code HEAD} or {@code DELETE} no defined
     * meaning, and forbids one on {@code TRACE}.
     */
    static boolean cannotBeSentWithABody(HttpMethod method) {
        return method == HttpMethod.GET || method == HttpMethod.HEAD;
    }

    private static String fillIn(Operation operation, TestCase testCase) {
        String path = operation.path();
        for (Parameter parameter : operation.parameters(ParameterLocation.PATH)) {
            ParameterValue value = testCase.parameterValue(parameter.name(), ParameterLocation.PATH)
                    .orElseThrow(() -> new IllegalArgumentException("the path of " + operation.id()
                            + " needs '" + parameter.name() + "' and the test case has no value "
                            + "for it, so no request could be assembled"));
            String written = joined(value.value(), parameter, ",");
            if (written.isEmpty()) {
                // An empty value would turn /pets/{petId} into /pets/, which names another
                // resource.
                throw new IllegalArgumentException("the value chosen for '" + parameter.name()
                        + "' in the path of " + operation.id() + " is empty, which would address a "
                        + "different resource instead of filling the gap");
            }
            path = path.replace(Operation.placeOf(parameter.name()), encode(written));
        }
        return path;
    }

    private static String queryString(Operation operation, TestCase testCase) {
        StringJoiner query = new StringJoiner("&");
        for (Parameter parameter : operation.parameters(ParameterLocation.QUERY)) {
            testCase.parameterValue(parameter.name(), ParameterLocation.QUERY).ifPresent(value ->
                    asQuery(parameter, value.value()).forEach(query::add));
        }
        // A query parameter the operation does not declare is written in the default of OpenAPI:
        // style form, with explode, one pair per element.
        undeclared(operation, testCase, ParameterLocation.QUERY).forEach(value ->
                pairs(value.name(), value.value(), true).forEach(query::add));
        return query.toString();
    }

    private static List<ParameterValue> undeclared(Operation operation, TestCase testCase,
            ParameterLocation location) {
        return testCase.parameterValues().stream()
                .filter(value -> value.location() == location
                        && operation.parameter(value.name(), location).isEmpty())
                .toList();
    }

    private static List<String> asQuery(Parameter parameter, JsonValue value) {
        return pairs(parameter.name(), value, parameter.explode());
    }

    // name=value pairs for a query string or the fields of a form, which follow the same rules.
    private static List<String> pairs(String name, JsonValue value, boolean explode) {
        List<String> pieces = new ArrayList<>();
        String encodedName = encode(name);
        switch (value) {
            case JsonValue.JsonArray array when explode ->
                    array.elements().forEach(element ->
                            pieces.add(encodedName + "=" + encode(scalar(element))));
            case JsonValue.JsonObject object when explode ->
                    object.members().forEach((member, held) ->
                            pieces.add(encode(member) + "=" + encode(scalar(held))));
            default -> pieces.add(encodedName + "=" + encode(joined(value, explode, ",")));
        }
        return pieces;
    }

    private static List<Header> headers(Operation operation, TestCase testCase,
            Optional<Payload> body) {
        List<Header> headers = new ArrayList<>();
        for (Parameter parameter : operation.parameters(ParameterLocation.HEADER)) {
            testCase.parameterValue(parameter.name(), ParameterLocation.HEADER).ifPresent(value ->
                    headers.add(Header.of(parameter.name(), checkedHeaderValue(parameter.name(),
                            joined(value.value(), parameter, ",")))));
        }
        // A header the operation does not declare: style simple, without explode, the default of
        // OpenAPI.
        undeclared(operation, testCase, ParameterLocation.HEADER).forEach(value ->
                headers.add(Header.of(value.name(), checkedHeaderValue(value.name(),
                        joined(value.value(), false, ",")))));
        // Written here, not left to the HTTP client: the client adds it on the wire only, and the
        // request recorded and reported would lack it.
        body.ifPresent(payload -> addUnlessPresent(headers, "Content-Type", payload.mediaType()));
        // A value for Accept that the test case holds, declared or not, is kept.
        addUnlessPresent(headers, "Accept", willAccept(operation));

        Map<String, String> cookies = new LinkedHashMap<>();
        for (Parameter parameter : operation.parameters(ParameterLocation.COOKIE)) {
            testCase.parameterValue(parameter.name(), ParameterLocation.COOKIE).ifPresent(value ->
                    // Encoded: RFC 6265 allows no semicolon, comma or space in a cookie value.
                    cookies.put(parameter.name(), encode(joined(value.value(), parameter, ","))));
        }
        // A cookie the operation does not declare: explode, the default of OpenAPI for style form.
        // Only an object shows it, as name=value pairs; a list is one value joined by commas.
        undeclared(operation, testCase, ParameterLocation.COOKIE).forEach(value ->
                cookies.put(value.name(), encode(joined(value.value(), true, ","))));
        if (!cookies.isEmpty()) {
            StringJoiner jar = new StringJoiner("; ");
            cookies.forEach((name, value) -> jar.add(name + "=" + value));
            headers.add(Header.of("Cookie", jar.toString()));
        }
        return headers;
    }

    // The value is checked as any header is: it is built from media types the document wrote.
    private static void addUnlessPresent(List<Header> headers, String name, String value) {
        if (headers.stream().noneMatch(header -> header.name().equalsIgnoreCase(name))) {
            headers.add(Header.of(name, checkedHeaderValue(name, value)));
        }
    }

    // The media types of the 2xx replies. When some are JSON, they come first and the others get
    // q=0.5 (RFC 9110, section 12.5.1), so that a server that weighs them answers JSON; */* when
    // there are none.
    private static String willAccept(Operation operation) {
        Set<String> offered = new LinkedHashSet<>();
        for (ResponseModel response : operation.responses()) {
            if (response.status().startsWith("2")) {
                response.content().keySet().stream()
                        .filter(mediaType -> !hasInvalidHeaderCharacter(mediaType))
                        .forEach(offered::add);
            }
        }
        if (offered.isEmpty()) {
            return "*/*";
        }
        List<String> readable = offered.stream().filter(RequestBuilder::isJson).toList();
        if (readable.isEmpty()) {
            return String.join(", ", offered);
        }
        StringJoiner written = new StringJoiner(", ");
        readable.forEach(written::add);
        offered.stream().filter(mediaType -> !isJson(mediaType))
                .forEach(mediaType -> written.add(mediaType + ";q=0.5"));
        return written.toString();
    }

    /**
     * The media type a body is sent as: the first JSON one it offers, {@code application/json} for
     * a range that holds JSON, such as {@code application/*}, and otherwise a web form. A media
     * type no header can carry is skipped. JSON comes first, since a form holds no nested values.
     *
     * @return the media type, or nothing when the body offers neither JSON nor a web form
     */
    static Optional<String> mediaTypeToSend(RequestBodyModel body) {
        Objects.requireNonNull(body, "body");
        // A media type goes into Content-Type, so one no header can carry is skipped here, not
        // refused when the request is built.
        List<String> offered = body.mediaTypes().stream()
                .filter(mediaType -> !hasInvalidHeaderCharacter(mediaType))
                .toList();
        Optional<String> json = offered.stream().filter(RequestBuilder::isJson).findFirst();
        if (json.isPresent()) {
            return json.map(RequestBuilder::concrete);
        }
        return offered.stream().filter(RequestBuilder::isForm).findFirst();
    }

    /** Whether a body of this media type is written as the fields of a web form. */
    static boolean isForm(String mediaType) {
        return FORM.equals(mediaType);
    }

    private static boolean isJson(String mediaType) {
        return "application/json".equals(mediaType) || mediaType.endsWith("+json")
                || isJsonWildcard(mediaType);
    }

    private static boolean isJsonWildcard(String mediaType) {
        return "*/*".equals(mediaType) || "application/*".equals(mediaType);
    }

    // Content-Type names one media type, not a range.
    private static String concrete(String mediaType) {
        return isJsonWildcard(mediaType) ? "application/json" : mediaType;
    }

    // A body that holds the text it is sent as, broken on purpose, is sent as that text, whatever
    // its media type. Otherwise a form is written by the rules of a query string, and anything else
    // as JSON.
    private static Payload written(BodyValue body) {
        String text = body.sentAs().orElseGet(() -> isForm(body.mediaType())
                ? asForm(body.value()) : JsonText.write(body.value()));
        return Payload.of(text.getBytes(StandardCharsets.UTF_8), body.mediaType());
    }

    private static String asForm(JsonValue value) {
        if (!(value instanceof JsonValue.JsonObject object)) {
            // The fields of a form are named by the members of an object.
            throw new IllegalArgumentException("a web form is written as the fields of an object, "
                    + "and this body is not one");
        }
        StringJoiner written = new StringJoiner("&");
        object.members().forEach((name, held) -> pairs(name, held, true).forEach(written::add));
        return written.toString();
    }

    /**
     * Whether a request could carry this value in this place, judged on the value written out as
     * {@link #build} writes it.
     *
     * <p>In the path, it must not write out as nothing, as a list of one empty string does. In a
     * header, it must hold no character the HTTP client refuses, such as a line break or a letter
     * outside ASCII. Any value passes for the query, a cookie and the body, though {@link #build}
     * refuses a body sent as a web form that is not an object.
     */
    static boolean canBeSentFrom(JsonValue value, ParameterLocation location) {
        String written = joined(value, false, ",");
        return switch (location) {
            case PATH -> !written.isEmpty();
            case HEADER -> !hasInvalidHeaderCharacter(written);
            // Both are percent-encoded on the way out, so nothing in them can end anything early.
            case QUERY, COOKIE -> true;
            // A body sent as a web form that is not an object is refused by build, not here.
            case BODY -> true;
        };
    }

    // One value as a single string, as a path, a header and a cookie need it.
    private static String joined(JsonValue value, Parameter parameter, String separator) {
        return joined(value, parameter.explode(), separator);
    }

    private static String joined(JsonValue value, boolean explode, String separator) {
        return switch (value) {
            case JsonValue.JsonArray array -> array.elements().stream()
                    .map(RequestBuilder::scalar)
                    .reduce((a, b) -> a + separator + b)
                    .orElse("");
            case JsonValue.JsonObject object -> {
                StringJoiner written = new StringJoiner(separator);
                String pairing = explode ? "=" : separator;
                object.members().forEach((member, held) ->
                        written.add(member + pairing + scalar(held)));
                yield written.toString();
            }
            default -> scalar(value);
        };
    }

    // A value as text: a string without quotes, a number without exponent or trailing zeros, null
    // as nothing.
    private static String scalar(JsonValue value) {
        return switch (value) {
            case JsonValue.JsonString string -> string.value();
            case JsonValue.JsonNumber number -> plain(number.value());
            case JsonValue.JsonBoolean bool -> String.valueOf(bool.value());
            case JsonValue.JsonNull ignored -> "";
            // OpenAPI leaves undefined how a list or an object nested in another is written; it is
            // flattened with commas.
            case JsonValue.JsonArray array -> array.elements().stream()
                    .map(RequestBuilder::scalar).reduce((a, b) -> a + "," + b).orElse("");
            case JsonValue.JsonObject object -> {
                StringJoiner written = new StringJoiner(",");
                object.members().forEach((member, held) -> written.add(member + "," + scalar(held)));
                yield written.toString();
            }
        };
    }

    private static String plain(BigDecimal number) {
        return number.stripTrailingZeros().toPlainString();
    }

    // A base with a query or a fragment is refused: a path added to its end would go inside them.
    private static String base(String baseUrl) {
        String trimmed = baseUrl.trim();
        if (trimmed.isEmpty()) {
            throw new IllegalArgumentException("a request needs the address the API lives at");
        }
        if (trimmed.indexOf('?') >= 0 || trimmed.indexOf('#') >= 0) {
            throw new IllegalArgumentException("the address '" + baseUrl + "' carries a query "
                    + "string or a fragment of its own, and a path cannot be added to the end of "
                    + "it; give the address up to the path only");
        }
        int end = trimmed.length();
        while (end > 0 && trimmed.charAt(end - 1) == '/') {
            end--;
        }
        return trimmed.substring(0, end);
    }

    // The HTTP client would refuse the value when sending; it is refused here, with the name of the
    // header.
    private static String checkedHeaderValue(String name, String value) {
        if (hasInvalidHeaderCharacter(value)) {
            throw new IllegalArgumentException("the value for the header '" + name + "' contains a "
                    + "character no header can carry - a line break, a control character or "
                    + "anything outside plain ASCII");
        }
        return value;
    }

    // The rule of the HTTP client: a tab, and the characters from space to ~. RFC 9110 also allows
    // other bytes; the limit is that of the client.
    private static boolean hasInvalidHeaderCharacter(String value) {
        return value.chars().anyMatch(c -> (c < 0x20 && c != '\t') || c > 0x7e);
    }

    // Everything but the unreserved characters of RFC 3986, section 2.3, as UTF-8 bytes in
    // hexadecimal. A slash left as it is would start another path segment.
    private static String encode(String value) {
        StringBuilder encoded = new StringBuilder(value.length());
        for (byte b : value.getBytes(StandardCharsets.UTF_8)) {
            char character = (char) (b & 0xFF);
            if (isUnreserved(character)) {
                encoded.append(character);
            } else {
                encoded.append('%').append(String.format("%02X", b & 0xFF));
            }
        }
        return encoded.toString();
    }

    private static boolean isUnreserved(char character) {
        return (character >= 'a' && character <= 'z')
                || (character >= 'A' && character <= 'Z')
                || (character >= '0' && character <= '9')
                || character == '-' || character == '.' || character == '_' || character == '~';
    }
}
