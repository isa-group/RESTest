package io.restest.gen;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.restest.core.json.JsonException;
import io.restest.core.model.HttpMethod;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;

class CampaignDocumentTest {

    @Test
    void a_campaign_is_read_with_its_strategies_sources_and_operations() {
        Campaign plan = CampaignDocument.read("""
                version: 2
                strategies:
                  - name: nominal
                    share: 70
                    kind: nominal
                    sources:
                      - source: enum
                      - source: dictionaries
                      - weighted: {example: 60, random: 40}
                  - name: pushing
                    share: 30
                    kind: fuzzing
                    sources:
                      - source: random
                operations:
                  methods: [GET, post]
                  only: [getPetById, "GET /pets/{petId}"]
                """, "ours.yaml");

        assertThat(plan.strategies()).hasSize(2);
        assertThat(plan.strategies().get(0).name()).isEqualTo("nominal");
        assertThat(plan.strategies().get(0).share()).isEqualTo(70);
        assertThat(plan.strategies().get(0).sources()).containsExactly(
                new Campaign.Entry.Single(new Campaign.Source.Builtin(Campaign.Builtin.ENUM)),
                new Campaign.Entry.Single(new Campaign.Source.EveryListGiven()),
                new Campaign.Entry.Group(List.of(
                        new Campaign.Share(
                                new Campaign.Source.Builtin(Campaign.Builtin.EXAMPLE), 60),
                        new Campaign.Share(
                                new Campaign.Source.Builtin(Campaign.Builtin.RANDOM), 40))));
        assertThat(plan.strategies().get(1).pushesAtTheApi())
                .describedAs("a strategy of kind fuzzing pushes at the API")
                .isTrue();
        assertThat(plan.strategies().get(1).sources())
                .describedAs("RESTest's own list of values to push with comes with the kind, "
                        + "before what the strategy names")
                .containsExactly(
                        new Campaign.Entry.Single(new Campaign.Source.OneList("fuzzing")),
                        new Campaign.Entry.Single(
                                new Campaign.Source.Builtin(Campaign.Builtin.RANDOM)));
        assertThat(plan.operations().methods())
                .describedAs("a document writes 'get' and a person writes 'GET'")
                .containsExactlyInAnyOrder(HttpMethod.GET, HttpMethod.POST);
        assertThat(plan.operations().only())
                .containsExactly("getPetById", "GET /pets/{petId}");
    }

    @Test
    void a_campaign_that_names_no_operations_narrows_nothing() {
        assertThat(read("- source: random").operations().narrowsAnything()).isFalse();
    }

    @Test
    void each_kind_of_strategy_is_read_as_what_it_does() {
        Campaign plan = CampaignDocument.read("""
                version: 2
                strategies:
                  - name: ordinary
                    share: 40
                    kind: nominal
                    sources: [{source: random}]
                  - name: pushing
                    share: 10
                    kind: fuzzing
                    sources: [{source: random}]
                  - name: changes
                    share: 30
                    kind: mutation
                    sources: [{source: enum}, {source: random}]
                  - name: series
                    share: 20
                    kind: sequences
                    sources: [{source: random}]
                """, "ours.yaml");

        assertThat(plan.strategies()).extracting(Campaign.PlannedStrategy::pushesAtTheApi)
                .containsExactly(false, true, false, false);
        assertThat(plan.strategies()).extracting(Campaign.PlannedStrategy::mutatesAccepted)
                .containsExactly(false, false, true, false);
        assertThat(plan.strategies()).extracting(Campaign.PlannedStrategy::sendsSequences)
                .containsExactly(false, false, false, true);
        assertThat(plan.strategies().get(2).sources())
                .describedAs("what it builds from when there is nothing accepted to change")
                .hasSize(2);
    }

