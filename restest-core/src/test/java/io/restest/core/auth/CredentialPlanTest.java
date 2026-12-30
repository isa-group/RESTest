package io.restest.core.auth;

import static io.restest.core.auth.CredentialModels.CORE;
import static io.restest.core.auth.CredentialModels.IN_THE_HEADER;
import static io.restest.core.auth.CredentialModels.KEY;
import static io.restest.core.auth.CredentialModels.credentials;
import static io.restest.core.auth.CredentialModels.gather;
import static io.restest.core.auth.CredentialModels.get;
import static io.restest.core.auth.CredentialModels.model;
import static io.restest.core.auth.CredentialModels.orderedSchemes;
import static io.restest.core.auth.CredentialModels.otherKinds;
import static io.restest.core.auth.CredentialModels.petstore;
import static io.restest.core.auth.CredentialModels.requiring;
import static io.restest.core.auth.CredentialModels.twoSchemes;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import io.restest.core.model.ApiModel;
import io.restest.core.model.OperationId;
import io.restest.core.model.ParameterLocation;
import io.restest.core.model.SecurityRequirement;
import io.restest.core.model.SecurityScheme;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class CredentialPlanTest {

    @Nested
    @DisplayName("reading what was handed over")
    class Reading {

        @Test
        @DisplayName("a key on its own answers the document's one scheme, even one ending in =")
        void a_key_on_its_own_answers_the_only_scheme() {
            CredentialPlan.Found found = gather(petstore(), AuthGiven.typed(KEY, 1));

            assertThat(found.refusals()).isEmpty();
            assertThat(credentials(found, "getInventory"))
                    .containsExactly(new Credential(new Place(Place.Where.HEADER, "api_key"),
                            new Secret(KEY, "REDACTED-AUTH")));
        }

        @Test
        @DisplayName("a key for a scheme names it before an =, and the text in its place names it too")
        void a_key_for_a_scheme_names_it() {
            CredentialPlan.Found found = gather(twoSchemes(), AuthGiven.typed("other=" + KEY, 1));

            assertThat(found.refusals()).isEmpty();
            assertThat(credentials(found, "listPets"))
                    .containsExactly(new Credential(new Place(Place.Where.QUERY, "token"),
                            new Secret(KEY, "REDACTED-AUTH.other")));
        }

        @Test
        @DisplayName("a scheme named with a space, or in other capitals, is still the scheme meant")
        void names_are_read_the_way_people_write_them() {
            ApiModel dhl = model(Map.of("API Key",
                            new SecurityScheme.ApiKey(ParameterLocation.HEADER, "DHL-API-Key")),
                    Optional.of(requiring("API Key")), get("track", "/track"));

            CredentialPlan.Found spaced = gather(dhl, AuthGiven.typed("API Key=" + KEY, 1));
            CredentialPlan.Found capitals = gather(dhl, AuthGiven.typed("api key=" + KEY, 1));

            assertThat(credentials(spaced, "track")).extracting(Credential::secret)
                    .containsExactly(new Secret(KEY, "REDACTED-AUTH.API_Key"));
            assertThat(credentials(capitals, "track")).extracting(Credential::secret)
                    .containsExactly(new Secret(KEY, "REDACTED-AUTH.API_Key"));
        }

        @Test
        @DisplayName("of two scheme names a text begins with, the longer is the one it names")
        void the_longest_name_wins() {
            ApiModel model = model(Map.of(
                            "key", new SecurityScheme.ApiKey(ParameterLocation.HEADER, "X-Short"),
                            "key=inner", new SecurityScheme.ApiKey(ParameterLocation.HEADER, "X-Long")),
                    Optional.of(new SecurityRequirement(List.of(Set.of("key"), Set.of("key=inner")))),
                    get("listPets", "/pets"));

            CredentialPlan.Found found = gather(model, AuthGiven.typed("key=inner=" + KEY, 1));

            assertThat(credentials(found, "listPets")).extracting(Credential::place)
                    .containsExactly(new Place(Place.Where.HEADER, "X-Long"));
        }

        @Test
        @DisplayName("a key given with its place goes there, whatever capitals the place is written in")
        void a_key_with_its_place_goes_there() {
            ApiModel nothingDeclared = model(Map.of(), Optional.empty(), get("listPets", "/pets"));

            assertThat(credentials(gather(nothingDeclared,
                    AuthGiven.typed("HEADER:X-API-Key=" + KEY, 1)), "listPets"))
                    .containsExactly(new Credential(new Place(Place.Where.HEADER, "X-API-Key"),
                            new Secret(KEY, "REDACTED-AUTH.header.X-API-Key")));
            assertThat(credentials(gather(nothingDeclared,
                    AuthGiven.typed("query:api key=" + KEY, 1)), "listPets"))
                    .containsExactly(new Credential(new Place(Place.Where.QUERY, "api key"),
                            new Secret(KEY, "REDACTED-AUTH.query.api_key")));
            assertThat(credentials(gather(nothingDeclared,
                    AuthGiven.typed("cookie:sid=" + KEY, 1)), "listPets"))
                    .containsExactly(new Credential(new Place(Place.Where.COOKIE, "sid"),
                            new Secret(KEY, "REDACTED-AUTH.cookie.sid")));
        }

        @Test
        @DisplayName("one typed for the place a key in the environment goes wins over it, silently")
        void the_command_line_wins_over_the_environment() {
            CredentialPlan.Found found = gather(petstore(),
                    AuthGiven.fromTheEnvironment("from-the-environment"),
                    AuthGiven.typed("api_key=" + KEY, 1));

            assertThat(found.refusals()).isEmpty();
            assertThat(found.warnings()).isEmpty();
            assertThat(credentials(found, "getInventory")).extracting(Credential::secret)
                    .extracting(Secret::value).containsExactly(KEY);
        }

        @Test
        @DisplayName("a key too short, left in the environment and replaced by one typed, is never mentioned")
        void a_replaced_key_is_never_objected_to() {
            for (String typed : List.of("api_key=" + KEY, "header:api_key=" + KEY)) {
                CredentialPlan.Found found = gather(petstore(),
                        AuthGiven.fromTheEnvironment("abc"), AuthGiven.typed(typed, 1));

                assertThat(found.refusals()).describedAs(typed).isEmpty();
                assertThat(found.warnings()).describedAs(typed).isEmpty();
                assertThat(credentials(found, "getInventory")).describedAs(typed)
                        .extracting(Credential::secret).extracting(Secret::value)
                        .containsExactly(KEY);
                assertThat(found.plan().placed()).describedAs(typed)
                        .extracting(CredentialPlan.Placed::named)
                        .containsExactly("the key given with --auth");
            }
        }

        @Test
        @DisplayName("a line break at the end of the variable, as a file read into it leaves, is not part of the key")
        void a_line_break_ending_the_variable_is_left_off() {
            for (String end : List.of("\n", "\r\n", "\n\n")) {
                CredentialPlan.Found found = gather(petstore(),
                        AuthGiven.fromTheEnvironment(KEY + end));

                assertThat(found.warnings()).isEmpty();
                assertThat(credentials(found, "getInventory")).extracting(Credential::secret)
                        .extracting(Secret::value).containsExactly(KEY);
            }
            assertThat(AuthGiven.fromTheEnvironment("\r\n").isEmpty()).isTrue();
            assertThat(gather(petstore(), AuthGiven.fromTheEnvironment("Zk9-leakprobe-4f\nmore"))
                    .warnings()).singleElement().asString().contains("a line break");
        }

        @Test
        @DisplayName("two keys whose names come out the same in the text put in their place are told apart")
        void no_two_keys_share_the_text_in_their_place() {
            ApiModel model = model(orderedSchemes(
                            "API Key", new SecurityScheme.ApiKey(ParameterLocation.HEADER, "X-One"),
                            "API_Key", new SecurityScheme.ApiKey(ParameterLocation.HEADER, "X-Two")),
                    Optional.of(new SecurityRequirement(List.of(Set.of("API Key", "API_Key")))),
                    get("track", "/track"));

            CredentialPlan.Found found = gather(model, AuthGiven.typed("API Key=" + KEY, 1),
                    AuthGiven.typed("API_Key=Qm7-leakprobe-8x+z/Pt==", 2));

            assertThat(credentials(found, "track")).extracting(Credential::secret)
                    .extracting(Secret::mask)
                    .containsExactlyInAnyOrder("REDACTED-AUTH.API_Key", "REDACTED-AUTH.API_Key.2");
            assertThat(found.plan().placed()).extracting(CredentialPlan.Placed::mask)
                    .containsExactly("REDACTED-AUTH.API_Key", "REDACTED-AUTH.API_Key.2");
        }

        @Test
        @DisplayName("a key in the environment that cannot be used is left out with a warning, not refused")
        void a_key_in_the_environment_only_warns() {
            ApiModel nothingDeclared = model(Map.of(), Optional.empty(), get("listPets", "/pets"));

            CredentialPlan.Found found = gather(nothingDeclared,
                    AuthGiven.fromTheEnvironment(KEY));

            assertThat(found.refusals()).isEmpty();
            assertThat(found.warnings()).singleElement().asString()
                    .startsWith("the key in RESTEST_AUTH is a key on its own")
                    .endsWith("the run goes on without it")
                    .doesNotContain(CORE);
            assertThat(found.plan().isEmpty()).isTrue();
        }
    }

    @Nested
    @DisplayName("refusing what cannot be used")
    class Refusing {

        @Test
        @DisplayName("every refusal says why without repeating the key")
        void no_refusal_repeats_the_key() {
            Map<String, CredentialPlan.Found> refused = refusedKeys();

            refused.forEach((what, found) -> {
                assertThat(found.refusals()).describedAs(what).isNotEmpty();
                assertThat(found.refusals()).describedAs(what)
                        .allSatisfy(refusal -> assertThat(refusal).doesNotContain(CORE));
                assertThat(found.plan().isEmpty()).describedAs(what).isTrue();
            });
            assertThat(refused.get("on its own, two schemes").refusals()).singleElement()
                    .asString().contains("key, other").contains("--auth key=<key>");
            assertThat(refused.get("a bearer").refusals()).singleElement().asString()
                    .contains("HTTP bearer scheme")
                    .describedAs("a token somebody already holds has a way in, and is told it")
                    .endsWith("goes with every request as --auth "
                            + "'header:Authorization=Bearer <token>'");
            assertThat(refused.get("a basic").refusals()).singleElement().asString()
                    .endsWith("--auth 'header:Authorization=Basic <user:password in Base64>'");
            assertThat(refused.get("on its own, only a bearer declared").refusals())
                    .singleElement().asString()
                    .describedAs("a token typed the way a key would be is told how a token goes")
                    .contains("--auth header:<name>=<key>")
                    .endsWith("The document's bearerAuth is an HTTP bearer scheme, and one "
                            + "already held goes with every request as --auth "
                            + "'header:Authorization=Bearer <token>'");
            assertThat(refused.get("a digest").refusals()).singleElement().asString()
                    .describedAs("a digest is worked out afresh for every request, so no header "
                            + "held already would do")
                    .endsWith("so it cannot send this one");
            assertThat(refused.get("the cookie header").refusals()).singleElement().asString()
                    .contains("--auth cookie:<name>=<key>");
            assertThat(refused.get("following redirections").refusals()).singleElement()
                    .asString().contains("engine.followRedirects");
            assertThat(refused.get("the query, and a key without the name it goes under")
                    .refusals()).singleElement().asString().contains("nothing but '='")
                    .contains("query:<name>=<key>");
            assertThat(refused.get("shorter than four characters").refusals()).singleElement()
                    .asString().contains("shorter than 4 characters");
            assertThat(refused.get("a name before an = that is no scheme's").refusals())
                    .singleElement().asString().contains("no scheme of that name")
                    .contains("--auth api_key=<key>");
            assertThat(refused.get("a name before an = that is none of two schemes'").refusals())
                    .singleElement().asString().contains("no scheme of that name")
                    .contains("key, other");
            assertThat(refused.get("twice for one place").refusals()).singleElement().asString()
                    .isEqualTo("the key given with the second --auth goes in the header api_key, "
                            + "and so does the key given with --auth: one key for each place");
        }

        private static final String SAY_WHERE = "say where it goes instead: --auth header:<name>=<key>, "
                + "query:<name>=<key> or cookie:<name>=<key>";

        @Test
        void an_empty_key_a_key_on_its_own_or_one_naming_no_scheme_is_refused_with_its_words() {
            ApiModel pet = petstore();
            ApiModel two = twoSchemes();
            ApiModel none = model(Map.of(), Optional.empty(), get("listPets", "/pets"));
            ApiModel aBearer = model(Map.of("bearerAuth",
                            new SecurityScheme.Http("bearer", Optional.empty())),
                    Optional.empty(), get("listPets", "/pets"));

            assertThat(refusal(pet, "")).isEqualTo("the key given with --auth is empty, and a key "
                    + "is needed after --auth");
            assertThat(refusal(none, KEY)).isEqualTo("the key given with --auth is a key on its "
                    + "own, and the document declares no API key for it to answer; " + SAY_WHERE);
            assertThat(refusal(aBearer, KEY)).isEqualTo("the key given with --auth is a key on its "
                    + "own, and the document declares no API key for it to answer; " + SAY_WHERE
                    + ". The document's bearerAuth is an HTTP bearer scheme, and one already held "
                    + "goes with every request as --auth 'header:Authorization=Bearer <token>'");
            assertThat(refusal(two, KEY)).isEqualTo("the key given with --auth is a key on its "
                    + "own, and the document declares 2 API keys: key, other. Name the one it is "
                    + "for: --auth key=<key>");
            assertThat(refusal(none, "apikey=" + KEY)).isEqualTo("the key given with --auth reads "
                    + "as <name>=<key>, and the document declares no scheme of that name, nor any "
                    + "API key at all; " + SAY_WHERE);
            assertThat(refusal(pet, "apikey=" + KEY)).isEqualTo("the key given with --auth reads "
                    + "as <name>=<key>, and the document declares no scheme of that name: its one "
                    + "API key is api_key. Name it: --auth api_key=<key>, which also sends a key "
                    + "holding an '=' of its own as it is");
            assertThat(refusal(two, "apikey=" + KEY)).isEqualTo("the key given with --auth reads "
                    + "as <name>=<key>, and the document declares no scheme of that name: it "
                    + "declares 2 API keys: key, other. Name the one it is for: --auth key=<key>");
        }

        @Test
        void a_key_given_with_its_place_and_a_part_missing_is_refused_with_its_words() {
            ApiModel none = model(Map.of(), Optional.empty(), get("listPets", "/pets"));

            assertThat(refusal(none, "header:Zk9-leakprobe-4f")).isEqualTo("the key given with "
                    + "--auth says which part of the request a key goes in, and not the name it "
                    + "goes under and the key: write it as header:<name>=<key>");
            assertThat(refusal(none, "query:=" + KEY)).isEqualTo("the key given with --auth does "
                    + "not say under which name the key goes");
            assertThat(refusal(none, "cookie:sid=")).isEqualTo("the key given with --auth gives "
                    + "no key after the '='");
            assertThat(refusal(none, "query:Zk9leakprobe4fqRw==")).isEqualTo("the key given with "
                    + "--auth gives nothing but '=' after the name it goes under, which is how a "
                    + "key written in Base64 ends: write the name first, as query:<name>=<key>");
        }

        @Test
        void a_key_for_a_scheme_that_is_empty_or_cannot_be_sent_is_refused_with_its_words() {
            ApiModel pet = petstore();
            ApiModel otherKinds = otherKinds();

            assertThat(refusal(pet, "api_key=")).isEqualTo("the key given with --auth names the "
                    + "scheme 'api_key' and gives no key after the '='");
            assertThat(refusal(otherKinds, "bearer=" + KEY)).isEqualTo("the key given with --auth "
                    + "is for 'bearer', which is an HTTP bearer scheme; RESTest 2.0 sends only API "
                    + "keys, so it cannot send this one; one you already hold goes with every "
                    + "request as --auth 'header:Authorization=Bearer <token>'");
            assertThat(refusal(otherKinds, "basic=" + KEY)).isEqualTo("the key given with --auth "
                    + "is for 'basic', which is an HTTP basic scheme; RESTest 2.0 sends only API "
                    + "keys, so it cannot send this one; one you already hold goes with every "
                    + "request as --auth 'header:Authorization=Basic <user:password in Base64>'");
            assertThat(refusal(otherKinds, "digest=" + KEY)).isEqualTo("the key given with --auth "
                    + "is for 'digest', which is an HTTP digest scheme; RESTest 2.0 sends only API "
                    + "keys, so it cannot send this one");
            assertThat(refusal(otherKinds, "oauth=" + KEY)).isEqualTo("the key given with --auth "
                    + "is for 'oauth', which is a scheme of type oauth2; RESTest 2.0 sends only "
                    + "API keys, so it cannot send this one");
            assertThat(refusal(otherKinds, "broken=" + KEY)).isEqualTo("the key given with --auth "
                    + "is for 'broken', which the document declares in a way RESTest cannot use: "
                    + "it names no header; " + SAY_WHERE);
        }

        @Test
        void two_keys_for_one_place_are_refused_with_their_words() {
            ApiModel pet = petstore();

            assertThat(gather(pet, AuthGiven.typed(KEY, 1), AuthGiven.typed("api_key=" + KEY, 2))
                    .refusals()).containsExactly("the key given with the second --auth goes in the "
                    + "header api_key, and so does the key given with --auth: one key for each "
                    + "place");
        }

        @Test
        void a_key_that_cannot_reach_the_api_as_it_is_or_safely_is_refused_with_its_words() {
            ApiModel pet = petstore();
            ApiModel none = model(Map.of(), Optional.empty(), get("listPets", "/pets"));
            ApiModel otherKinds = otherKinds();

            assertThat(refusal(pet, "abc")).isEqualTo("the key given with --auth is shorter than 4 "
                    + "characters: a key is hidden wherever it appears in what the run writes, and "
                    + "one this short would be hidden inside ordinary words and numbers too");
            assertThat(refusal(pet, "api_key=" + KEY + "\t")).isEqualTo("the key given with --auth "
                    + "holds a character that cannot be sent as it is: a line break, a tab or a "
                    + "character outside plain ASCII");
            assertThat(refusal(pet, "api_key=" + KEY + " ")).isEqualTo("the key given with --auth "
                    + "begins or ends with a space, which would not reach the API as it was given");
            assertThat(refusal(none, "cookie:sid=" + KEY + ";x")).isEqualTo("the key given with "
                    + "--auth goes in a cookie, and holds a character a cookie cannot carry: a "
                    + "space, a quotation mark, a comma, a semicolon or a backslash");
            assertThat(refusal(none, "header:X Key=" + KEY)).isEqualTo("the key given with --auth "
                    + "goes in a header whose name is not one a header can have; write it as "
                    + "header:<name>=<key>");
            assertThat(refusal(none, "cookie:s id=" + KEY)).isEqualTo("the key given with --auth "
                    + "goes in a cookie whose name is not one a cookie can have; write it as "
                    + "cookie:<name>=<key>");
            assertThat(refusal(otherKinds, "badName=" + KEY)).isEqualTo("the key given with --auth "
                    + "goes in a header whose name is not one a header can have; " + SAY_WHERE);
            assertThat(refusal(otherKinds, "owned=" + KEY)).isEqualTo("the key given with --auth "
                    + "goes in the header Content-Type, which RESTest's HTTP client writes itself");
            assertThat(refusal(none, "header:Cookie=" + KEY)).isEqualTo("the key given with --auth "
                    + "goes in the header Cookie, which RESTest's HTTP client writes itself; for a "
                    + "cookie, write --auth cookie:<name>=<key>");
            assertThat(CredentialPlan.gather(List.of(AuthGiven.typed(KEY, 1)), pet, true)
                    .refusals()).containsExactly("the key given with --auth goes in the header "
                    + "api_key, and engine.followRedirects is on: a redirection to another machine "
                    + "would carry the key there. Leave redirections off, or give the key in the "
                    + "query");
            assertThat(refusal(pet, "AUTH")).isEqualTo("the key given with --auth is part of the "
                    + "text RESTest writes in the place of a key, so it could not be hidden");
        }

        @Test
        void a_key_in_the_environment_gets_the_same_words_and_the_run_goes_on() {
            ApiModel pet = petstore();

            assertThat(gather(pet, AuthGiven.fromTheEnvironment("api_key=")).warnings())
                    .containsExactly("the key in RESTEST_AUTH names the scheme 'api_key' and gives "
                            + "no key after the '='; the run goes on without it");
            assertThat(gather(pet, AuthGiven.fromTheEnvironment("api_key=" + KEY + " "))
                    .warnings()).containsExactly("the key in RESTEST_AUTH begins or ends with a "
                            + "space, which would not reach the API as it was given; the run goes "
                            + "on without it");
        }

        @Test
        @DisplayName("a key with two things wrong is told the first, in one order")
        void of_two_objections_the_first_is_said() {
            ApiModel pet = petstore();
            ApiModel none = model(Map.of(), Optional.empty(), get("listPets", "/pets"));

            assertThat(refusal(none, "query:==")).contains("not say under which name");
            assertThat(refusal(pet, "a\tb")).contains("shorter than 4 characters");
            assertThat(refusal(pet, " leakprobe\t4f")).contains("a line break, a tab");
            assertThat(refusal(none, "cookie:sid= leakprobe"))
                    .contains("begins or ends with a space");
            assertThat(refusal(none, "header:Host=leakprobe "))
                    .contains("begins or ends with a space");
            assertThat(refusal(none, "cookie:s id=leak;probe"))
                    .contains("a semicolon or a backslash");
            assertThat(refusalFollowingRedirects(none, "header:X Key=leakprobe"))
                    .contains("whose name is not one a header can have");
            assertThat(refusalFollowingRedirects(none, "header:Host=leakprobe"))
                    .contains("client writes itself");
            assertThat(refusalFollowingRedirects(pet, "AUTH")).contains("engine.followRedirects");
        }

        @Test
        @DisplayName("two keys typed for one header, in two capitalisations, are one too many")
        void one_header_in_two_capitalisations_is_one_place() {
            ApiModel model = model(Map.of("api_key", IN_THE_HEADER),
                    Optional.of(requiring("api_key")), get("listPets", "/pets"));

            CredentialPlan.Found found = gather(model, AuthGiven.typed(KEY, 1),
                    AuthGiven.typed("header:x-other=" + KEY + "2", 2),
                    AuthGiven.typed("header:X-OTHER=" + KEY + "3", 3));

            assertThat(found.refusals()).singleElement().asString()
                    .isEqualTo("the key given with the third --auth goes in the header X-OTHER, "
                            + "and so does the key given with the second --auth: one key for "
                            + "each place");
        }

        private static Map<String, CredentialPlan.Found> refusedKeys() {
            ApiModel pet = petstore();
            ApiModel two = twoSchemes();
            ApiModel none = model(Map.of(), Optional.empty(), get("listPets", "/pets"));
            ApiModel otherKinds = otherKinds();
            Map<String, CredentialPlan.Found> refused = new LinkedHashMap<>();
            refused.put("empty", gather(pet, AuthGiven.typed("", 1)));
            refused.put("on its own, no scheme", gather(none, AuthGiven.typed(KEY, 1)));
            refused.put("on its own, two schemes", gather(two, AuthGiven.typed(KEY, 1)));
            refused.put("a bearer", gather(otherKinds, AuthGiven.typed("bearer=" + KEY, 1)));
            refused.put("a basic", gather(otherKinds, AuthGiven.typed("basic=" + KEY, 1)));
            refused.put("on its own, only a bearer declared", gather(model(Map.of("bearerAuth",
                    new SecurityScheme.Http("bearer", Optional.empty())), Optional.empty(),
                    get("listPets", "/pets")), AuthGiven.typed(KEY, 1)));
            refused.put("a digest", gather(otherKinds, AuthGiven.typed("digest=" + KEY, 1)));
            refused.put("oauth", gather(otherKinds, AuthGiven.typed("oauth=" + KEY, 1)));
            refused.put("broken", gather(otherKinds, AuthGiven.typed("broken=" + KEY, 1)));
            refused.put("no name for its header",
                    gather(otherKinds, AuthGiven.typed("badName=" + KEY, 1)));
            refused.put("a header the client writes",
                    gather(otherKinds, AuthGiven.typed("owned=" + KEY, 1)));
            refused.put("scheme and nothing after",
                    gather(pet, AuthGiven.typed("api_key=", 1)));
            refused.put("a place and no =",
                    gather(none, AuthGiven.typed("header:Zk9-leakprobe-4f", 1)));
            refused.put("a header, and a key without the name it goes under",
                    gather(none, AuthGiven.typed("header:" + KEY, 1)));
            refused.put("the query, and a key without the name it goes under",
                    gather(none, AuthGiven.typed("query:Zk9leakprobe4fqRw==", 1)));
            refused.put("a cookie, and a key without the name it goes under",
                    gather(none, AuthGiven.typed("cookie:Zk9leakprobe4fqRw==", 1)));
            refused.put("shorter than four characters", gather(pet, AuthGiven.typed("abc", 1)));
            refused.put("a scheme's key shorter than four characters",
                    gather(pet, AuthGiven.typed("api_key==", 1)));
            refused.put("a name before an = that is no scheme's",
                    gather(pet, AuthGiven.typed("apikey=" + KEY, 1)));
            refused.put("nothing before an = that has more after it",
                    gather(pet, AuthGiven.typed("=" + KEY, 1)));
            refused.put("a name before an =, and no key declared",
                    gather(none, AuthGiven.typed("leakprobe=" + KEY, 1)));
            refused.put("a name before an = that is none of two schemes'",
                    gather(two, AuthGiven.typed("leakprobe=" + KEY, 1)));
            refused.put("a place and no name", gather(none, AuthGiven.typed("query:=" + KEY, 1)));
            refused.put("a place and no key", gather(none, AuthGiven.typed("cookie:sid=", 1)));
            refused.put("a line break", gather(pet, AuthGiven.typed(KEY + "\r", 1)));
            refused.put("not ASCII", gather(pet, AuthGiven.typed(KEY + "é", 1)));
            refused.put("a space at the end", gather(pet, AuthGiven.typed(KEY + " ", 1)));
            refused.put("a space at the start", gather(pet, AuthGiven.typed(" " + KEY, 1)));
            refused.put("a cookie with a semicolon",
                    gather(none, AuthGiven.typed("cookie:sid=" + KEY + ";x", 1)));
            refused.put("a header name that is no name",
                    gather(none, AuthGiven.typed("header:X Key=" + KEY, 1)));
            refused.put("the cookie header",
                    gather(none, AuthGiven.typed("header:Cookie=" + KEY, 1)));
            refused.put("following redirections", CredentialPlan.gather(
                    List.of(AuthGiven.typed(KEY, 1)), pet, true));
            refused.put("twice for one place", gather(pet, AuthGiven.typed(KEY, 1),
                    AuthGiven.typed("api_key=" + KEY + "x", 2)));
            refused.put("part of its own replacement", gather(pet, AuthGiven.typed("AUTH", 1)));
            return refused;
        }

        private static String refusal(ApiModel model, String typed) {
            return onlyRefusal(gather(model, AuthGiven.typed(typed, 1)));
        }

        private static String refusalFollowingRedirects(ApiModel model, String typed) {
            return onlyRefusal(
                    CredentialPlan.gather(List.of(AuthGiven.typed(typed, 1)), model, true));
        }

        private static String onlyRefusal(CredentialPlan.Found found) {
            assertThat(found.refusals()).hasSize(1);
            return found.refusals().get(0);
        }
    }

    @Test
    @DisplayName("nothing handed over, and nothing asked for, is no plan at all")
    void nothing_is_no_plan() {
        CredentialPlan.Found found = gather(model(Map.of(), Optional.empty(),
                get("listPets", "/pets")));

        assertThat(found.refusals()).isEmpty();
        assertThat(found.warnings()).isEmpty();
        assertThat(found.plan().isEmpty()).isTrue();
        assertThat(found.plan().forOperation(OperationId.of("listPets"))).isEmpty();
        assertThatIllegalArgumentException().isThrownBy(() -> AuthGiven.typed(KEY, 0));
    }
}
