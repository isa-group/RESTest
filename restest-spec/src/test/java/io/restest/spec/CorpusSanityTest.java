package io.restest.spec;

import static org.assertj.core.api.Assertions.assertThat;

import io.restest.core.model.ApiModel;
import io.restest.core.model.SpecificationIssue;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

class CorpusSanityTest {

    private static final Pattern VERSION_KEY =
            Pattern.compile("[\"']?(openapi|swagger)[\"']?\\s*:\\s*[\"']?([0-9][\\w.]*)");

    @Test
    void every_document_of_the_corpus_declares_an_openapi_or_swagger_version() throws IOException {
        for (Path file : specificationFiles()) {
            String content = Files.readString(file, StandardCharsets.UTF_8);
            assertThat(VERSION_KEY.matcher(content).find())
                    .describedAs("%s should declare an 'openapi' or 'swagger' version key", file)
                    .isTrue();
        }
    }

    @Test
    void only_the_unsupported_version_fixture_declares_3_2() throws IOException {
        List<Path> declaring32 = specificationFiles().stream()
                .filter(file -> {
                    String content = readQuietly(file);
                    var matcher = VERSION_KEY.matcher(content);
                    return matcher.find() && matcher.group(2).startsWith("3.2");
                })
                .toList();

        assertThat(declaring32)
                .describedAs("only fixtures/unsupported-version/ should declare OAS 3.2 "
                        + "(ADR-0007: the corpus has no real 3.2 documents)")
                .hasSize(1)
                .allSatisfy(file -> assertThat(file.toString()).contains("unsupported-version"));
    }

    @Test
    void the_malformed_fixture_references_a_schema_never_defined() throws IOException {
        Path malformed = specificationsRoot().resolve("fixtures/malformed/openapi.yaml");
        String content = Files.readString(malformed, StandardCharsets.UTF_8);

        assertThat(content)
                .describedAs("the fixture should still reference the undefined schema by name")
                .contains("$ref: \"#/components/schemas/Gadget\"");
        assertThat(content)
                .describedAs("Gadget must stay undefined, or this is no longer a dangling reference")
                .doesNotContain("Gadget:");
    }

    @Test
    void every_document_reads_with_located_issues_and_every_real_one_has_operations() throws IOException {
        SwaggerSpecificationParser parser = new SwaggerSpecificationParser();

        for (Path file : specificationFiles()) {
            ApiModel api = parser.parse(file.toString());

            assertThat(api.issues())
                    .describedAs("issues reported for %s", file)
                    .allSatisfy(issue -> {
                        assertThat(issue.location()).isNotBlank();
                        assertThat(issue.message()).isNotBlank();
                        assertThat(issue.effect()).isNotNull();
                        if (issue.effect() != SpecificationIssue.Effect.DOCUMENT) {
                            assertThat(issue.operation()).isPresent();
                        }
                    });

            if (isAFixture(file)) {
                // The fixtures are deliberately broken, and two of them yield nothing on purpose.
                continue;
            }
            assertThat(api.operations())
                    .describedAs("%s is a real published specification, so it must yield something "
                            + "to test; yielding nothing means the whole document was lost", file)
                    .isNotEmpty();
        }
    }

    @Test
    void the_two_documents_that_combine_shapes_read_whole_with_no_issue() {
        SwaggerSpecificationParser parser = new SwaggerSpecificationParser();

        // 65 of their 85 operations were once reported as carrying a shape RESTest could not fully
        // read.
        assertThat(parser.parse("specifications/restleague-2027/kafka-rest-proxy/openapi.yaml"))
                .satisfies(api -> {
                    assertThat(api.operations()).hasSize(50);
                    assertThat(api.issues()).isEmpty();
                });
        assertThat(parser.parse("specifications/restleague-2027/pet-clinic/openapi.yaml"))
                .satisfies(api -> {
                    assertThat(api.operations()).hasSize(35);
                    assertThat(api.issues()).isEmpty();
                });
    }

    private static boolean isAFixture(Path file) {
        return file.startsWith(specificationsRoot().resolve("fixtures"));
    }

    private static List<Path> specificationFiles() throws IOException {
        try (Stream<Path> tree = Files.walk(specificationsRoot())) {
            return tree.filter(Files::isRegularFile)
                    .filter(file -> !file.getFileName().toString().equals("README.md"))
                    .toList();
        }
    }

    private static Path specificationsRoot() {
        URL resource = CorpusSanityTest.class.getClassLoader().getResource("specifications");
        assertThat(resource).describedAs("the specifications/ test resource directory").isNotNull();
        try {
            return Paths.get(resource.toURI());
        } catch (URISyntaxException e) {
            throw new IllegalStateException("Could not resolve specifications/ on the classpath", e);
        }
    }

    private static String readQuietly(Path file) {
        try {
            return Files.readString(file, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
