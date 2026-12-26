package io.restest.gen;

import static org.assertj.core.api.Assertions.assertThat;

import io.restest.core.model.ApiModel;
import io.restest.core.model.HttpMethod;
import io.restest.core.model.Operation;
import io.restest.core.model.Parameter;
import io.restest.core.model.ParameterLocation;
import io.restest.core.schema.ChoiceSchema;
import io.restest.core.schema.NumberKind;
import io.restest.core.schema.NumberSchema;
import io.restest.core.schema.StringSchema;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class FuzzingFallbackTest {

    private static final Operation GET_PET = Operation.of(HttpMethod.GET, "/pets/{petId}",
            List.of(Parameter.of("petId", ParameterLocation.PATH, true,
                    ChoiceSchema.of(List.of(
                            NumberSchema.of(NumberKind.INTEGER), StringSchema.of())))));

    @Test
    @DisplayName("the shipped list of awkward values has nothing it could send for a parameter "
            + "that may be a number or a name, in a path")
    void the_list_of_awkward_values_cannot_answer_here() {
        Dictionary pushing = Dictionaries.fuzzing().orElseThrow();

        List<io.restest.core.json.JsonValue> offered = pushing.valuesFor(
                io.restest.core.gen.ValueRequest.of(GET_PET.id(), "petId",
                        ParameterLocation.PATH, GET_PET.parameters().get(0).schema()));

        assertThat(offered.stream()
                .filter(value -> RequestBuilder.canBeSentFrom(value, ParameterLocation.PATH))
                .toList())
                .describedAs("its one catch-all value is null, and a null written into a path "
                        + "closes the gap instead of filling it")
                .isEmpty();
    }

    @Test
    @DisplayName("so the strategy that pushes still sends something, because invention follows "
            + "the list rather than standing beside it")
    void invention_after_the_list_keeps_the_operation_under_test() {
        ApiModel pets = ApiModel.of("Pets", "1.0", List.of(GET_PET));
        RandomTestCaseGenerator pushing = new RandomTestCaseGenerator(pets, 4242L,
                List.of(Dictionaries.fuzzing().orElseThrow()),
                Plans.onlyPushing());

        for (int draw = 0; draw < 50; draw++) {
            assertThat(pushing.generate(GET_PET))
                    .describedAs("take the invention away and this is empty every time, and the "
                            + "operation sends nothing for the whole run while still being "
                            + "counted among those under test")
                    .isPresent();
        }
    }
}
