package io.restest.gen;

import static org.assertj.core.api.Assertions.assertThat;

import io.restest.core.model.ApiModel;
import io.restest.core.model.Operation;
import io.restest.core.model.OperationId;
import io.restest.core.model.RequestBodyModel;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class RequestBodiesAcrossTheCorpusTest {

    private static final List<String> CANNOT_BE_WRITTEN = List.of(
            "GitHub markdown/render-raw -> [text/plain, text/x-markdown]",
            "Petstore uploadFile -> [multipart/form-data]");

    @Test
    @DisplayName("every body in the corpus can be written, bar the two that are named")
    void the_bodies_that_cannot_be_written_are_the_two_measured() {
        List<String> refused = new ArrayList<>();
        for (Path document : corpus()) {
            for (Operation operation : parse(document).operations()) {
                RequestBodyModel body = operation.requestBody().orElse(null);
                if (body != null && RequestBuilder.mediaTypeToSend(body).isEmpty()) {
                    refused.add(document.getParent().getFileName() + " " + operation.id().value()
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
    @DisplayName("not one operation in the corpus is turned away for want of a request body")
    void a_body_is_no_longer_a_reason_to_skip_an_operation() {
        Map<String, String> turnedAway = new LinkedHashMap<>();
        for (Path document : corpus()) {
            ApiModel model = parse(document);
            RandomTestCaseGenerator generator = new RandomTestCaseGenerator(model, 20260918L);
            for (Map.Entry<OperationId, String> refused
                    : generator.untestableOperations().entrySet()) {
                if (refused.getValue().contains("request body")) {
                    turnedAway.put(document.getParent().getFileName() + " "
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

    private static ApiModel parse(Path document) {
        return TheCorpus.parse(document);
    }

    private static List<Path> corpus() {
        try (Stream<Path> tree = Files.walk(specifications())) {
            return tree.filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString()
                            .matches("openapi\\.(yaml|yml|json)"))
                    .filter(path -> !path.toString().contains("fixtures"))
                    .sorted()
                    .toList();
        } catch (IOException unreadable) {
            throw new UncheckedIOException(unreadable);
        }
    }

    private static Path specifications() {
        return repositoryRoot().resolve("restest-spec/src/test/resources/specifications");
    }

    private static Path repositoryRoot() {
        Path candidate = Path.of("").toAbsolutePath();
        while (candidate != null) {
            if (Files.isRegularFile(candidate.resolve("pom.xml"))
                    && Files.isDirectory(candidate.resolve("restest-spec"))) {
                return candidate;
            }
            candidate = candidate.getParent();
        }
        throw new IllegalStateException("Could not find the checkout above "
                + Path.of("").toAbsolutePath() + ", and the corpus lives in it");
    }
}
