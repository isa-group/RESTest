package io.restest.gen;

import static org.assertj.core.api.Assertions.assertThat;

import io.restest.core.model.ApiModel;
import io.restest.core.model.Operation;
import io.restest.core.model.OperationId;
import io.restest.core.model.RequestBodyModel;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class RequestBodiesAcrossTheCorpusTest {

    private static final List<String> CANNOT_BE_WRITTEN = List.of(
            "GitHub markdown/render-raw -> [text/plain, text/x-markdown]",
            "Petstore uploadFile -> [multipart/form-data]");

    @Test
    void every_body_in_the_corpus_can_be_written_but_the_two_named() {
        List<String> refused = new ArrayList<>();
        for (TheCorpus.Document document : TheCorpus.documents()) {
            for (Operation operation : document.model().operations()) {
                RequestBodyModel body = operation.requestBody().orElse(null);
                if (body != null && RequestBuilder.mediaTypeToSend(body).isEmpty()) {
                    refused.add(document.api() + " " + operation.id().value()
                            + " -> " + body.mediaTypes());
                }
            }
        }

        assertThat(refused)
                .describedAs("a body offered only as something this cannot write is named here, "
                        + "and XML is not among them: no operation in the corpus offers XML "
                        + "without offering JSON beside it")
                .containsExactlyInAnyOrderElementsOf(CANNOT_BE_WRITTEN);
    }

    @Test
    void no_operation_in_the_corpus_is_untestable_for_its_request_body() {
        Map<String, String> turnedAway = new LinkedHashMap<>();
        for (TheCorpus.Document document : TheCorpus.documents()) {
            ApiModel model = document.model();
            RandomTestCaseGenerator generator = new RandomTestCaseGenerator(model, 20260918L);
            for (Map.Entry<OperationId, String> refused
                    : generator.untestableOperations().entrySet()) {
                if (refused.getValue().contains("request body")) {
                    turnedAway.put(document.api() + " "
                            + refused.getKey().value(), refused.getValue());
                }
            }
        }

        assertThat(turnedAway)
                .describedAs("103 operations used to be turned away for this reason. Even the two "
                        + "bodies that cannot be written cost nothing, because both documents say "
                        + "that body may be left out - so those operations are tested without one, "
                        + "which is a request their own authors called legitimate")
                .isEmpty();
    }
}
