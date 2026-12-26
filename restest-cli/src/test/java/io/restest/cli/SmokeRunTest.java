package io.restest.cli;

import static io.restest.cli.ARun.stored;
import static io.restest.cli.ARun.totalIn;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;

import io.restest.core.json.JsonText;
import io.restest.core.json.JsonValue;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.DockerImageName;

@Tag("smoke")
class SmokeRunTest {

    private static final String ASKED_FOR = "restest.smoke.required";

    private static final DockerImageName PETSTORE = DockerImageName.parse(
            "webfuzzing/wfd-swagger-petstore@sha256:"
                    + "26951cb671d013c44ea978aa659afe89d438d0fb431411c127ead2633dc876a4");

    private static final DockerImageName SCOUT = DockerImageName.parse(
            "webfuzzing/wfd-scout-api@sha256:"
                    + "664e2809a869bfe735e33df7cfd7ce9ec9c393861ed4788531c718f10c9131e8");

    private static final int INSIDE = 8080;

    private static final String BUDGET = "10s";

    private static GenericContainer<?> petstore;
    private static GenericContainer<?> scout;

    @BeforeAll
    static void startTheApis() {
        if (!DockerClientFactory.instance().isDockerAvailable()) {
            if (Boolean.getBoolean(ASKED_FOR)) {
                fail("the smoke run was asked for, but there is no container runtime on this "
                        + "machine, so the two APIs it tests cannot be started");
            }
            Assumptions.abort("no container runtime on this machine");
        }
        // Waiting for a line in the log would be wrong for both of these, and quietly so. Each
        // prints its one distinctive line before it starts listening, so a run would begin against
        // a port nothing had opened yet. Asking for the description over HTTP waits for the thing
        // that actually matters, and proves the application is serving while it is at it.
        petstore = started(PETSTORE, "/api/v3/openapi.json");
        scout = started(SCOUT, "/api/swagger.json");
    }

    @AfterAll
    static void stopTheApis() {
        if (scout != null) {
            scout.stop();
        }
        if (petstore != null) {
            petstore.stop();
        }
    }

    @Test
    @DisplayName("the command tests a containerised pet shop and reports what it found")
    void the_pet_shop_is_tested_from_the_command_line(@TempDir Path directory) throws Exception {
        String base = addressOf(petstore) + "/api/v3";

        smoke(petstore, "Swagger Petstore", base + "/openapi.json", base, directory);
    }

    @Test
    @DisplayName("the command tests a containerised activity catalogue and reports what it found")
    void the_activity_catalogue_is_tested_from_the_command_line(@TempDir Path directory)
            throws Exception {
        String base = addressOf(scout) + "/api";

        // This one answers 401 on the operations it protects, because nothing here signs in. That is
        // a perfectly ordinary answer for an API to give and the run must survive it rather than
        // treat it as a reason to stop.
        smoke(scout, "Aktivitetsbanken", base + "/swagger.json", base, directory);
    }

    private static void smoke(GenericContainer<?> api, String expectedTitle, String document,
            String base, Path directory) throws Exception {
        StringWriter screen = new StringWriter();
        StringWriter problems = new StringWriter();
        PrintWriter out = new PrintWriter(screen);
        PrintWriter err = new PrintWriter(problems);

        int answer;
        try {
            // --store so the gate keeps covering the store end to end: it is the only place the
            // whole tool runs against a real API, and keeping a run is off unless asked for.
            answer = Restest.run(new String[] {"run", document, "--url", base, "--budget", BUDGET,
                "--seed", "20260914", "--out", directory.toString(), "--store"}, out, err);
        } finally {
            out.flush();
            err.flush();
        }

        assertThat(answer)
                .describedAs("the command ran to completion. A fault is a legitimate answer; "
                        + "2, 3 and 4 are not, and 4 in particular would mean a report broke. "
                        + "What it said was:%n%s%n%s", screen, problems)
                .isBetween(0, 1);
        assertThat(screen.toString())
                .describedAs("the run names the API it read, which proves the document was fetched "
                        + "from the running container and understood")
                .contains(expectedTitle)
                .contains(base);
        assertThat(screen.toString())
                .describedAs("and reports what it did with its time")
                .containsPattern("\\d+ requests to \\d+ operations in .+, \\d+% of it idle");

        JsonValue.JsonObject report = (JsonValue.JsonObject)
                JsonText.read(Files.readString(directory.resolve("report.json")));
        assertThat(totalIn(report, "requests"))
                .describedAs("ten seconds against an API on the same machine is worth more than a "
                        + "handful of requests")
                .isGreaterThan(20);
        assertThat(totalIn(report, "operations"))
                .describedAs("and it got round more than one corner of the API")
                .isGreaterThan(3);
        assertThat(totalIn(report, "faults"))
                .describedAs("both of these APIs disagree with their own description in ways this "
                        + "tool can see; finding none of them would mean the oracles stopped working")
                .isGreaterThan(0);
        assertThat(idleFractionIn(report))
                .describedAs("most of the run was spent waiting for the API rather than thinking. "
                        + "Loose enough for a busy machine, tight enough to notice generation "
                        + "starting to dominate - which is the failure this whole project is a "
                        + "reaction to")
                .isLessThan(0.6);
        assertThat(stored(directory.resolve("run.sqlite")))
                .describedAs("every attempt is kept, and the stored run agrees with the report")
                .isEqualTo(totalIn(report, "requests"));

        assertThat(api.isRunning())
                .describedAs("the API is still up: a test tool that takes its target down with it "
                        + "is not testing, it is attacking")
                .isTrue();
    }

    private static GenericContainer<?> started(DockerImageName image, String documentPath) {
        GenericContainer<?> container = new GenericContainer<>(image)
                .withExposedPorts(INSIDE)
                .waitingFor(Wait.forHttp(documentPath).forPort(INSIDE).forStatusCode(200))
                // Generous on purpose: a first run has to pull about 160 MB before anything starts,
                // and a continuous-integration machine is not a quiet one.
                .withStartupTimeout(Duration.ofMinutes(3));
        container.start();
        return container;
    }

    private static String addressOf(GenericContainer<?> container) {
        return "http://" + container.getHost() + ":" + container.getMappedPort(INSIDE);
    }

    private static double idleFractionIn(JsonValue.JsonObject report) {
        JsonValue.JsonObject engine = (JsonValue.JsonObject) report.member("engine").orElseThrow();
        return ((JsonValue.JsonNumber) engine.member("idleFraction").orElseThrow())
                .value().doubleValue();
    }
}
