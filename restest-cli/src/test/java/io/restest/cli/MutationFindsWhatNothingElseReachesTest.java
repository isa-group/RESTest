package io.restest.cli;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.absent;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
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

class MutationFindsWhatNothingElseReachesTest {

    private static final String SPECIFICATION = """
            openapi: 3.0.3
            info: {title: Careless orders, version: "1.0"}
            paths:
              /orders:
                get:
                  operationId: listOrders
                  parameters:
                    - name: customer
                      in: query
                      required: true
                      schema: {type: string}
                  responses:
                    "200": {description: the customer's orders}
            """;

    private static final int ANSWERS_IN = 20;

    private static WireMockServer api;

    @BeforeAll
    static void start() {
        api = new WireMockServer(options().dynamicPort());
        api.start();
        api.stubFor(get(urlPathEqualTo("/orders")).atPriority(5)
                .willReturn(aResponse().withStatus(200).withFixedDelay(ANSWERS_IN)
                        .withHeader("Content-Type", "application/json").withBody("[]")));
        // The customer read without checking it was sent.
        api.stubFor(get(urlPathEqualTo("/orders")).atPriority(1)
                .withQueryParam("customer", absent())
                .willReturn(aResponse().withStatus(500).withFixedDelay(ANSWERS_IN)
                        .withHeader("Content-Type", "text/plain")
                        .withBody("java.lang.NullPointerException: customer")));
    }

    @AfterAll
    static void stop() {
        if (api != null) {
            api.stop();
        }
    }

    @Test
    @DisplayName("a server error only a missing required value reaches is found by changing an "
            + "accepted request, and missed with the changes switched off")
    void changing_an_accepted_request_is_what_finds_it(@TempDir Path directory)
            throws IOException {
        Path document = Files.writeString(directory.resolve("openapi.yaml"), SPECIFICATION);

        String withChanges = run(directory.resolve("with"), document);
        String withoutThem = run(directory.resolve("without"), document,
                "--set", "mutation.violations=false");

        assertThat(withChanges)
                .describedAs("the customer left out of a request the API accepted is what makes "
                        + "this API fail")
                .contains("answered 500")
                .contains("changed one thing in a request the API had accepted");
        assertThat(withoutThem)
                .describedAs("every other request carries a customer, awkward or not, and a "
                        + "customer is all this API needs")
                .doesNotContain("answered 500")
                .doesNotContain("changed one thing");
    }

    private static String run(Path out, Path document, String... extra) {
        List<String> arguments = new ArrayList<>(List.of(
                "run", document.toString(),
                "--url", api.baseUrl(),
                "--budget", "30s", "--set", STOP_AFTER_REQUESTS, "--set", FIFTEEN_HUNDRED_REQUESTS,
                "--seed", "20260927",
                "--out", out.toString()));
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
