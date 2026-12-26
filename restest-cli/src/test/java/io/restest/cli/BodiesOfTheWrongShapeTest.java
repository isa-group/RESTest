package io.restest.cli;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.absent;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static io.restest.cli.ARun.FIFTEEN_HUNDRED_REQUESTS;
import static io.restest.cli.ARun.STOP_AFTER_REQUESTS;
import static org.assertj.core.api.Assertions.assertThat;

import com.github.tomakehurst.wiremock.WireMockServer;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BodiesOfTheWrongShapeTest {

    private static final String SPECIFICATION = """
            openapi: 3.0.3
            info: {title: Careless notes, version: "1.0"}
            paths:
              /notes:
                post:
                  operationId: addNote
                  requestBody:
                    required: true
                    content:
                      application/json:
                        schema:
                          type: object
                          required: [text]
                          properties:
                            text: {type: string}
                  responses:
                    "201": {description: the stored note}
            """;

    private static final int ANSWERS_IN = 20;

    private static final List<String> THE_OTHER_CHANGES = List.of("dropRequired", "wrongLocation",
            "wrongType", "outsideABound", "breakAnEnumeration", "breakAPattern", "sendNull",
            "sendEmpty", "oversize", "wrongRoot", "notJson", "wrongContentType", "beyondItsWidth");

    private static WireMockServer api;

    @BeforeAll
    static void start() {
        api = new WireMockServer(options().dynamicPort());
        api.start();
        api.stubFor(post(urlPathEqualTo("/notes")).atPriority(5)
                .willReturn(aResponse().withStatus(201).withFixedDelay(ANSWERS_IN)
                        .withHeader("Content-Type", "application/json").withBody("{\"id\":1}")));
        // The body read without checking there was one.
        api.stubFor(post(urlPathEqualTo("/notes")).atPriority(1)
                .withRequestBody(absent())
                .willReturn(aResponse().withStatus(500).withFixedDelay(ANSWERS_IN)
                        .withHeader("Content-Type", "text/plain")
                        .withBody("java.io.EOFException: the note ended before it began")));
    }

    @AfterAll
    static void stop() {
        if (api != null) {
            api.stop();
        }
    }

    @Test
    @DisplayName("a server error only a body of no bytes reaches is found by breaking an accepted "
            + "body as a whole, and missed with that change switched off")
    void breaking_the_body_as_a_whole_is_what_finds_it(@TempDir Path directory)
            throws IOException {
        Path document = Files.writeString(directory.resolve("openapi.yaml"), SPECIFICATION);

        String withChanges = run(directory.resolve("with"), document);

        String without = run(directory.resolve("without"), document,
                "--set", "mutation.emptyBody=false");

        assertThat(withChanges)
                .describedAs("a body with nothing in it is what makes this API fail")
                .contains("answered 500")
                .contains("changed one thing in a request the API had accepted");
        assertThat(without)
                .describedAs("every other request sends a body with something in it, and "
                        + "something is all this API needs")
                .doesNotContain("answered 500");
    }

    private static String run(Path out, Path document, String... extra) {
        List<String> arguments = new ArrayList<>(List.of(
                "run", document.toString(),
                "--url", api.baseUrl(),
                "--budget", "30s", "--set", STOP_AFTER_REQUESTS, "--set", FIFTEEN_HUNDRED_REQUESTS,
                "--seed", "20260928",
                "--out", out.toString()));
        for (String other : THE_OTHER_CHANGES) {
            arguments.addAll(List.of("--set", "mutation." + other + "=false"));
        }
        arguments.addAll(List.of(extra));
        StringWriter screen = new StringWriter();
        int answer;
        try (PrintWriter writer = new PrintWriter(screen, true)) {
            answer = Restest.run(arguments.toArray(new String[0]), writer, writer);
        }
        // A run that broke answers rather than throws, and would pass every "does not contain".
        assertThat(answer).describedAs("the run finished: %s", screen).isIn(0, 1);
        return screen.toString();
    }
}