    @Test
    void a_weighted_group_is_asked_in_one_order_whatever_order_the_file_writes() {
        Campaign written = read("""
                - weighted:
                    dictionary: {zoo: 10, pet-clinic: 15}
                    enum: 5
                    default: 5
                    dictionaries: 25
                    example: 15
                    random: 25""");
        Campaign reordered = read("""
                - weighted:
                    random: 25
                    example: 15
                    dictionaries: 25
                    default: 5
                    enum: 5
                    dictionary: {pet-clinic: 15, zoo: 10}""");

        assertThat(written.strategies().get(0).sources()).containsExactly(
                new Campaign.Entry.Group(List.of(
                        new Campaign.Share(
                                new Campaign.Source.Builtin(Campaign.Builtin.EXAMPLE), 15),
                        new Campaign.Share(
                                new Campaign.Source.Builtin(Campaign.Builtin.RANDOM), 25),
                        new Campaign.Share(new Campaign.Source.EveryListGiven(), 25),
                        new Campaign.Share(
                                new Campaign.Source.Builtin(Campaign.Builtin.DEFAULT), 5),
                        new Campaign.Share(
                                new Campaign.Source.Builtin(Campaign.Builtin.ENUM), 5),
                        new Campaign.Share(new Campaign.Source.OneList("pet-clinic"), 15),
                        new Campaign.Share(new Campaign.Source.OneList("zoo"), 10))));
        assertThat(reordered)
                .describedAs("a tool that sorts the keys of a map does not change what is drawn")
                .isEqualTo(written);
    }

    @Test
    void every_builtin_source_has_its_word_and_every_word_names_one() {
        assertThat(CampaignDocument.sourceWords())
                .describedAs("a source added to RESTest and forgotten here would be read as "
                        + "'source: <word>' and refused inside a group")
                .containsExactlyInAnyOrderElementsOf(java.util.stream.Stream.concat(
                        java.util.Arrays.stream(Campaign.Builtin.values())
                                .map(Campaign.Builtin::inAPlan),
                        java.util.stream.Stream.of("dictionaries")).toList());
    }

    @Test
    void a_dictionary_named_example_is_a_dictionary_not_the_examples_of_the_document() {
        Campaign plan = read("""
                - dictionary: example
                - source: example""");

        assertThat(plan.strategies().get(0).sources())
                .describedAs("saying which kind a name is, rather than keeping a list of reserved "
                        + "words, is what stops a file name shadowing one of RESTest's own sources")
                .containsExactly(
                        new Campaign.Entry.Single(new Campaign.Source.OneList("example")),
                        new Campaign.Entry.Single(
                                new Campaign.Source.Builtin(Campaign.Builtin.EXAMPLE)));
    }

    @Nested
    class Refusals {

        @Test
        void another_version_is_refused_with_the_version_read_and_a_way_forward() {
            for (int version : List.of(1, 9)) {
                assertThatThrownBy(() -> CampaignDocument.read("""
                        version: %d
                        strategies:
                          - name: nominal
                            share: 100
                            sources:
                              - source: random
                        """.formatted(version), "ours.yaml"))
                        .isInstanceOf(JsonException.class)
                        .hasMessageContaining("written in version " + version)
                        .hasMessageContaining("reads version 2")
                        .hasMessageContaining("'restest run --print-campaign' prints a plan it "
                                + "reads");
            }
        }

        @Test
        void a_kind_that_is_not_one_of_the_four_is_refused() {
            assertThatThrownBy(() -> plan("mutate", "- source: random"))
                    .isInstanceOf(JsonException.class)
                    .hasMessageContaining("is of kind 'mutate'")
                    .hasMessageContaining("nominal, fuzzing, mutation, sequences");
        }

        @Test
        void a_strategy_with_no_sources_is_refused_whatever_its_kind() {
            for (String kind : List.of("nominal", "fuzzing", "mutation", "sequences")) {
                assertThatThrownBy(() -> CampaignDocument.read("""
                        version: 2
                        strategies:
                          - name: alone
                            share: 100
                            kind: %s
                            sources: []
                        """.formatted(kind), "ours.yaml"))
                        .describedAs(kind)
                        .isInstanceOf(JsonException.class)
                        .hasMessageContaining("has no sources")
                        .hasMessageContaining("needs at least one");
            }
            assertThatThrownBy(() -> CampaignDocument.read("""
                    version: 2
                    strategies:
                      - name: mutation
                        share: 100
                        kind: mutation
                    """, "ours.yaml"))
                    .isInstanceOf(JsonException.class)
                    .hasMessageContaining("no 'sources'");
        }

        @Test
        void a_source_restest_does_not_have_is_refused_with_the_ones_it_has() {
            assertThatThrownBy(() -> read("- source: observations"))
                    .isInstanceOf(JsonException.class)
                    .hasMessageContaining("'observations' is not one of RESTest's own sources")
                    .hasMessageContaining("example, random, observed, dictionaries, default, enum")
                    .describedAs("somebody meaning a list of their own is told which word to use")
                    .hasMessageContaining("'dictionary'");
        }

