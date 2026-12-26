package io.restest.arch;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import io.restest.cli.Restest;
import io.restest.core.auth.Place;
import io.restest.core.json.JsonText;
import io.restest.core.json.JsonValue;
import io.restest.core.model.SpecificationIssue;
import io.restest.core.oracle.FaultCategory;
import io.restest.core.oracle.FaultReading;
import io.restest.core.oracle.RestestFault;
import io.restest.core.oracle.WfcFault;
import io.restest.core.oracle.WhyNotJudged;
import io.restest.core.settings.SettingKey;
import io.restest.report.OperationState;
import io.restest.report.Verdict;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DocumentedReportTest {

    private static final String REPORT_PAGE = "docs/report.md";

    private static final String FAULTS_PAGE = "docs/faults.md";

    private static final String THE_TOP_OF_THE_FILE = "`report.json`";

    private static final String THE_KINDS_REPORTED = "The kinds this version reports";

    private static final String ERRORS_AND_WARNINGS = "Errors and warnings";

    private static final Set<String> HOLDING_DATA = Set.of(
            "replies.byClass",
            "operations[].replies.byClass",
            "phases[].replies.byClass",
            "timeline.intervals[].byClass",
            "findings[].interaction.testCase.parameters[].value",
            "findings[].interaction.testCase.body.value");

    private static final List<String> THE_RUN_IS_MEANT_TO_WRITE = List.of(
            "operations[].summary",
            "operations[].reason",
            "documentIssues[].operation",
            "keysNotGiven[].name",
            "skippedOperations[].reason",
            "dictionaries.read[].from",
            "dictionaries.refused[].reason",
            "phases[].replies",
            "timeline.intervals[].byClass",
            "findings[].interaction.testCase.mutation.operator",
            "findings[].interaction.testCase.sequence.shape",
            "findings[].interaction.testCase.body.origin",
            "findings[].interaction.outcome.body.text",
            "notChecked[].operations[].replies");

    private static final Pattern ROW = Pattern.compile("^\\| `([^`]+)` \\|");

    private static final Pattern KIND_ROW = Pattern.compile("^\\| `F(\\d+)` \\| ([^|]+?) \\|");

    private static final Pattern KIND_READ_ROW = Pattern.compile(
            "^\\| `F(\\d+)` \\| [^|]+? \\| ([^|]+?) \\| ([^|]+?) \\|");

    private static final Pattern SEVERITY_ROW = Pattern.compile(
            "^\\| ([a-z]+) \\| ([^|]+?) \\| `F(\\d+)` \\| ([^|]+?) \\|$");

    private static final Pattern IN_BACKTICKS = Pattern.compile("`([^`]+)`");

    private static final Set<String> FILE_NAMES = Set.of("report.json");

    private static final String THE_DOCUMENT = """
            openapi: 3.0.3
            info:
              title: Things
              version: "1"
            paths:
              /things:
                get:
                  operationId: listThings
                  summary: List the things
                  parameters:
                    - name: limit
                      in: query
                      example: 3
                      schema: {type: integer, minimum: 1, maximum: 10}
                  responses:
                    "200":
                      description: the things
                      content:
                        application/json:
                          schema:
                            type: array
                            items: {$ref: "#/components/schemas/Thing"}
                post:
                  operationId: createThing
                  requestBody:
                    required: true
                    content:
                      application/json:
                        schema: {$ref: "#/components/schemas/NewThing"}
                  responses:
                    "201":
                      description: created
                      content:
                        application/json:
                          schema: {$ref: "#/components/schemas/Thing"}
              /things/{thingId}:
                parameters:
                  - name: thingId
                    in: path
                    required: true
                    schema: {type: integer}
                get:
                  operationId: getThing
                  responses:
                    "200":
                      description: the thing
                      content:
                        application/json:
                          schema: {$ref: "#/components/schemas/Thing"}
                delete:
                  operationId: deleteThing
                  security:
                    - apiKey: []
                  responses:
                    "204": {description: deleted}
              /health:
                get:
                  operationId: health
                  responses:
                    "200": {description: up and running}
                    "503": {$ref: "#/components/responses/Down"}
              /files:
                post:
                  operationId: uploadFile
                  requestBody:
                    required: true
                    content:
                      multipart/form-data:
                        schema:
                          type: object
                          properties:
                            file: {type: string, format: binary}
                  responses:
                    "201": {description: uploaded}
            components:
              securitySchemes:
                apiKey: {type: apiKey, in: header, name: X-API-Key}
              schemas:
                NewThing:
                  type: object
                  required: [name]
                  properties:
                    name: {type: string, maxLength: 20}
                Thing:
                  type: object
                  required: [id, name]
                  properties:
                    id: {type: integer}
                    name: {type: string}
            """;

    private static final String A_PLAN_FOR_EVERY_PART = """
            version: 2
            strategies:
              - name: sequences
                share: 45
                kind: sequences
                sources:
                  - source: enum
                  - source: random
              - name: mutation
                share: 45
                kind: mutation
                sources:
                  - source: enum
                  - source: random
              - name: fuzzing
                share: 10
                kind: fuzzing
                sources:
                  - source: random
            """;

    private static final String A_LIST_NOBODY_CAN_READ = """
            version: 99
            name: unreadable
            keyedBy: operationAndParameter
            values: {}
            """;

    private static String reportPage;
    private static String faultsPage;

    @BeforeAll
    static void readThePages() {
        // Line endings taken out on the way in: a checkout on Windows ends every line of a document
        // differently, and what is compared here is what the pages say.
        reportPage = page(REPORT_PAGE);
        faultsPage = page(FAULTS_PAGE);
    }

    @Test
    @DisplayName("every key a run writes into report.json is explained on the page, and the keys "
            + "at the top come in the page's order")
    void every_key_of_the_report_is_on_the_page(@TempDir Path directory) throws IOException {
        Run run = aRealRun(directory);
        JsonValue report = run.report();

        Map<String, List<String>> explained = keysExplainedOn(reportPage);
        Set<String> written = new TreeSet<>();
        keysIn(report, "", written);

        assertThat(written)
                .describedAs("the run against the small API in this test no longer writes some of "
                        + "the parts of the report it is there to make a run write, so the page is "
                        + "not checked for them. The run printed:%n%s", run.screen())
                .containsAll(THE_RUN_IS_MEANT_TO_WRITE);
        everyOneIsExplained(written, explained);
        assertThat(((JsonValue.JsonObject) report).members().keySet())
                .describedAs("the keys at the top of report.json, against the table under the "
                        + "heading %s", THE_TOP_OF_THE_FILE)
                .containsExactlyElementsOf(explained.get(""));
    }

    @Test
    @DisplayName("what a run the API refused writes about it in report.json is explained on the "
            + "page too")
    void what_a_refused_run_writes_is_on_the_page(@TempDir Path directory) throws IOException {
        // The run above is never refused, so it writes nothing under `unauthorized`; this one is
        // refused every request, holding a key so that where the key went is written as well.
        Path document = directory.resolve("refused.yaml");
        Files.writeString(document, """
                openapi: 3.0.3
                info: {title: Refused, version: '1'}
                security: [{key: []}]
                paths:
                  /things:
                    get: {operationId: listThings, responses: {'200': {description: things}}}
                components:
                  securitySchemes:
                    key: {type: apiKey, name: X-Key, in: header}
                """);
        HttpServer api = HttpServer.create(
                new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        api.createContext("/", exchange -> {
            try (exchange) {
                exchange.sendResponseHeaders(401, -1);
            }
        });
        api.start();
        Path out = directory.resolve("out");
        StringWriter screen = new StringWriter();
        try {
            int answer = Restest.run(new String[] {"run", document.toString(),
                "--url", "http://127.0.0.1:" + api.getAddress().getPort(), "--budget", "10s",
                "--auth", "not-the-key", "--out", out.toString()},
                    new PrintWriter(screen, true), new PrintWriter(screen, true));
            assertThat(answer).describedAs("the premise: the API refused the run; it said:%n%s",
                    screen).isEqualTo(5);
        } finally {
            api.stop(0);
        }

        Set<String> written = new TreeSet<>();
        keysIn(JsonText.read(Files.readString(out.resolve("report.json"))), "", written);
        Map<String, List<String>> explained = keysExplainedOn(reportPage);
        assertThat(written).contains("unauthorized.keysHeld[].name");
        everyOneIsExplained(written.stream().filter(key -> key.startsWith("unauthorized."))
                .toList(), explained);
    }

    private static void everyOneIsExplained(Collection<String> keys,
            Map<String, List<String>> explained) {
        assertThat(keys).allSatisfy(key -> assertThat(explained.getOrDefault(parentOf(key),
                        List.of()))
                .describedAs("report.json has %s, and %s explains no %s under a heading naming "
                        + "`%s`", key, REPORT_PAGE, nameOf(key), shownAs(parentOf(key)))
                .contains(nameOf(key)));
    }

    @Test
    @DisplayName("the page lists exactly the reasons a check can give for a reply it could not "
            + "judge, by the words report.json writes, in RESTest's order")
    void every_reason_a_reply_was_not_checked_is_on_the_page() {
        theTableUnder("notChecked[].reason",
                Stream.of(WhyNotJudged.values()).map(WhyNotJudged::word));
    }

    @Test
    @DisplayName("the page lists exactly the words report.json writes for a verdict, for what "
            + "happened to an operation, for what a part of the document that could not be used "
            + "cost, and for where a key goes, in RESTest's order")
    void every_verdict_state_effect_and_place_is_on_the_page() {
        theTableUnder("verdict", Stream.of(Verdict.values()).map(Verdict::word));
        theTableUnder("operations[].state",
                Stream.of(OperationState.values()).map(OperationState::word));
        theTableUnder("documentIssues[].effect",
                Stream.of(SpecificationIssue.Effect.values()).map(SpecificationIssue.Effect::word));
        theTableUnder("keysNotGiven[].in", Stream.of(Place.Where.values()).map(Place.Where::reportWord));
    }

    private static void theTableUnder(String place, Stream<String> words) {
        assertThat(keysExplainedOn(reportPage).get(place))
                .describedAs("the table under the heading naming `%s` in %s", place, REPORT_PAGE)
                .containsExactlyElementsOf(words.toList());
    }

    @Test
    @DisplayName("the faults page lists exactly the kinds of fault RESTest's rules can report, the "
            + "catalogue's and RESTest's own, by their names")
    void the_faults_page_lists_what_the_rules_report() {
        Map<Integer, String> reported = new TreeMap<>();
        reportedKinds().forEach((code, kind) -> reported.put(code, kind.descriptiveName()));

        assertThat(kindsOnThePage())
                .describedAs("the table under '%s' in %s, against the kinds the rules in "
                        + "io.restest.oracles report", THE_KINDS_REPORTED, FAULTS_PAGE)
                .containsExactlyEntriesOf(reported);
    }

    @Test
    @DisplayName("every kind the rules can report is one RESTest has words of its own for, and the "
            + "faults page gives each the severity, title and advice RESTest reads it by")
    void the_faults_page_says_how_each_kind_is_read() {
        Map<Integer, String> fromTheTable = new TreeMap<>();
        Map<Integer, String> fromTheTableOfKinds = new TreeMap<>();
        Map<Integer, String> fromTheCode = new TreeMap<>();
        Map<Integer, String> titlesFromTheCode = new TreeMap<>();
        reportedKinds().forEach((code, kind) -> {
            FaultReading reading = FaultReading.of(kind);
            fromTheCode.put(code, reading.severity().word() + " | " + reading.title() + " | "
                    + reading.advice().orElseThrow(() -> new AssertionError("F" + code + " is "
                            + "reported by a rule, and RESTest reads it as a kind it has no words "
                            + "for")));
            titlesFromTheCode.put(code, reading.title() + " | " + reading.severity().word());
        });
        rowsUnder(ERRORS_AND_WARNINGS, SEVERITY_ROW).forEach(row -> fromTheTable.put(
                Integer.parseInt(row.group(3)),
                row.group(1) + " | " + row.group(2).trim() + " | " + row.group(4).trim()));
        rowsUnder(THE_KINDS_REPORTED, KIND_READ_ROW).forEach(row -> fromTheTableOfKinds.put(
                Integer.parseInt(row.group(1)), row.group(2).trim() + " | " + row.group(3).trim()));

        assertThat(fromTheTable)
                .describedAs("the table under '%s' in %s, against FaultReading",
                        ERRORS_AND_WARNINGS, FAULTS_PAGE)
                .containsExactlyEntriesOf(fromTheCode);
        assertThat(fromTheTableOfKinds)
                .describedAs("the title and severity columns under '%s' in %s",
                        THE_KINDS_REPORTED, FAULTS_PAGE)
                .containsExactlyEntriesOf(titlesFromTheCode);
    }

    private static Map<Integer, FaultCategory> reportedKinds() {
        JavaClasses rules = new ClassFileImporter()
                .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                .importPackages("io.restest.oracles");
        Map<String, FaultCategory> kinds = new HashMap<>();
        for (WfcFault kind : WfcFault.values()) {
            kinds.put(WfcFault.class.getName() + "." + kind.name(), kind);
        }
        for (RestestFault kind : RestestFault.values()) {
            kinds.put(RestestFault.class.getName() + "." + kind.name(), kind);
        }
        Map<Integer, FaultCategory> reported = new TreeMap<>();
        rules.forEach(rule -> rule.getFieldAccessesFromSelf().stream()
                .map(access -> kinds.get(access.getTargetOwner().getName() + "."
                        + access.getTarget().getName()))
                .filter(Objects::nonNull)
                .forEach(kind -> reported.put(kind.code(), kind)));
        assertThat(reported)
                .describedAs("RESTest's rules report no kind of fault at all, which means this "
                        + "test is no longer reading them")
                .isNotEmpty();
        return reported;
    }

    @Test
    @DisplayName("both pages give the version of the fault catalogue the report says it used")
    void both_pages_give_the_catalogues_version() {
        assertThat(faultsPage)
                .describedAs("%s should say which version of the catalogue the codes come from",
                        FAULTS_PAGE)
                .contains("**version " + WfcFault.CATALOGUE_VERSION + "**")
                .contains(WfcFault.CATALOGUE_NAME);
        assertThat(reportPage)
                .describedAs("%s should give the version faultCatalogue holds", REPORT_PAGE)
                .contains("`" + WfcFault.CATALOGUE_VERSION + "`")
                .contains("`" + WfcFault.CATALOGUE_NAME + "`");
    }

    @Test
    @DisplayName("every setting the two pages name is one the tool has")
    void every_setting_named_is_real() {
        Pattern named = Pattern.compile(
                "`((?:" + String.join("|", SettingKey.groups()) + ")\\.[A-Za-z]+)`");
        for (String page : List.of(REPORT_PAGE, FAULTS_PAGE)) {
            Matcher setting = named.matcher(page(page));
            while (setting.find()) {
                String name = setting.group(1);
                if (FILE_NAMES.contains(name)) {
                    continue;
                }
                assertThat(SettingKey.named(name))
                        .describedAs("%s names %s, which is not a setting", page, name)
                        .isPresent();
            }
        }
    }

    // --- the run ------------------------------------------------------------------------------

    static Run aRealRun(Path directory) throws IOException {
        Path document = directory.resolve("things.yaml");
        Files.writeString(document, THE_DOCUMENT);
        Path unreadable = directory.resolve("unreadable.yaml");
        Files.writeString(unreadable, A_LIST_NOBODY_CAN_READ);
        Path plan = directory.resolve("plan.yaml");
        Files.writeString(plan, A_PLAN_FOR_EVERY_PART);
        Path out = directory.resolve("out");

        ExecutorService threads = Executors.newVirtualThreadPerTaskExecutor();
        HttpServer api = HttpServer.create(
                new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        api.setExecutor(threads);
        AtomicInteger made = new AtomicInteger();
        api.createContext("/", exchange -> answer(exchange, made));
        api.start();
        StringWriter screen = new StringWriter();
        try {
            StringWriter problems = new StringWriter();
            int answer = Restest.run(new String[] {
                "run", document.toString(),
                "--url", "http://127.0.0.1:" + api.getAddress().getPort(),
                "--budget", "5s",
                "--seed", "20261003",
                "--out", out.toString(),
                "--dictionary", unreadable.toString(),
                "--campaign", plan.toString(),
                "--set", "engine.maxConcurrency=2",
                "--set", "report.writeUpsPerOperationAndKind=100000",
                "--set", "report.writeUpsInTotal=100000"},
                    new PrintWriter(screen, true), new PrintWriter(problems, true));

            assertThat(answer)
                    .describedAs("a run against an API that answers 500 should find a fault; it "
                            + "printed:%n%s%nand said:%n%s", screen, problems)
                    .isEqualTo(1);
        } finally {
            api.stop(0);
            threads.shutdownNow();
        }
        return new Run(JsonText.read(Files.readString(out.resolve("report.json"))),
                screen.toString());
    }

    record Run(JsonValue report, String screen) {
    }

    private static void answer(HttpExchange exchange, AtomicInteger made) throws IOException {
        try (exchange) {
            String path = exchange.getRequestURI().getPath();
            String method = exchange.getRequestMethod();
            byte[] body;
            try (InputStream in = exchange.getRequestBody()) {
                body = in.readAllBytes();
            }
            if (path.equals("/things") && method.equals("GET")) {
                // An identifier written as text and a required name left out: not the shape its
                // document gives a thing.
                reply(exchange, 200, "application/json", "[{\"id\": \"one\"}]");
            } else if (path.equals("/things") && method.equals("POST")) {
                if (aNamedThing(body)) {
                    reply(exchange, 201, "application/json",
                            "{\"id\": " + made.incrementAndGet() + ", \"name\": \"made\"}");
                } else {
                    reply(exchange, 500, "text/plain", "could not read the thing");
                }
            } else if (path.startsWith("/things/") && method.equals("GET")) {
                reply(exchange, 500, "text/plain", "it fell over");
            } else if (path.startsWith("/things/") && method.equals("DELETE")) {
                exchange.sendResponseHeaders(204, -1);
            } else if (path.equals("/health") && method.equals("GET")) {
                reply(exchange, 200, "application/json", "{\"status\": \"up\"}");
            } else {
                reply(exchange, 404, "text/plain", "nothing here");
            }
        }
    }

    private static boolean aNamedThing(byte[] body) {
        try {
            return JsonText.read(new String(body, StandardCharsets.UTF_8))
                    instanceof JsonValue.JsonObject thing
                    && thing.member("name").filter(JsonValue.JsonString.class::isInstance)
                            .isPresent();
        } catch (RuntimeException notJson) {
            return false;
        }
    }

    private static void reply(HttpExchange exchange, int status, String mediaType, String text)
            throws IOException {
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", mediaType);
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }

    // --- the report and the page --------------------------------------------------------------

    private static void keysIn(JsonValue value, String at, Set<String> keys) {
        if (HOLDING_DATA.contains(at)) {
            return;
        }
        switch (value) {
            case JsonValue.JsonObject object -> object.members().forEach((name, member) -> {
                String key = at.isEmpty() ? name : at + "." + name;
                keys.add(key);
                keysIn(member, key, keys);
            });
            case JsonValue.JsonArray array ->
                    array.elements().forEach(item -> keysIn(item, at + "[]", keys));
            default -> {
                // A number, a word, true or false, or null: nothing further down.
            }
        }
    }

    static Map<String, List<String>> keysExplainedOn(String text) {
        Map<String, List<String>> explained = new HashMap<>();
        List<String> places = List.of();
        boolean inTheFile = false;
        for (String line : text.split("\n")) {
            if (line.startsWith("## ")) {
                inTheFile = line.equals("## " + THE_TOP_OF_THE_FILE);
                places = inTheFile ? List.of("") : List.of();
            } else if (inTheFile && line.startsWith("#")) {
                List<String> named = new ArrayList<>();
                Matcher place = IN_BACKTICKS.matcher(line);
                while (place.find()) {
                    named.add(place.group(1));
                }
                places = named;
            } else if (inTheFile) {
                Matcher row = ROW.matcher(line);
                if (row.find()) {
                    for (String place : places) {
                        explained.computeIfAbsent(place, nothing -> new ArrayList<>())
                                .add(row.group(1));
                    }
                }
            }
        }
        assertThat(explained)
                .describedAs("%s should have a section headed %s with a table of the keys at the "
                        + "top of the file", REPORT_PAGE, THE_TOP_OF_THE_FILE)
                .containsKey("");
        return explained;
    }

    private static List<Matcher> rowsUnder(String heading, Pattern row) {
        List<Matcher> rows = new ArrayList<>();
        boolean inTheTable = false;
        for (String line : faultsPage.split("\n")) {
            if (line.startsWith("#")) {
                inTheTable = line.equals("## " + heading);
            } else if (inTheTable) {
                Matcher matched = row.matcher(line);
                if (matched.find()) {
                    rows.add(matched);
                }
            }
        }
        return rows;
    }

    private static Map<Integer, String> kindsOnThePage() {
        Map<Integer, String> kinds = new TreeMap<>();
        rowsUnder(THE_KINDS_REPORTED, KIND_ROW).forEach(row ->
                kinds.put(Integer.parseInt(row.group(1)), row.group(2).trim()));
        return kinds;
    }

    static String parentOf(String key) {
        int dot = key.lastIndexOf('.');
        return dot < 0 ? "" : key.substring(0, dot);
    }

    static String nameOf(String key) {
        return key.substring(key.lastIndexOf('.') + 1);
    }

    private static String shownAs(String place) {
        return place.isEmpty() ? "report.json" : place;
    }

    static String page(String fromTheRoot) {
        return RepositoryRoot.read(RepositoryRoot.locate().resolve(fromTheRoot))
                .replace("\r\n", "\n");
    }
}
