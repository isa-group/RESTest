/*
 * Copyright 2026 ISA Research Group, Universidad de Sevilla.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.restest.arch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.params.provider.Arguments.arguments;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

@DisabledOnOs(value = OS.WINDOWS,
        disabledReason = "Java on Windows may start the bash of WSL, in System32, before Git Bash"
                + " on the PATH; the Windows rows of CI run the script themselves")
class CoverageCheckedTest {

    private static final String SCRIPT = ".github/scripts/check-coverage-checked.sh";

    private static final String ESCAPE = "\u001b";

    // Lines of real builds, ./mvnw -B -ntp clean verify -pl restest-store -am, with the change the
    // comment above them gives. Their folder is written /checkout, and a blank [INFO] line loses
    // its trailing space. No change, for this constant and the next.
    private static final String CORE_CHECKED = """
            [INFO] -------------------< es.us.isa.restest:restest-core >-------------------
            [INFO] --- jacoco:0.8.15:report (report) @ restest-core ---
            [INFO] Loading execution data file /checkout/restest-core/target/jacoco.exec
            [INFO] Analyzed bundle 'RESTest :: Core' with 155 classes
            [INFO]
            [INFO] --- jacoco:0.8.15:check (check) @ restest-core ---
            [INFO] Loading execution data file /checkout/restest-core/target/jacoco.exec
            [INFO] Analyzed bundle 'restest-core' with 155 classes
            [INFO] All coverage checks have been met.
            [INFO]
            """;

    private static final String STORE_CHECKED = """
            [INFO] ------------------< es.us.isa.restest:restest-store >-------------------
            [INFO] --- surefire:3.5.4:test (default-test) @ restest-store ---
            [INFO] Running io.restest.store.SqliteInteractionStoreTest
            [INFO] Tests run: 35, Failures: 0, Errors: 0, Skipped: 0
            [INFO]
            [INFO] --- jacoco:0.8.15:report (report) @ restest-store ---
            [INFO] Loading execution data file /checkout/restest-store/target/jacoco.exec
            [INFO] Analyzed bundle 'RESTest :: Store' with 1 classes
            [INFO]
            [INFO] --- jacoco:0.8.15:check (check) @ restest-store ---
            [INFO] Loading execution data file /checkout/restest-store/target/jacoco.exec
            [INFO] Analyzed bundle 'restest-store' with 1 classes
            [INFO] All coverage checks have been met.
            """;

    // <argLine>--enable-native-access=ALL-UNNAMED</argLine> in the surefire block of its POM.
    private static final String STORE_TESTS_RUN_WITHOUT_AGENT = """
            [INFO] ------------------< es.us.isa.restest:restest-store >-------------------
            [INFO] --- surefire:3.5.4:test (default-test) @ restest-store ---
            [INFO] Running io.restest.store.SqliteInteractionStoreTest
            [INFO] Tests run: 35, Failures: 0, Errors: 0, Skipped: 0
            [INFO]
            [INFO] --- jacoco:0.8.15:report (report) @ restest-store ---
            [INFO] Skipping JaCoCo execution due to missing execution data file.
            [INFO]
            [INFO] --- jacoco:0.8.15:check (check) @ restest-store ---
            [INFO] Skipping JaCoCo execution due to missing execution data file:/checkout/restest-store/target/jacoco.exec
            """;

    // The same lines for <skipTests>true</skipTests> in the properties of its POM, and for
    // <skip>true</skip> in its surefire block.
    private static final String STORE_TESTS_SKIPPED = """
            [INFO] ------------------< es.us.isa.restest:restest-store >-------------------
            [INFO] --- surefire:3.5.4:test (default-test) @ restest-store ---
            [INFO] Tests are skipped.
            [INFO]
            [INFO] --- jacoco:0.8.15:report (report) @ restest-store ---
            [INFO] Skipping JaCoCo execution due to missing execution data file.
            [INFO]
            [INFO] --- jacoco:0.8.15:check (check) @ restest-store ---
            [INFO] Skipping JaCoCo execution due to missing execution data file:/checkout/restest-store/target/jacoco.exec
            """;

    // -Dmaven.test.skip.exec=true, for this constant and the next.
    private static final String CORE_TESTS_SKIPPED_EXEC = """
            [INFO] -------------------< es.us.isa.restest:restest-core >-------------------
            [INFO] --- surefire:3.5.4:test (default-test) @ restest-core ---
            [WARNING]  Parameter 'skipExec' (user property 'maven.test.skip.exec') is deprecated: Use skipTests instead.
            [INFO] Tests are skipped.
            [INFO]
            [INFO] --- jacoco:0.8.15:report (report) @ restest-core ---
            [INFO] Skipping JaCoCo execution due to missing execution data file.
            [INFO]
            [INFO] --- jacoco:0.8.15:check (check) @ restest-core ---
            [INFO] Skipping JaCoCo execution due to missing execution data file:/checkout/restest-core/target/jacoco.exec
            [INFO]
            """;

    private static final String STORE_TESTS_SKIPPED_EXEC = """
            [INFO] ------------------< es.us.isa.restest:restest-store >-------------------
            [INFO] --- surefire:3.5.4:test (default-test) @ restest-store ---
            [WARNING]  Parameter 'skipExec' (user property 'maven.test.skip.exec') is deprecated: Use skipTests instead.
            [INFO] Tests are skipped.
            [INFO]
            [INFO] --- jacoco:0.8.15:report (report) @ restest-store ---
            [INFO] Skipping JaCoCo execution due to missing execution data file.
            [INFO]
            [INFO] --- jacoco:0.8.15:check (check) @ restest-store ---
            [INFO] Skipping JaCoCo execution due to missing execution data file:/checkout/restest-store/target/jacoco.exec
            """;

    // -Djacoco.skip=true, for this constant and the next.
    private static final String CORE_JACOCO_SKIPPED = """
            [INFO] -------------------< es.us.isa.restest:restest-core >-------------------
            [INFO] --- jacoco:0.8.15:report (report) @ restest-core ---
            [INFO] Skipping JaCoCo execution because property jacoco.skip is set.
            [INFO]
            [INFO] --- jacoco:0.8.15:check (check) @ restest-core ---
            [INFO] Skipping JaCoCo execution because property jacoco.skip is set.
            [INFO]
            """;

    private static final String STORE_JACOCO_SKIPPED = """
            [INFO] ------------------< es.us.isa.restest:restest-store >-------------------
            [INFO] --- surefire:3.5.4:test (default-test) @ restest-store ---
            [INFO] Running io.restest.store.SqliteInteractionStoreTest
            [INFO] Tests run: 35, Failures: 0, Errors: 0, Skipped: 0
            [INFO]
            [INFO] --- jacoco:0.8.15:report (report) @ restest-store ---
            [INFO] Skipping JaCoCo execution because property jacoco.skip is set.
            [INFO]
            [INFO] --- jacoco:0.8.15:check (check) @ restest-store ---
            [INFO] Skipping JaCoCo execution because property jacoco.skip is set.
            """;

    // -Djacoco.haltOnFailure=false -Dcoverage.line.threshold=100, for this constant and the next.
    private static final String CORE_UNDER_THRESHOLD = """
            [INFO] -------------------< es.us.isa.restest:restest-core >-------------------
            [INFO] --- jacoco:0.8.15:check (check) @ restest-core ---
            [INFO] Loading execution data file /checkout/restest-core/target/jacoco.exec
            [INFO] Analyzed bundle 'restest-core' with 155 classes
            [WARNING] Rule violated for bundle restest-core: lines covered ratio is 0.96, but expected minimum is 1.00
            [WARNING] Coverage checks have not been met. See log for details.
            [INFO]
            """;

    private static final String STORE_UNDER_THRESHOLD = """
            [INFO] ------------------< es.us.isa.restest:restest-store >-------------------
            [INFO] --- jacoco:0.8.15:check (check) @ restest-store ---
            [INFO] Loading execution data file /checkout/restest-store/target/jacoco.exec
            [INFO] Analyzed bundle 'restest-store' with 1 classes
            [WARNING] Rule violated for bundle restest-store: lines covered ratio is 0.86, but expected minimum is 1.00
            [WARNING] Coverage checks have not been met. See log for details.
            """;

    // -Dcoverage.line.threshold=90, which fails the build; CI then skips the script.
    private static final String STORE_FAILED_THE_BUILD = """
            [INFO] ------------------< es.us.isa.restest:restest-store >-------------------
            [INFO] --- jacoco:0.8.15:check (check) @ restest-store ---
            [INFO] Loading execution data file /checkout/restest-store/target/jacoco.exec
            [INFO] Analyzed bundle 'restest-store' with 1 classes
            [WARNING] Rule violated for bundle restest-store: lines covered ratio is 0.86, but expected minimum is 0.90
            [INFO] ------------------------------------------------------------------------
            [INFO] BUILD FAILURE
            [INFO] ------------------------------------------------------------------------
            [ERROR] Failed to execute goal org.jacoco:jacoco-maven-plugin:0.8.15:check (check) on project restest-store: Coverage checks have not been met. See log for details. -> [Help 1]
            """;

    // The lines of STORE_TESTS_SKIPPED up to its check, as if no check were bound to the module.
    private static final String STORE_WITHOUT_CHECK = """
            [INFO] ------------------< es.us.isa.restest:restest-store >-------------------
            [INFO] --- surefire:3.5.4:test (default-test) @ restest-store ---
            [INFO] Tests are skipped.
            [INFO]
            [INFO] --- jacoco:0.8.15:report (report) @ restest-store ---
            [INFO] Skipping JaCoCo execution due to missing execution data file.
            [INFO]
            """;

    // The whole reactor, ./mvnw -B -ntp clean verify, with no change.
    private static final String ARCH_TESTS = """
            [INFO] ----------------< es.us.isa.restest:restest-arch-tests >----------------
            [INFO] --- surefire:3.5.4:test (default-test) @ restest-arch-tests ---
            [INFO] Tests run: 196, Failures: 0, Errors: 0, Skipped: 0
            [INFO]
            [INFO] --- jacoco:0.8.15:report (report) @ restest-arch-tests ---
            [INFO] Skipping JaCoCo execution due to missing classes directory.
            [INFO]
            [INFO] --- jacoco:0.8.15:check (check) @ restest-arch-tests ---
            [INFO] Skipping JaCoCo execution due to missing classes directory:/checkout/restest-arch-tests/target/classes
            """;

    private static final String END = """
            [INFO] ------------------------------------------------------------------------
            [INFO] BUILD SUCCESS
            [INFO] ------------------------------------------------------------------------
            """;

    // -Dstyle.color=always, without -B, as cat -v shows it: ^[ stands for the escape character.
    private static final String COLOURED = """
            [^[[1;34mINFO^[[m] ^[[1m--- ^[[0;32mjacoco:0.8.15:check^[[m ^[[1m(check)^[[m @ ^[[36mrestest-core^[[0;1m ---^[[m
            [^[[1;34mINFO^[[m] Loading execution data file /checkout/restest-core/target/jacoco.exec
            [^[[1;34mINFO^[[m] Analyzed bundle 'restest-core' with 155 classes
            [^[[1;34mINFO^[[m] All coverage checks have been met.
            [^[[1;34mINFO^[[m]
            [^[[1;34mINFO^[[m] ^[[1m------------------< ^[[0;36mes.us.isa.restest:restest-store^[[0;1m >-------------------^[[m
            [^[[1;34mINFO^[[m] ^[[1m--- ^[[0;32mjacoco:0.8.15:check^[[m ^[[1m(check)^[[m @ ^[[36mrestest-store^[[0;1m ---^[[m
            [^[[1;34mINFO^[[m] Loading execution data file /checkout/restest-store/target/jacoco.exec
            [^[[1;34mINFO^[[m] Analyzed bundle 'restest-store' with 1 classes
            [^[[1;34mINFO^[[m] All coverage checks have been met.
            [^[[1;34mINFO^[[m] ^[[1m------------------------------------------------------------------------^[[m
            [^[[1;34mINFO^[[m] ^[[1;32mBUILD SUCCESS^[[m
            """;

    private static final String NO_EXECUTION_DATA = "restest-store: production code, and JaCoCo"
            + " did not check its coverage. JaCoCo said: Skipping JaCoCo execution due to missing"
            + " execution data file:/checkout/restest-store/target/jacoco.exec";

    @TempDir
    Path directory;

    static Stream<Arguments> builds_that_leave_restest_store_unchecked() {
        return Stream.of(
                arguments("a surefire argLine without @{argLine}",
                        CORE_CHECKED + STORE_TESTS_RUN_WITHOUT_AGENT + END, NO_EXECUTION_DATA),
                arguments("skipTests in the properties of its POM",
                        CORE_CHECKED + STORE_TESTS_SKIPPED + END, NO_EXECUTION_DATA),
                arguments("skip in the configuration of surefire",
                        CORE_CHECKED + STORE_TESTS_SKIPPED + END, NO_EXECUTION_DATA),
                arguments("-Dmaven.test.skip.exec=true",
                        CORE_TESTS_SKIPPED_EXEC + STORE_TESTS_SKIPPED_EXEC + END,
                        NO_EXECUTION_DATA),
                arguments("-Djacoco.skip=true", CORE_JACOCO_SKIPPED + STORE_JACOCO_SKIPPED + END,
                        "restest-store: production code, and JaCoCo did not check its coverage."
                                + " JaCoCo said: Skipping JaCoCo execution because property"
                                + " jacoco.skip is set."),
                arguments("-Djacoco.haltOnFailure=false and a coverage under its thresholds",
                        CORE_UNDER_THRESHOLD + STORE_UNDER_THRESHOLD + END,
                        "restest-store: production code, and JaCoCo found its coverage under its"
                                + " thresholds without failing the build. JaCoCo said: Coverage"
                                + " checks have not been met. See log for details."),
                arguments("a check that failed the build", CORE_CHECKED + STORE_FAILED_THE_BUILD,
                        "restest-store: production code, and its check of JaCoCo did not say:"
                                + " All coverage checks have been met."),
                arguments("no check bound to it", CORE_CHECKED + STORE_WITHOUT_CHECK + END,
                        "restest-store: production code, and no check of JaCoCo ran in it"));
    }

    @ParameterizedTest(name = "{0}: restest-store is reported, with what JaCoCo said")
    @MethodSource("builds_that_leave_restest_store_unchecked")
    void a_module_jacoco_did_not_check_is_reported_with_what_jacoco_said(String cause, String log,
            String report) throws IOException, InterruptedException {
        Run run = runOnLog(checkout(), log);

        assertThat(run.exitCode()).describedAs(cause).isEqualTo(1);
        assertThat(run.output()).contains(report + "\n");
    }

    @Test
    @DisplayName("a build where restest-core is checked, restest-store has no execution data and"
            + " restest-arch-tests no classes fails, and reports restest-store alone")
    void a_mixed_build_reports_only_the_module_with_production_code_left_unchecked()
            throws IOException, InterruptedException {
        Run run = runOnLog(checkout(), CORE_CHECKED + STORE_TESTS_SKIPPED + ARCH_TESTS + END);

        assertThat(run.exitCode()).isEqualTo(1);
        assertThat(run.output()).contains("checked: restest-core\n");
        assertThat(run.output().lines().filter(line -> !line.startsWith("checked: ")))
                .containsExactly(NO_EXECUTION_DATA);
    }

    @Test
    @DisplayName("a build that checked every module with production code passes, and lists them,"
            + " leaving out restest-arch-tests and a module commented out of the root POM")
    void a_build_that_checked_every_module_with_production_code_passes()
            throws IOException, InterruptedException {
        Run run = runOnLog(checkout(), CORE_CHECKED + STORE_CHECKED + ARCH_TESTS + END);

        assertThat(run.exitCode()).isZero();
        assertThat(run.output()).isEqualTo("checked: restest-core\nchecked: restest-store\n");
    }

    @Test
    @DisplayName("a log written in colour, with the line ends of Windows, is read as a plain one")
    void a_log_in_colour_with_windows_line_ends_is_read_as_a_plain_one()
            throws IOException, InterruptedException {
        String log = COLOURED.replace("^[", ESCAPE).replace("\n", "\r\n");

        Run run = runOnLog(checkout(), log);

        assertThat(run.exitCode()).isZero();
        assertThat(run.output()).isEqualTo("checked: restest-core\nchecked: restest-store\n");
    }

    @Test
    @DisplayName("a module is found in the log by the artifactId of its POM, not by its folder")
    void a_module_is_found_by_its_artifact_id_not_its_folder()
            throws IOException, InterruptedException {
        Path checkout = root("<module>store</module>");
        module(checkout.resolve("store"), "restest-store", "src/main/java");

        Run run = runOnLog(checkout, STORE_CHECKED + END);

        assertThat(run.exitCode()).isZero();
        assertThat(run.output()).isEqualTo("checked: restest-store\n");
    }

    @Test
    @DisplayName("a checkout with no module of production code fails rather than check nothing")
    void a_checkout_with_no_module_of_production_code_fails() throws IOException,
            InterruptedException {
        Path checkout = root("<module>restest-arch-tests</module>");
        moduleWithoutCode(checkout, "restest-arch-tests");

        Run run = runOnLog(checkout, CORE_CHECKED + ARCH_TESTS + END);

        assertThat(run.exitCode()).isEqualTo(1);
        assertThat(run.output()).isEqualTo("check-coverage-checked: found no module with"
                + " production code: it would check nothing\n");
    }

    @Test
    @DisplayName("a log that does not exist fails")
    void a_log_that_does_not_exist_fails() throws IOException, InterruptedException {
        Path missing = directory.resolve("missing.log");

        Run run = runOnFile(checkout(), missing);

        assertThat(run.exitCode()).isEqualTo(1);
        assertThat(run.output()).isEqualTo("check-coverage-checked: no log at " + missing + "\n");
    }

    private record Run(int exitCode, String output) {
    }

    // restest-core and restest-store with production code, restest-arch-tests without, and
    // restest-gen with production code but commented out of the root POM.
    private Path checkout() throws IOException {
        Path checkout = root("<module>restest-core</module>", "<module>restest-store</module>",
                "<!-- <module>restest-gen</module> -->", "<module>restest-arch-tests</module>");
        moduleWithCode(checkout, "restest-core");
        moduleWithCode(checkout, "restest-store");
        moduleWithCode(checkout, "restest-gen");
        moduleWithoutCode(checkout, "restest-arch-tests");
        return checkout;
    }

    private Path root(String... modules) throws IOException {
        Path checkout = Files.createDirectories(directory.resolve("checkout"));
        Files.writeString(checkout.resolve("pom.xml"), "<project>\n"
                + "    <artifactId>restest</artifactId>\n"
                + "    <modules>\n"
                + Stream.of(modules).map(module -> "        " + module + "\n")
                        .collect(Collectors.joining())
                + "    </modules>\n"
                + "</project>\n");
        return checkout;
    }

    // A module whose folder is named as its artifactId, as every module of RESTest is.
    private static void moduleWithCode(Path checkout, String name) throws IOException {
        module(checkout.resolve(name), name, "src/main/java");
    }

    private static void moduleWithoutCode(Path checkout, String name) throws IOException {
        module(checkout.resolve(name), name, "src/test/java");
    }

    // The artifactId of the parent comes first, to catch a script that reads the first one.
    private static void module(Path folder, String artifactId, String sources) throws IOException {
        Files.createDirectories(folder.resolve(sources));
        Files.writeString(folder.resolve("pom.xml"), """
                <project>
                    <parent>
                        <artifactId>restest</artifactId>
                    </parent>
                    <artifactId>%s</artifactId>
                </project>
                """.formatted(artifactId));
    }

    private Run runOnLog(Path checkout, String log) throws IOException, InterruptedException {
        Path file = directory.resolve("verify.log");
        Files.writeString(file, log);
        return runOnFile(checkout, file);
    }

    private Run runOnFile(Path checkout, Path log) throws IOException, InterruptedException {
        Path output = directory.resolve("output.txt");
        Process process = new ProcessBuilder("bash",
                RepositoryRoot.locate().resolve(SCRIPT).toString(), log.toString())
                .directory(checkout.toFile())
                .redirectErrorStream(true)
                .redirectOutput(output.toFile())
                .start();
        boolean ended = process.waitFor(1, TimeUnit.MINUTES);
        if (!ended) {
            process.destroyForcibly();
        }
        assertThat(ended).describedAs(SCRIPT + " had not ended after a minute").isTrue();
        return new Run(process.exitValue(), Files.readString(output));
    }
}
