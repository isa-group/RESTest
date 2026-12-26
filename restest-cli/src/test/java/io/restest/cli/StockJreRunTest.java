package io.restest.cli;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;

import io.restest.core.execution.TestCase;
import io.restest.core.model.ApiModel;
import io.restest.gen.RandomTestCaseGenerator;
import io.restest.spec.SwaggerSpecificationParser;
import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.random.RandomGeneratorFactory;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.Container;
import org.testcontainers.containers.ExecConfig;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.utility.DockerImageName;
import org.testcontainers.utility.MountableFile;

@Tag("smoke")
class StockJreRunTest {

    private static final String ASKED_FOR = "restest.smoke.required";

    private static final DockerImageName STOCK_JRE = DockerImageName.parse(
            "eclipse-temurin@sha256:"
                    + "6cbdfc89c9657478bc5abea638030310f6c0267404e98a5808097bb1925932f1");

    private static final String INSIDE = "/restest";

    private static final String SPECIFICATION = INSIDE + "/pet-shelter.yaml";

    private static final String BEHIND_A_KEY = INSIDE + "/pet-shelter-behind-a-key.yaml";

    private static final String KEY = "Zk9-leakprobe-4f+q/Rw==";
    private static final String BUDGET = "5s";

    private static final String NOWHERE = "http://127.0.0.1:1";

    private static final String ONCE_ASKED_FOR = "L64X128MixRandom";
    private static final String EXPECTED_RELEASE = "21.";

    private static final long SEED = 20260916L;
    private static final int COMPARED = 12;

    private static GenericContainer<?> jre;

    @BeforeAll
    static void startTheRuntime() throws URISyntaxException {
        if (!DockerClientFactory.instance().isDockerAvailable()) {
            if (Boolean.getBoolean(ASKED_FOR)) {
                fail("this gate was asked for, but there is no container runtime on this machine, "
                        + "so the plain Java runtime it tests cannot be started");
            }
            Assumptions.abort("no container runtime on this machine");
        }
        jre = new GenericContainer<>(STOCK_JRE)
                // The image would otherwise start a Java shell and exit. Nothing is meant to happen
                // until a command is sent in; the container only has to stay up until then.
                .withCommand("sleep", "infinity")
                .withCopyFileToContainer(
                        MountableFile.forHostPath(specificationOnThisMachine()), SPECIFICATION)
                .withCopyFileToContainer(MountableFile.forHostPath(
                        onThisMachine("/pet-shelter-behind-a-key.yaml")), BEHIND_A_KEY);
        int entry = 0;
        for (String onThisMachine : System.getProperty("java.class.path")
                .split(File.pathSeparator)) {
            // Numbered, because two modules both compile into a directory called `classes` and the
            // second copy would otherwise land on top of the first.
            jre.withCopyFileToContainer(MountableFile.forHostPath(onThisMachine),
                    INSIDE + "/cp/" + entry++ + "/" + Path.of(onThisMachine).getFileName());
        }
        jre.start();
    }

    @AfterAll
    static void stopTheRuntime() {
        if (jre != null) {
            jre.stop();
        }
    }

    @Test
    @DisplayName("the runtime this is tested on really is one the old code could not have started on")
    void the_runtime_is_one_the_old_code_could_not_have_started_on() throws Exception {
        Container.ExecResult probe = probeInsideTheContainer();

        assertThat(probe.getExitCode())
                .describedAs("the probe itself has to run, or the two assertions below are about "
                        + "an empty string. It said:%n%s%n%s", probe.getStdout(), probe.getStderr())
                .isZero();
        assertThat(lineOf(probe, "java="))
                .describedAs("the pinned image is meant to be Java 21, the oldest release RESTest "
                        + "supports and one of the two where the generator it used to ask for is "
                        + "optional")
                .startsWith(EXPECTED_RELEASE);
        assertThat(lineOf(probe, "generator="))
                .describedAs("This gate is only worth anything on a runtime that cannot provide "
                        + ONCE_ASKED_FOR + ". Asking the runtime for the generator is the only "
                        + "honest way to establish that: the module it used to live in, "
                        + "jdk.random, is equally absent from the module list of Java 23 and "
                        + "later, where the generators were folded into java.base and everything "
                        + "works. A gate that looked for the module name would therefore pass on a "
                        + "modern image while proving nothing at all")
                .isEqualTo("absent");
    }