        @Test
        void fuzzing_named_as_a_source_in_any_way_is_refused_and_pointed_at_its_kind() {
            for (String written : List.of("- source: fuzzing", "- dictionary: fuzzing",
                    "- weighted: {fuzzing: 50, random: 50}",
                    "- weighted: {dictionary: {fuzzing: 50}, random: 50}")) {
                assertThatThrownBy(() -> read(written))
                        .describedAs(written)
                        .isInstanceOf(JsonException.class)
                        .hasMessageContaining("'fuzzing' is RESTest's own list of values to push "
                                + "with, which a strategy of kind fuzzing asks before its own "
                                + "sources");
            }
        }

        @Test
        void dictionary_and_dictionaries_are_each_suggested_for_the_other() {
            assertThatThrownBy(() -> read("- source: dictionary"))
                    .isInstanceOf(JsonException.class)
                    .hasMessageContaining("for every dictionary handed over, write 'dictionaries'");
            assertThatThrownBy(() -> read("- weighted: {dictionary: 40, random: 60}"))
                    .isInstanceOf(JsonException.class)
                    .hasMessageContaining("as dictionary: {pet-clinic: 40}")
                    .hasMessageContaining("write dictionaries: 40");
        }

        @Test
        void a_source_that_names_nothing_is_refused() {
            assertThatThrownBy(() -> read("- {}"))
                    .isInstanceOf(JsonException.class)
                    .hasMessageContaining("says where its values come from")
                    .describedAs("all three ways of naming one, since the reader cannot guess "
                            + "which was meant")
                    .hasMessageContaining("'source'")
                    .hasMessageContaining("'dictionary'")
                    .hasMessageContaining("'weighted'");
        }

        @Test
        void a_weight_outside_a_group_is_refused_with_how_to_write_one() {
            assertThatThrownBy(() -> read("""
                    - source: random
                      weight: 50"""))
                    .isInstanceOf(JsonException.class)
                    .hasMessageContaining("a weight only goes inside a 'weighted' group")
                    .hasMessageContaining("weighted: {example: 50, random: 50}");
            assertThatThrownBy(() -> read("- dictionary: {pet-clinic: 40}"))
                    .isInstanceOf(JsonException.class)
                    .hasMessageContaining("weights only go inside a 'weighted' group")
                    .hasMessageContaining("dictionary: <its name>");
        }

        @Test
        void a_group_naming_neither_a_source_nor_dictionary_is_refused() {
            assertThatThrownBy(() -> read("- weighted: {exmaple: 50, random: 50}"))
                    .isInstanceOf(JsonException.class)
                    .hasMessageContaining("names 'exmaple': 'exmaple' is not one of RESTest's own "
                            + "sources")
                    .hasMessageContaining("your dictionaries go under 'dictionary'");
        }

        @Test
        void a_weight_that_is_not_a_whole_number_from_1_to_100_is_refused() {
            assertThatThrownBy(() -> read("- weighted: {example: 0, random: 100}"))
                    .isInstanceOf(JsonException.class)
                    .hasMessageContaining("'example' in a 'weighted' group of the strategy called "
                            + "'nominal' is 0")
                    .hasMessageContaining("a whole number from 1 to 100")
                    .hasMessageContaining("left out instead");
            assertThatThrownBy(() -> read("- weighted: {example: 101, random: 1}"))
                    .isInstanceOf(JsonException.class)
                    .hasMessageContaining("is 101")
                    .hasMessageContaining("a whole number from 1 to 100");
            assertThatThrownBy(() -> read("- weighted: {example: 50.5, random: 49.5}"))
                    .isInstanceOf(JsonException.class)
                    .hasMessageContaining("whole number");
        }

        @Test
        void a_group_of_one_source_is_refused_with_that_source_to_write_alone_and_so_is_an_empty_one() {
            assertThatThrownBy(() -> read("- weighted: {example: 100}"))
                    .isInstanceOf(JsonException.class)
                    .hasMessageContaining("has one source in it")
                    .hasMessageContaining("as source: example");
            assertThatThrownBy(() -> read("- weighted: {dictionary: {pet-clinic: 100}}"))
                    .isInstanceOf(JsonException.class)
                    .hasMessageContaining("as dictionary: pet-clinic");
            assertThatThrownBy(() -> read("- weighted: {}"))
                    .isInstanceOf(JsonException.class)
                    .hasMessageContaining("names no source");
        }

