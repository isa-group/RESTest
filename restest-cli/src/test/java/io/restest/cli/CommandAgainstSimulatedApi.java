package io.restest.cli;

import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;

import com.github.tomakehurst.wiremock.WireMockServer;
import io.restest.core.json.JsonValue;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.extension.AfterAllCallback;
import org.junit.jupiter.api.extension.AfterEachCallback;
import org.junit.jupiter.api.extension.BeforeAllCallback;
import org.junit.jupiter.api.extension.BeforeEachCallback;
import org.junit.jupiter.api.extension.ExtensionContext;

final class CommandAgainstSimulatedApi
        implements BeforeAllCallback, AfterAllCallback, BeforeEachCallback, AfterEachCallback {

    // Of the test running now: one extension serves its class, whose tests run one at a time.
    private final StringWriter screen = new StringWriter();
    private final StringWriter problems = new StringWriter();
    private WireMockServer api;
    private Path folder;

    @Override
    public void beforeAll(ExtensionContext context) {
        api = new WireMockServer(options().dynamicPort());
        api.start();
    }

    @Override
    public void afterAll(ExtensionContext context) {
        if (api != null) {
            api.stop();
        }
    }

    // Before the test class's own @BeforeEach, so the stubs it adds survive resetAll().
    @Override
    public void beforeEach(ExtensionContext context) throws IOException {
        api.resetAll();
        folder = Files.createTempDirectory("restest-command");
        forgetWhatWasSaid();
    }

    @Override
    public void afterEach(ExtensionContext context) throws IOException {
        deleteFolder();
    }

    void warmUp(String document) throws IOException {
        folder = Files.createTempDirectory("restest-command");
        try {
            run(document, "1ms");
        } finally {
            deleteFolder();
        }
    }

    WireMockServer api() {
        return api;
    }

    Path folder() {
        return folder;
    }

    Path out() {
        return folder.resolve("out");
    }

    StringWriter screen() {
        return screen;
    }

    StringWriter problems() {
        return problems;
    }

    JsonValue.JsonObject report() {
        return ARun.report(out());
    }

    int run(String document, String budget, String... more) throws IOException {
        return run(document, budget, Map.of(), more);
    }

    int run(String document, String budget, Map<String, String> environment, String... more)
            throws IOException {
        api.resetRequests();
        forgetWhatWasSaid();
        Path file = Files.writeString(folder.resolve("openapi.yaml"), document);
        List<String> arguments = new ArrayList<>(List.of("run", file.toString(), "--url",
                api.baseUrl(), "--budget", budget, "--seed", "1", "--out", out().toString()));
        arguments.addAll(List.of(more));
        PrintWriter outWriter = new PrintWriter(screen);
        PrintWriter errWriter = new PrintWriter(problems);
        try {
            return Restest.run(arguments.toArray(String[]::new), outWriter, errWriter, environment);
        } finally {
            outWriter.flush();
            errWriter.flush();
        }
    }

    private void deleteFolder() throws IOException {
        if (folder == null) {
            return;
        }
        try (Stream<Path> inside = Files.walk(folder)) {
            for (Path path : inside.sorted(Comparator.reverseOrder()).toList()) {
                Files.delete(path);
            }
        }
        folder = null;
    }

    private void forgetWhatWasSaid() {
        screen.getBuffer().setLength(0);
        problems.getBuffer().setLength(0);
    }
}