    @Test
    @DisplayName("a whole run gets through on a plain Java runtime, and keeps what it was asked to")
    void a_run_completes_on_a_plain_java_runtime() throws Exception {
        Container.ExecResult run = jre.execInContainer("java", "-cp", classPathInsideTheContainer(),
                "io.restest.cli.Restest", "run", SPECIFICATION, "--url", NOWHERE,
                "--budget", BUDGET, "--out", "/tmp/out", "--store");

        assertThat(run.getStderr())
                .describedAs("the failure this gate exists for: asking for a generator by a name "
                        + "the runtime does not have, which ended the run before it began")
                .doesNotContain("random number generator");
        assertThat(run.getStdout())
                .describedAs("the run read the document and worked out what it could try, which is "
                        + "everything that used to happen after the tool had already died. It "
                        + "said:%n%s%n%s", run.getStdout(), run.getStderr())
                .contains("operations can be tested, seed")
                .contains("report written to")
                // The database driver loads a library compiled for the machine it runs on, which is
                // the other thing a small runtime image is capable of not having.
                .contains("run stored in");
        assertThat(run.getExitCode())
                .describedAs("3 is 'nothing could be tested', which is the truth: nothing was "
                        + "listening. 4 would mean RESTest itself broke, which is what this gate "
                        + "watches for. It said:%n%s%n%s", run.getStdout(), run.getStderr())
                .isEqualTo(3);
    }

    @Test
    @DisplayName("the same number produces the same requests on both runtimes, not merely on each")
    void the_same_seed_produces_the_same_requests_on_both_runtimes() throws Exception {
        String inTheContainer = lineOf(probeInsideTheContainer(), "requests=");
        String onThisMachine = Probe.requestsFor(specificationOnThisMachine().toString(), SEED);

        assertThat(inTheContainer)
                .describedAs("A seed is worth printing only if it means the same run wherever it "
                        + "is used. Two runtimes, two different sets of Java modules, one number - "
                        + "and the requests have to match request for request and value for value. "
                        + "This is the assertion the whole test rests on; everything else says "
                        + "the tool starts, and this says a seed still means something once it "
                        + "has.%nInside:  %s%nOutside: %s", inTheContainer, onThisMachine)
                .isEqualTo(onThisMachine)
                .isNotBlank();
    }

    @Test
    @DisplayName("a key left in the environment of a run on a plain Java runtime reaches an API that refuses requests without it, and is written nowhere")
    void a_key_in_the_environment_reaches_the_api() throws Exception {
        // The one place the tool runs as a program of its own, so the one place the variable is
        // read from a real environment rather than handed to the command by a test.
        Container.ExecResult run = jre.execInContainer(ExecConfig.builder()
                .command(new String[] {"java", "-cp", classPathInsideTheContainer(),
                    KeyProbe.class.getName(), BEHIND_A_KEY, "/tmp/keyed", KEY})
                .envVars(Map.of("RESTEST_AUTH", KEY))
                .build());

        assertThat(lineOf(run, "unkeyed="))
                .describedAs("every request carried the key. It said:%n%s%n%s", run.getStdout(),
                        run.getStderr())
                .isEqualTo("0");
        assertThat(Integer.parseInt(lineOf(run, "keyed=")))
                .describedAs("and the API was asked something")
                .isPositive();
        assertThat(lineOf(run, "leaks="))
                .describedAs("no file the run left behind holds the key")
                .isEqualTo("0");
        assertThat(lineOf(run, "answer=")).isIn("0", "1");
        assertThat(run.getStdout()).doesNotContain(KEY.substring(4, 13));
        assertThat(run.getStderr()).doesNotContain(KEY.substring(4, 13));
    }

    private static Container.ExecResult probeInsideTheContainer() throws Exception {
        return jre.execInContainer("java", "-cp", classPathInsideTheContainer(),
                Probe.class.getName(), SPECIFICATION, Long.toString(SEED));
    }