        @ParameterizedTest
        @MethodSource("campaignsRefusedForAFaultWithItsWayOut")
        void a_strategy_with_no_kind_or_a_misspelt_member_is_refused_with_the_fault_and_the_way_out(
                String campaign, String fault, String wayOut) {
            assertThatThrownBy(() -> CampaignDocument.read(campaign, "ours.yaml"))
                    .isInstanceOf(JsonException.class)
                    .hasMessageContaining(fault)
                    .hasMessageContaining(wayOut);
        }

        @ParameterizedTest
        @CsvSource({"'- source: random\n  dictionary: ours', named 2 ways at once",
                "'- weighted: {dictionary: {}, random: 50, example: 50}', and this one names none",
                "'- weighted: {random: 50, random: 50}', could not be read"})
        void a_source_named_twice_a_group_naming_no_dictionary_or_a_repeated_key_is_refused(
                String sources, String inTheRefusal) {
            assertThatThrownBy(() -> read(sources))
                    .isInstanceOf(JsonException.class)
                    .hasMessageContaining(inTheRefusal);
        }

        @ParameterizedTest
        @CsvSource({"'- weighted:\n    - source: example\n      weight: 50\n    - source: random\n"
                + "      weight: 50', is a map from each source to its weight, "
                + "'weighted: {example: 50, random: 50}'",
                "'- weighted: {example: 50, random: 40}', add up to 100, these add up to 90"})
        void a_group_written_as_a_list_or_with_weights_not_adding_up_is_refused_with_how_to_mend_it(
                String sources, String fault, String mend) {
            assertThatThrownBy(() -> read(sources))
                    .isInstanceOf(JsonException.class)
                    .hasMessageContaining(fault)
                    .hasMessageContaining(mend);
        }

        @ParameterizedTest
        @MethodSource("campaignsRefusedForAFault")
        void shares_not_adding_up_an_unknown_method_or_text_that_is_not_yaml_is_refused(String campaign,
                String inTheRefusal) {
            assertThatThrownBy(() -> CampaignDocument.read(campaign, "ours.yaml"))
                    .isInstanceOf(JsonException.class)
                    .hasMessageContaining(inTheRefusal);
        }

        private static Stream<Arguments> campaignsRefusedForAFaultWithItsWayOut() {
            return Stream.of(
                    Arguments.of("""
                            version: 2
                            strategies:
                              - name: nominal
                                share: 100
                                sources:
                                  - source: random
                            """, "the strategy called 'nominal' says no 'kind'",
                            "nominal, fuzzing, mutation, sequences"),
                    Arguments.of("""
                            version: 2
                            strategies:
                              - name: nominal
                                share: 100
                                kind: nominal
                                source:
                                  - source: random
                            """, "does not recognise (source)", "usually a misspelling"));
        }

        private static Stream<Arguments> campaignsRefusedForAFault() {
            return Stream.of(
                    Arguments.of("""
                            version: 2
                            strategies:
                              - name: nominal
                                share: 70
                                kind: nominal
                                sources:
                                  - source: random
                              - name: pushing
                                share: 20
                                kind: fuzzing
                                sources:
                                  - source: random
                            """, "these add up to 90"),
                    Arguments.of("""
                            version: 2
                            strategies:
                              - name: nominal
                                share: 100
                                kind: nominal
                                sources:
                                  - source: random
                            operations:
                              methods: [FETCH]
                            """, "'FETCH' is not an HTTP method"),
                    Arguments.of("strategies: [", "could not be read"));
        }

        private static Campaign plan(String kind, String sources) {
            String indented = sources.lines().map(line -> "      " + line)
                    .collect(java.util.stream.Collectors.joining("\n"));
            return CampaignDocument.read("""
                    version: 2
                    strategies:
                      - name: nominal
                        share: 100
                        kind: %s
                        sources:
                    """.formatted(kind) + indented + "\n", "ours.yaml");
        }
    }

    private static Campaign read(String sources) {
        return Refusals.plan("nominal", sources);
    }
}
