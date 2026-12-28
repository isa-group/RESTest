package io.restest.spec;

import static org.assertj.core.api.Assertions.assertThat;

import io.restest.core.model.ApiModel;
import io.restest.core.model.HttpMethod;
import io.restest.core.model.Operation;
import io.restest.core.model.OperationId;
import io.restest.core.model.Parameter;
import io.restest.core.model.ParameterLocation;
import io.restest.core.model.SecurityRequirement;
import io.restest.core.model.SecurityScheme;
import io.restest.core.model.SpecificationIssue;
import io.restest.core.schema.ObjectSchema;
import java.io.IOException;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SecurityReadingTest {

    private final SwaggerSpecificationParser parser = new SwaggerSpecificationParser();

    @Nested
    class OpenApi3Documents {

        @Test
        void every_kind_of_scheme_is_read_as_what_it_is_with_no_issue(@TempDir Path dir) throws IOException {
            ApiModel api = parse(dir, """
                    openapi: 3.0.3
                    info: {title: t, version: '1'}
                    paths: {}
                    components:
                      securitySchemes:
                        inAHeader: {type: apiKey, name: X-API-Key, in: header}
                        inTheQuery: {type: apiKey, name: api_key, in: query}
                        inACookie: {type: apiKey, name: sid, in: cookie}
                        bearer: {type: http, scheme: Bearer, bearerFormat: JWT}
                        basic: {type: http, scheme: basic}
                        oauth:
                          type: oauth2
                          flows:
                            implicit:
                              authorizationUrl: https://example.com/authorize
                              scopes: {}
                        connect: {type: openIdConnect, openIdConnectUrl: https://example.com/.well-known}
                    """);

            assertThat(api.securitySchemes()).containsExactly(
                    Map.entry("inAHeader",
                            new SecurityScheme.ApiKey(ParameterLocation.HEADER, "X-API-Key")),
                    Map.entry("inTheQuery",
                            new SecurityScheme.ApiKey(ParameterLocation.QUERY, "api_key")),
                    Map.entry("inACookie", new SecurityScheme.ApiKey(ParameterLocation.COOKIE, "sid")),
                    Map.entry("bearer", new SecurityScheme.Http("bearer", Optional.of("JWT"))),
                    Map.entry("basic", new SecurityScheme.Http("basic", Optional.empty())),
                    Map.entry("oauth", new SecurityScheme.Other("oauth2")),
                    Map.entry("connect", new SecurityScheme.Other("openIdConnect")));
            assertThat(api.issues())
                    .describedAs("a scheme RESTest does not send is not a fault of the document")
                    .isEmpty();
        }

        @Test
        void silence_no_requirement_and_alternatives_are_kept_apart(@TempDir Path dir) throws IOException {
            ApiModel api = parse(dir, """
                    openapi: 3.0.3
                    info: {title: t, version: '1'}
                    security:
                      - key: []
                    paths:
                      /inherits:
                        get: {operationId: inherits, responses: {'200': {description: ok}}}
                      /nothing:
                        get:
                          operationId: nothing
                          security: []
                          responses: {'200': {description: ok}}
                      /either:
                        get:
                          operationId: either
                          security:
                            - {}
                            - key: []
                              other: []
                          responses: {'200': {description: ok}}
                    components:
                      securitySchemes:
                        key: {type: apiKey, name: X-API-Key, in: header}
                        other: {type: apiKey, name: token, in: query}
                    """);

            assertThat(api.security()).contains(new SecurityRequirement(List.of(Set.of("key"))));
            assertThat(operation(api, "inherits").security()).isEmpty();
            assertThat(api.securityFor(operation(api, "inherits")))
                    .contains(new SecurityRequirement(List.of(Set.of("key"))));
            assertThat(operation(api, "nothing").security()).contains(SecurityRequirement.none());
            assertThat(operation(api, "either").security().orElseThrow().alternatives())
                    .containsExactly(Set.of(), Set.of("key", "other"));
            assertThat(api.issues()).isEmpty();
        }

        @Test
        void a_root_that_asks_for_nothing_reads_as_silence(@TempDir Path dir) throws IOException {
            ApiModel api = parse(dir, """
                    openapi: 3.0.3
                    info: {title: t, version: '1'}
                    security: []
                    paths:
                      /pets:
                        get: {operationId: listPets, responses: {'200': {description: ok}}}
                    components:
                      securitySchemes:
                        key: {type: apiKey, name: X-API-Key, in: header}
                    """);

            // The parser keeps an operation's own `security: []` but drops the document's.
            assertThat(api.security()).isEmpty();
            assertThat(api.securityFor(operation(api, "listPets"))).isEmpty();
        }

        @Test
        void a_reference_reads_as_its_scheme_and_a_broken_chain_as_unreadable(@TempDir Path dir) throws IOException {
            ApiModel api = parse(dir, """
                    openapi: 3.0.3
                    info: {title: t, version: '1'}
                    paths: {}
                    components:
                      securitySchemes:
                        key: {type: apiKey, name: X-API-Key, in: header}
                        alias: {$ref: '#/components/securitySchemes/key'}
                        aliasOfAlias: {$ref: '#/components/securitySchemes/alias'}
                        nowhere: {$ref: '#/components/securitySchemes/missing'}
                        round: {$ref: '#/components/securitySchemes/andRound'}
                        andRound: {$ref: '#/components/securitySchemes/round'}
                    """);

            SecurityScheme key = new SecurityScheme.ApiKey(ParameterLocation.HEADER, "X-API-Key");
            assertThat(api.securitySchemes().get("alias")).isEqualTo(key);
            assertThat(api.securitySchemes().get("aliasOfAlias")).isEqualTo(key);
            assertThat(api.securitySchemes().get("nowhere"))
                    .isInstanceOf(SecurityScheme.Unreadable.class);
            assertThat(api.securitySchemes().get("round"))
                    .isInstanceOf(SecurityScheme.Unreadable.class);
            assertThat(api.securitySchemes().get("andRound"))
                    .isInstanceOf(SecurityScheme.Unreadable.class);
        }

        @Test
        void a_broken_scheme_is_unreadable_and_costs_no_operation(@TempDir Path dir) throws IOException {
            ApiModel api = parse(dir, """
                    openapi: 3.0.3
                    info: {title: t, version: '1'}
                    security:
                      - noName: []
                    paths:
                      /pets:
                        get: {operationId: listPets, responses: {'200': {description: ok}}}
                    components:
                      securitySchemes:
                        noName: {type: apiKey, in: header}
                        noPlace: {type: apiKey, name: key}
                        badPlace: {type: apiKey, name: key, in: body}
                        noKind: {name: key, in: header}
                        noHttpScheme: {type: http}
                    """);

            assertThat(api.operations()).extracting(Operation::id)
                    .containsExactly(OperationId.of("listPets"));
            assertThat(api.securitySchemes().get("noName"))
                    .isEqualTo(new SecurityScheme.Unreadable("it is a key that goes in the header "
                            + "but does not say under which name"));
            assertThat(api.securitySchemes().get("noPlace"))
                    .isEqualTo(new SecurityScheme.Unreadable("it is a key that does not say "
                            + "whether it goes in a header, the query or a cookie"));
            assertThat(api.securitySchemes().get("badPlace"))
                    .isInstanceOf(SecurityScheme.Unreadable.class);
            assertThat(api.securitySchemes().get("noKind"))
                    .isInstanceOf(SecurityScheme.Unreadable.class);
            assertThat(api.securitySchemes().get("noHttpScheme"))
                    .isInstanceOf(SecurityScheme.Unreadable.class);
        }

        @Test
        void an_undeclared_scheme_is_one_issue_where_it_is_asked(@TempDir Path dir) throws IOException {
            ApiModel api = parse(dir, """
                    openapi: 3.0.3
                    info: {title: t, version: '1'}
                    security:
                      - missing: []
                    paths:
                      /pets:
                        get: {operationId: listPets, responses: {'200': {description: ok}}}
                        post:
                          operationId: addPet
                          security:
                            - alsoMissing: []
                            - key: []
                          responses: {'201': {description: ok}}
                    components:
                      securitySchemes:
                        key: {type: apiKey, name: X-API-Key, in: header}
                    """);

            assertThat(api.operations()).hasSize(2);
            assertThat(api.issues()).extracting(SpecificationIssue::location,
                            SpecificationIssue::message, SpecificationIssue::effect)
                    .containsExactly(
                            org.assertj.core.groups.Tuple.tuple("security",
                                    "the document asks for the security scheme 'missing', which "
                                            + "it does not declare",
                                    SpecificationIssue.Effect.DOCUMENT),
                            org.assertj.core.groups.Tuple.tuple("paths./pets.post.security",
                                    "addPet asks for the security scheme 'alsoMissing', which the "
                                            + "document does not declare",
                                    SpecificationIssue.Effect.DOCUMENT));
        }

        @Test
        void a_null_alternative_costs_no_operation_and_names_no_scheme(@TempDir Path dir) throws IOException {
            ApiModel api = parse(dir, """
                    openapi: 3.0.3
                    info: {title: t, version: '1'}
                    paths:
                      /pets:
                        get:
                          operationId: listPets
                          security: [~]
                          responses: {'200': {description: ok}}
                    """);

            assertThat(api.operations()).hasSize(1);
            assertThat(operation(api, "listPets").security())
                    .hasValueSatisfying(requirement -> assertThat(requirement.alternatives())
                            .allSatisfy(alternative -> assertThat(alternative).isEmpty()));
        }

        @Test
        void a_3_1_cookie_key_and_a_mutual_tls_scheme_are_read(@TempDir Path dir) throws IOException {
            ApiModel api = parse(dir, """
                    openapi: 3.1.0
                    info: {title: t, version: '1'}
                    paths:
                      /pets:
                        get:
                          operationId: listPets
                          security:
                            - session: []
                          responses: {'200': {description: ok}}
                    components:
                      securitySchemes:
                        session: {type: apiKey, name: sid, in: cookie}
                        certificate: {type: mutualTLS}
                    """);

            assertThat(api.securitySchemes()).containsExactly(
                    Map.entry("session", new SecurityScheme.ApiKey(ParameterLocation.COOKIE, "sid")),
                    Map.entry("certificate", new SecurityScheme.Other("mutualTLS")));
            assertThat(operation(api, "listPets").security())
                    .contains(new SecurityRequirement(List.of(Set.of("session"))));
        }
    }

    @Test
    void the_security_definitions_and_requirements_of_a_2_0_document_are_read(@TempDir Path dir) throws IOException {
        ApiModel api = parse(dir, """
                swagger: '2.0'
                info: {title: t, version: '1'}
                host: example.com
                securityDefinitions:
                  key: {type: apiKey, name: X-API-Key, in: header}
                  basic: {type: basic}
                security:
                  - key: []
                paths:
                  /inherits:
                    get: {operationId: inherits, responses: {'200': {description: ok}}}
                  /nothing:
                    get:
                      operationId: nothing
                      security: []
                      responses: {'200': {description: ok}}
                  /either:
                    get:
                      operationId: either
                      security:
                        - {}
                        - key: []
                      responses: {'200': {description: ok}}
                """);

        assertThat(api.securitySchemes()).containsExactly(
                Map.entry("key", new SecurityScheme.ApiKey(ParameterLocation.HEADER, "X-API-Key")),
                Map.entry("basic", new SecurityScheme.Http("basic", Optional.empty())));
        assertThat(api.security()).contains(new SecurityRequirement(List.of(Set.of("key"))));
        assertThat(operation(api, "inherits").security()).isEmpty();
        assertThat(operation(api, "nothing").security()).contains(SecurityRequirement.none());
        assertThat(operation(api, "either").security().orElseThrow().alternatives())
                .containsExactly(Set.of(), Set.of("key"));
    }

    @Nested
    class TheCorpus {

        @Test
        void eight_documents_declare_a_key_and_two_ask_for_it_nowhere() throws IOException {
            List<String> keyed = new ArrayList<>();
            List<ParameterLocation> where = new ArrayList<>();
            List<String> askedForNowhere = new ArrayList<>();
            for (Path file : realDocuments()) {
                ApiModel api = parser.parse(file.toString());
                Map<String, SecurityScheme.ApiKey> keys = keysOf(api);
                if (keys.isEmpty()) {
                    continue;
                }
                String name = file.getParent().getFileName().toString();
                keyed.add(name);
                keys.values().forEach(key -> where.add(key.location()));
                if (!rootNamesAScheme(api) && !anOperationNames(api, keys)) {
                    askedForNowhere.add(name);
                }
            }

            assertThat(keyed).containsExactlyInAnyOrder("Amadeus", "BigOven", "BingWebSearch",
                    "DHL", "Graphhopper", "OMDb", "Petstore", "Tumblr");
            assertThat(where).filteredOn(location -> location == ParameterLocation.HEADER)
                    .hasSize(4);
            assertThat(where).filteredOn(location -> location == ParameterLocation.QUERY)
                    .hasSize(4);
            assertThat(askedForNowhere).containsExactlyInAnyOrder("BigOven", "Tumblr");
        }

        @Test
        void the_petstore_declares_its_key_as_a_scheme_and_as_a_header() {
            ApiModel api = parser.parse("specifications/community/Petstore/openapi.yaml");

            assertThat(api.securitySchemes()).containsEntry("api_key",
                    new SecurityScheme.ApiKey(ParameterLocation.HEADER, "api_key"));
            assertThat(api.securitySchemes().get("petstore_auth"))
                    .isEqualTo(new SecurityScheme.Other("oauth2"));
            assertThat(operation(api, "getPetById").security())
                    .contains(new SecurityRequirement(List.of(Set.of("api_key"))));
            Operation deletePet = operation(api, "deletePet");
            assertThat(deletePet.security())
                    .contains(new SecurityRequirement(List.of(Set.of("petstore_auth"))));
            assertThat(deletePet.parameter("api_key", ParameterLocation.HEADER))
                    .hasValueSatisfying(header -> assertThat(header.required()).isFalse());
            assertThat(api.issues()).isEmpty();
        }

        @Test
        void dhl_names_a_scheme_with_a_space_and_language_tool_asks_for_its_key_as_inputs() {
            ApiModel dhl = parser.parse("specifications/community/DHL/openapi.yaml");
            ApiModel languageTool = parser.parse("specifications/community/LanguageTool/openapi.json");

            assertThat(dhl.securitySchemes()).containsEntry("API Key",
                    new SecurityScheme.ApiKey(ParameterLocation.HEADER, "DHL-API-Key"));
            assertThat(languageTool.securitySchemes()).isEmpty();
            Operation words = languageTool.operations().stream()
                    .filter(operation -> operation.method() == HttpMethod.GET
                            && operation.path().equals("/words"))
                    .findFirst().orElseThrow();
            assertThat(words.parameter("apiKey", ParameterLocation.QUERY))
                    .map(Parameter::required).contains(true);
            ObjectSchema form = (ObjectSchema) operation(languageTool, "check").requestBody()
                    .orElseThrow().schemaFor("application/x-www-form-urlencoded").orElseThrow();
            assertThat(form.property("apiKey")).isPresent();
        }

        @Test
        void no_requirement_names_an_undeclared_scheme() throws IOException {
            for (Path file : realDocuments()) {
                ApiModel api = parser.parse(file.toString());

                assertThat(api.issues())
                        .describedAs("%s", file)
                        .noneSatisfy(issue -> assertThat(issue.message())
                                .contains("which the document does not declare"));
            }
        }
    }

    private static Operation operation(ApiModel api, String id) {
        return api.operation(OperationId.of(id)).orElseThrow(() -> new AssertionError(
                api.title() + " has no operation " + id));
    }

    private static Map<String, SecurityScheme.ApiKey> keysOf(ApiModel api) {
        Map<String, SecurityScheme.ApiKey> keys = new LinkedHashMap<>();
        api.securitySchemes().forEach((name, scheme) -> {
            if (scheme instanceof SecurityScheme.ApiKey key) {
                keys.put(name, key);
            }
        });
        return keys;
    }

    private static boolean rootNamesAScheme(ApiModel api) {
        return api.security().map(root -> !root.schemesNamed().isEmpty()).orElse(false);
    }

    private static boolean anOperationNames(ApiModel api, Map<String, SecurityScheme.ApiKey> keys) {
        return api.operations().stream().anyMatch(operation -> operation.security()
                .map(own -> own.schemesNamed().stream().anyMatch(keys::containsKey))
                .orElse(false));
    }

    private ApiModel parse(Path dir, String document) throws IOException {
        Path file = Files.createTempFile(dir, "openapi", ".yaml");
        Files.writeString(file, document);
        return parser.parse(file.toString());
    }

    private static List<Path> realDocuments() throws IOException {
        Path root = specificationsRoot();
        try (Stream<Path> tree = Files.walk(root)) {
            return tree.filter(Files::isRegularFile)
                    .filter(file -> file.getFileName().toString().matches("openapi\\.(yaml|yml|json)"))
                    .filter(file -> !file.startsWith(root.resolve("fixtures")))
                    .sorted()
                    .toList();
        }
    }

    private static Path specificationsRoot() {
        URL resource = SecurityReadingTest.class.getClassLoader().getResource("specifications");
        assertThat(resource).isNotNull();
        try {
            return Paths.get(resource.toURI());
        } catch (URISyntaxException e) {
            throw new IllegalStateException(e);
        }
    }
}
