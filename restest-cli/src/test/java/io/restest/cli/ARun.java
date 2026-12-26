package io.restest.cli;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;

import com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder;
import io.restest.core.json.JsonText;
import io.restest.core.json.JsonValue;
import io.restest.core.store.InteractionQuery;
import io.restest.core.store.InteractionStore;
import io.restest.store.SqliteInteractionStore;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

final class ARun {

    static final String STOP_AFTER_REQUESTS = "schedule.stopAfterRequests=true";

    static final String SIXTY_REQUESTS = "schedule.requestsBeforeStopping=60";

    static final String THREE_HUNDRED_REQUESTS = "schedule.requestsBeforeStopping=300";

    static final String FIFTEEN_HUNDRED_REQUESTS = "schedule.requestsBeforeStopping=1500";

    private ARun() {
    }

    static int run(String described, String baseUrl, Path directory, StringWriter screen,
            String... settings) throws IOException {
        Path document = Files.writeString(directory.resolve("openapi.yaml"), described);
        List<String> arguments = new ArrayList<>(List.of("run", document.toString(),
                "--url", baseUrl, "--budget", "30s",
                "--set", STOP_AFTER_REQUESTS, "--set", SIXTY_REQUESTS, "--seed", "1",
                "--out", directory.resolve("out").toString()));
        arguments.addAll(List.of(settings));
        PrintWriter out = new PrintWriter(screen);
        try {
            return Restest.run(arguments.toArray(String[]::new), out, out);
        } finally {
            out.flush();
        }
    }

    static ResponseDefinitionBuilder json(int status, String body) {
        return aResponse().withStatus(status).withHeader("Content-Type", "application/json")
                .withBody(body);
    }

    static ResponseDefinitionBuilder json(String body) {
        return json(200, body);
    }

    static JsonValue.JsonObject report(Path directory) {
        try {
            return (JsonValue.JsonObject) JsonText.read(
                    Files.readString(directory.resolve("report.json")));
        } catch (IOException cannotRead) {
            throw new UncheckedIOException("the report could not be read", cannotRead);
        }
    }

    static String verdictIn(Path directory) {
        return text(report(directory), "verdict");
    }

    static long stored(Path runFile) {
        try (InteractionStore store = SqliteInteractionStore.at(runFile)) {
            return store.count(InteractionQuery.all());
        }
    }

    static long totalIn(JsonValue.JsonObject report, String what) {
        JsonValue.JsonObject totals = (JsonValue.JsonObject) report.member("totals").orElseThrow();
        return ((JsonValue.JsonNumber) totals.member(what).orElseThrow()).value().longValueExact();
    }

    static List<Integer> codesIn(JsonValue.JsonObject report) {
        JsonValue.JsonArray kinds =
                (JsonValue.JsonArray) report.member("faultsByCategory").orElseThrow();
        return kinds.elements().stream()
                .map(kind -> ((JsonValue.JsonObject) kind).member("code").orElseThrow())
                .map(code -> ((JsonValue.JsonNumber) code).value().intValueExact())
                .distinct()
                .toList();
    }

    static List<String> operationsWith(int code, JsonValue.JsonObject report) {
        JsonValue.JsonArray rows =
                (JsonValue.JsonArray) report.member("faultsByOperation").orElseThrow();
        return rows.elements().stream()
                .map(JsonValue.JsonObject.class::cast)
                .filter(row -> ((JsonValue.JsonNumber) row.member("code").orElseThrow()).value()
                        .intValueExact() == code)
                .map(row -> text(row, "operation"))
                .distinct()
                .toList();
    }

    static long repliesOfClass(JsonValue.JsonObject report, String statusClass) {
        JsonValue.JsonObject replies = (JsonValue.JsonObject) report.member("replies").orElseThrow();
        JsonValue.JsonObject byClass = (JsonValue.JsonObject) replies.member("byClass").orElseThrow();
        return byClass.member(statusClass)
                .map(count -> ((JsonValue.JsonNumber) count).value().longValueExact())
                .orElse(0L);
    }

    static List<String> settingsIn(JsonValue.JsonObject report) {
        JsonValue.JsonArray rows = (JsonValue.JsonArray) report.member("settings").orElseThrow();
        return rows.elements().stream()
                .map(JsonValue.JsonObject.class::cast)
                .map(row -> text(row, "key") + " " + text(row, "value") + " "
                        + text(row, "source"))
                .toList();
    }

    static JsonValue.JsonObject object(JsonValue.JsonObject object, String member) {
        return (JsonValue.JsonObject) object.member(member).orElseThrow();
    }

    static String text(JsonValue.JsonObject row, String member) {
        return ((JsonValue.JsonString) row.member(member).orElseThrow()).value();
    }
}