    private static String lineOf(Container.ExecResult probe, String name) {
        return probe.getStdout().lines()
                .filter(line -> line.startsWith(name))
                .map(line -> line.substring(name.length()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("the probe printed no '" + name + "' line. "
                        + "It said:\n" + probe.getStdout() + "\n" + probe.getStderr()));
    }

    public static final class Probe {

        private Probe() {
        }

        public static void main(String[] arguments) {
            System.out.println("java=" + System.getProperty("java.version"));
            System.out.println("generator=" + whetherThisRuntimeHasIt());
            System.out.println("requests=" + requestsFor(arguments[0], Long.parseLong(arguments[1])));
        }

        private static String whetherThisRuntimeHasIt() {
            try {
                RandomGeneratorFactory.of(ONCE_ASKED_FOR).create(1L);
                return "present";
            } catch (RuntimeException notOnThisRuntime) {
                return "absent";
            }
        }

        static String requestsFor(String specification, long seed) {
            ApiModel model = new SwaggerSpecificationParser().parse(specification);
            RandomTestCaseGenerator generator = new RandomTestCaseGenerator(model, seed);
            return IntStream.range(0, COMPARED)
                    .mapToObj(drawn -> generator.generate().map(Probe::describe).orElse("(none)"))
                    .collect(Collectors.joining(" | "));
        }

        private static String describe(TestCase testCase) {
            return testCase.operation() + " " + testCase.parameterValues().stream()
                    .map(value -> value.name() + "=" + value.value())
                    .sorted()
                    .collect(Collectors.joining(",", "[", "]"));
        }
    }

    private static String classPathInsideTheContainer() {
        String[] here = System.getProperty("java.class.path").split(File.pathSeparator);
        StringBuilder there = new StringBuilder();
        for (int entry = 0; entry < here.length; entry++) {
            there.append(entry == 0 ? "" : ":")
                    .append(INSIDE).append("/cp/").append(entry).append('/')
                    .append(Path.of(here[entry]).getFileName());
        }
        return there.toString();
    }

    private static Path specificationOnThisMachine() throws URISyntaxException {
        return onThisMachine("/pet-shelter.yaml");
    }

    private static Path onThisMachine(String resource) throws URISyntaxException {
        return Path.of(Objects.requireNonNull(StockJreRunTest.class.getResource(resource),
                resource + " is not on the test class path").toURI());
    }

    public static final class KeyProbe {

        private KeyProbe() {
        }

        public static void main(String[] arguments) throws Exception {
            String document = arguments[0];
            Path out = Path.of(arguments[1]);
            String key = arguments[2];
            AtomicInteger keyed = new AtomicInteger();
            AtomicInteger unkeyed = new AtomicInteger();
            try (ServerSocket api = new ServerSocket(0, 50, InetAddress.getLoopbackAddress())) {
                Thread.ofPlatform().daemon().start(() -> answerEveryRequest(api, key, keyed,
                        unkeyed));
                int answer = Restest.run(new String[] {"run", document, "--url",
                    "http://127.0.0.1:" + api.getLocalPort(), "--budget", "3s", "--seed",
                    "20260930", "--out", out.toString(), "--store"});
                long leaks;
                try (var files = Files.walk(out)) {
                    List<Path> written = files.filter(Files::isRegularFile).toList();
                    leaks = written.stream().filter(file -> holds(file, key)).count();
                }
                System.out.println("keyed=" + keyed.get());
                System.out.println("unkeyed=" + unkeyed.get());
                System.out.println("leaks=" + leaks);
                System.out.println("answer=" + answer);
            }
        }

        private static void answerEveryRequest(ServerSocket api, String key, AtomicInteger keyed,
                AtomicInteger unkeyed) {
            while (!api.isClosed()) {
                try {
                    Socket connection = api.accept();
                    Thread.ofVirtual().start(() -> answer(connection, key, keyed, unkeyed));
                } catch (IOException closed) {
                    return;
                }
            }
        }

        private static void answer(Socket connection, String key, AtomicInteger keyed,
                AtomicInteger unkeyed) {
            try (connection) {
                BufferedReader request = new BufferedReader(new InputStreamReader(
                        connection.getInputStream(), StandardCharsets.ISO_8859_1));
                boolean carriesTheKey = false;
                String line = request.readLine();
                while (line != null && !line.isEmpty()) {
                    int colon = line.indexOf(':');
                    if (colon > 0 && line.substring(0, colon).equalsIgnoreCase("X-Shelter-Key")
                            && line.substring(colon + 1).trim().equals(key)) {
                        carriesTheKey = true;
                    }
                    line = request.readLine();
                }
                (carriesTheKey ? keyed : unkeyed).incrementAndGet();
                String status = carriesTheKey ? "200 OK" : "401 Unauthorized";
                OutputStream reply = connection.getOutputStream();
                reply.write(("HTTP/1.1 " + status + "\r\nContent-Type: application/json\r\n"
                        + "Content-Length: 2\r\nConnection: close\r\n\r\n{}")
                        .getBytes(StandardCharsets.ISO_8859_1));
                reply.flush();
            } catch (IOException hungUp) {
                // The run may stop listening at its deadline; nothing to count then.
            }
        }

        private static boolean holds(Path file, String key) {
            try {
                String bytes = new String(Files.readAllBytes(file), StandardCharsets.ISO_8859_1);
                return bytes.contains(key) || bytes.contains(key.substring(4, 13));
            } catch (IOException unreadable) {
                return true;
            }
        }
    }
}
