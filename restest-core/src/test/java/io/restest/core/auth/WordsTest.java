package io.restest.core.auth;

import static io.restest.core.auth.CredentialModels.KEY;
import static io.restest.core.auth.CredentialModels.PLAIN_PART_OF_KEY;
import static io.restest.core.auth.CredentialModels.petstore;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.util.List;
import org.junit.jupiter.api.Test;

class WordsTest {

    @Test
    void a_key_given_is_named_by_where_it_came_from_and_never_printed() {
        assertThat(AuthGiven.typed(KEY, 1).named()).isEqualTo("the key given with --auth");
        assertThat(AuthGiven.typed(KEY, 2).named()).isEqualTo("the key given with the second --auth");
        assertThat(AuthGiven.typed(KEY, 5).named()).isEqualTo("the key given with the fifth --auth");
        assertThat(List.of(6, 11, 12, 13, 21, 22, 23, 101, 111))
                .extracting(position -> AuthGiven.typed(KEY, position).named())
                .containsExactly("the key given with the 6th --auth",
                        "the key given with the 11th --auth", "the key given with the 12th --auth",
                        "the key given with the 13th --auth", "the key given with the 21st --auth",
                        "the key given with the 22nd --auth", "the key given with the 23rd --auth",
                        "the key given with the 101st --auth", "the key given with the 111th --auth");
        assertThat(AuthGiven.fromTheEnvironment(KEY).named()).isEqualTo("the key in RESTEST_AUTH");
        assertThat(AuthGiven.fromTheEnvironment(KEY).source())
                .isEqualTo(AuthGiven.Source.ENVIRONMENT);
        assertThat(AuthGiven.typed(KEY, 3).toString()).doesNotContain(PLAIN_PART_OF_KEY);
    }

    @Test
    void a_secret_prints_as_its_mask_and_is_equal_by_value_and_mask() {
        Secret secret = new Secret(KEY, "REDACTED-AUTH");

        assertThat(secret.toString()).isEqualTo("REDACTED-AUTH");
        assertThat(new Credential(new Place(Place.Where.HEADER, "api_key"), secret).toString())
                .doesNotContain(PLAIN_PART_OF_KEY);
        assertThat(secret).isEqualTo(new Secret(KEY, "REDACTED-AUTH"))
                .hasSameHashCodeAs(new Secret(KEY, "REDACTED-AUTH"))
                .isNotEqualTo(new Secret(KEY, "REDACTED-AUTH.other"))
                .isNotEqualTo(KEY);
        assertThatIllegalArgumentException().isThrownBy(() -> new Secret("", "REDACTED-AUTH"));
        assertThatIllegalArgumentException().isThrownBy(() -> new Secret(KEY, ""));
    }

    @Test
    void a_read_key_prints_where_it_goes_and_never_the_key() throws KeyReading.Refused {
        KeyReading.Key key = KeyReading.read(AuthGiven.typed("api_key=" + KEY, 1), petstore());

        assertThat(key.secret().value()).isEqualTo(KEY);
        assertThat(key.toString()).contains("api_key").doesNotContain(PLAIN_PART_OF_KEY);
    }

    @Test
    void a_header_place_is_the_same_whatever_its_capitals_and_no_other_place_is() {
        Place header = new Place(Place.Where.HEADER, "X-API-Key");

        assertThat(header.sameAs(new Place(Place.Where.HEADER, "x-api-key"))).isTrue();
        assertThat(header.sameAs(new Place(Place.Where.QUERY, "X-API-Key"))).isFalse();
        assertThat(new Place(Place.Where.QUERY, "Key").sameAs(new Place(Place.Where.QUERY, "key")))
                .isFalse();
        assertThat(header.described()).isEqualTo("the header X-API-Key");
        assertThat(new Place(Place.Where.QUERY, "k").described()).isEqualTo("the query parameter k");
        assertThat(new Place(Place.Where.FORM_FIELD, "k").described()).isEqualTo("the form field k");
        assertThat(new Place(Place.Where.COOKIE, "k").described()).isEqualTo("the cookie k");
        assertThatIllegalArgumentException().isThrownBy(() -> new Place(Place.Where.HEADER, ""));
    }

    @Test
    void encoding_writes_a_key_the_ways_addresses_forms_json_and_html_write_it() {
        assertThat(Encoding.percent("a b/+~é")).isEqualTo("a%20b%2F%2B~%C3%A9");
        assertThat(Encoding.percentInLowerCase("a b/+")).isEqualTo("a%20b%2f%2b");
        assertThat(Encoding.formStyle("a b*~.")).isEqualTo("a+b*%7E.");
        assertThat(Encoding.json("a\"b\\c/d\u0001", false)).isEqualTo("a\\\"b\\\\c/d\\u0001");
        assertThat(Encoding.json("c/d", true)).isEqualTo("c\\/d");
        assertThat(Encoding.jsonEscapingAllPunctuation("a=b", true)).isEqualTo("a\\u003Db");
        assertThat(Encoding.jsonEscapingAllPunctuation("a=b", false)).isEqualTo("a\\u003db");
        assertThat(Encoding.html("<a href='x'>&\"</a>", false))
                .isEqualTo("&lt;a href=&#39;x&#39;&gt;&amp;&quot;&lt;/a&gt;");
        assertThat(Encoding.html("'", true)).isEqualTo("&#x27;");
        assertThat(Encoding.decoded("a+b%20c%2Bd%zz%")).isEqualTo("a b c+d%zz%");
        assertThat(Encoding.decoded("caf%C3%A9é")).isEqualTo("caféé");
    }
}
