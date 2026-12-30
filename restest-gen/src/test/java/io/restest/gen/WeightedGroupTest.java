package io.restest.gen;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.restest.core.gen.GeneratedValue;
import io.restest.core.gen.ValueProvider;
import io.restest.core.gen.ValueRequest;
import io.restest.core.json.JsonValue;
import io.restest.core.model.OperationId;
import io.restest.core.model.ParameterLocation;
import io.restest.core.schema.StringSchema;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.SplittableRandom;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

class WeightedGroupTest {

    private static final ValueRequest ASKING = ValueRequest.of(OperationId.of("getPet"), "name",
            ParameterLocation.QUERY, StringSchema.of());

    @Test
    void the_weights_decide_how_often_each_is_chosen() {
        WeightedGroup group = new WeightedGroup(List.of(
                new WeightedGroup.Weighted(always("often"), 80),
                new WeightedGroup.Weighted(always("seldom"), 20)),
                new SplittableRandom(4242L));

        Map<String, Long> counted = drawn(group, 4000);

        assertThat(counted.get("often")).isBetween(3000L, 3400L);
        assertThat(counted.get("seldom")).isBetween(600L, 1000L);
    }

    @Test
    void a_source_with_nothing_to_offer_gives_its_share_to_the_others() {
        WeightedGroup group = new WeightedGroup(List.of(
                new WeightedGroup.Weighted(silent(), 90),
                new WeightedGroup.Weighted(always("the only one talking"), 10)),
                new SplittableRandom(4242L));

        Map<String, Long> counted = drawn(group, 200);

        assertThat(counted)
                .describedAs("a plan naming a list nobody handed over, or the API's own replies "
                        + "before the API has answered anything, still behaves sensibly")
                .containsOnlyKeys("the only one talking");
        assertThat(counted.get("the only one talking")).isEqualTo(200L);
    }

    @Test
    void a_group_whose_sources_offer_nothing_offers_nothing() {
        WeightedGroup group = new WeightedGroup(List.of(
                new WeightedGroup.Weighted(silent(), 50),
                new WeightedGroup.Weighted(silent(), 50)),
                new SplittableRandom(4242L));

        assertThat(group.offer(ASKING)).isEmpty();
    }

    @Test
    void a_source_that_throws_counts_as_offering_nothing() {
        WeightedGroup group = new WeightedGroup(List.of(
                new WeightedGroup.Weighted(broken(), 90),
                new WeightedGroup.Weighted(always("still here"), 10)),
                new SplittableRandom(4242L));

        assertThat(group.offer(ASKING).orElseThrow().value())
                .describedAs("sources are what somebody else is invited to write, and one of them "
                        + "throwing must not end a run that was otherwise going fine")
                .isEqualTo(JsonValue.of("still here"));
    }

    @Test
    void an_empty_group_and_a_weight_of_zero_are_refused() {
        assertThatThrownBy(() -> new WeightedGroup(List.of(), new SplittableRandom(1L)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("nothing in it");
        assertThatThrownBy(() -> new WeightedGroup.Weighted(always("x"), 0))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("would never be chosen");
    }

    @Test
    void a_group_is_named_after_the_sources_it_chooses_among() {
        WeightedGroup group = new WeightedGroup(List.of(
                new WeightedGroup.Weighted(always("a"), 50),
                new WeightedGroup.Weighted(always("b"), 50)),
                new SplittableRandom(1L));

        assertThat(group.name()).isEqualTo("a or b");
    }

    private static Map<String, Long> drawn(WeightedGroup group, int times) {
        return java.util.stream.IntStream.range(0, times)
                .mapToObj(at -> group.offer(ASKING).orElseThrow().value())
                .map(value -> ((JsonValue.JsonString) value).value())
                .collect(Collectors.groupingBy(value -> value, Collectors.counting()));
    }

    private static ValueProvider always(String value) {
        return new ValueProvider() {
            @Override
            public Optional<GeneratedValue> offer(ValueRequest request) {
                return Optional.of(GeneratedValue.generatedBy(JsonValue.of(value), value));
            }

            @Override
            public String name() {
                return value;
            }
        };
    }

    private static ValueProvider silent() {
        return request -> Optional.empty();
    }

    private static ValueProvider broken() {
        return request -> {
            throw new IllegalStateException("a source with a bug in it");
        };
    }
}
