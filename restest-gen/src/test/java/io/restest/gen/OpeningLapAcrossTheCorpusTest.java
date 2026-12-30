package io.restest.gen;

import static org.assertj.core.api.Assertions.assertThat;

import io.restest.core.execution.TestCase;
import io.restest.core.model.ApiModel;
import io.restest.core.model.Operation;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class OpeningLapAcrossTheCorpusTest {

    @Test
    @DisplayName("in every document, the request each operation is most likely to accept can be "
            + "built and put together into something that could be sent")
    void every_likeliest_request_can_be_sent() {
        List<String> couldNotBeBuilt = new ArrayList<>();
        List<String> couldNotBeSent = new ArrayList<>();
        for (TheCorpus.Document document : TheCorpus.documents()) {
            ApiModel model = document.model();
            RandomTestCaseGenerator generator = new RandomTestCaseGenerator(model, 20260923L);
            for (Operation operation : generator.testableOperations()) {
                Optional<TestCase> likeliest = generator.likeliestRequest(operation);
                String where = document.api() + " " + operation.id().value();
                if (likeliest.isEmpty()) {
                    couldNotBeBuilt.add(where);
                    continue;
                }
                try {
                    RequestBuilder.build(operation, likeliest.get(), "http://localhost:8080");
                } catch (IllegalArgumentException cannotBeSent) {
                    couldNotBeSent.add(where + ": " + cannotBeSent.getMessage());
                }
            }
        }

        assertThat(couldNotBeBuilt).isEmpty();
        assertThat(couldNotBeSent).isEmpty();
    }

    @Test
    @DisplayName("and it carries every parameter the API requires and none it does not")
    void the_likeliest_request_carries_exactly_what_is_required() {
        for (TheCorpus.Document document : TheCorpus.documents()) {
            ApiModel model = document.model();
            RandomTestCaseGenerator generator = new RandomTestCaseGenerator(model, 20260923L);
            for (Operation operation : generator.testableOperations()) {
                TestCase likeliest = generator.likeliestRequest(operation).orElseThrow();
                List<String> sent = likeliest.parameterValues().stream()
                        .map(value -> value.location() + " " + value.name()).toList();
                List<String> required = operation.parameters().stream()
                        .filter(parameter -> parameter.required())
                        .map(parameter -> parameter.location() + " " + parameter.name()).toList();

                assertThat(sent)
                        .describedAs("%s %s", document.api(), operation.id())
                        .containsExactlyInAnyOrderElementsOf(required);
                if (operation.requestBody().isPresent()
                        && RequestBuilder.mediaTypeToSend(operation.requestBody().get())
                                .isPresent()) {
                    assertThat(likeliest.body())
                            .describedAs("%s %s declares a body it can be sent",
                                    document.api(), operation.id())
                            .isPresent();
                }
            }
        }
    }
}
