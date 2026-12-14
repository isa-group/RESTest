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

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

@DisabledOnOs(value = OS.WINDOWS,
        disabledReason = "dist/central.sh runs on Linux and macOS, as CI and the release run it")
class CentralLayoutTest {

    private static final String VERSION = "9.9.9";

    private static final String ESCAPE = "\u001b";

    // A line maven-dependency-plugin writes into the list when Maven runs in a terminal.
    private static final String COLOURED = "   org.yaml:snakeyaml:jar:2.6:compile" + ESCAPE
            + "[36m -- module org.yaml.snakeyaml" + ESCAPE + "[m";

    // The stub mvnw's exit code. The script runs Maven only once it has written the POMs, so a run
    // that ends with this code got past every check before that.
    private static final int REACHED_MAVEN = 42;

    @TempDir
    Path directory;

    @Test
    @DisplayName("a list of libraries holding Maven's colour codes is refused before the output"
            + " folder is touched, with the file, the line, the line made visible and the command"
            + " that builds it right")
    void a_list_holding_colour_codes_is_refused_before_the_output_folder_is_touched()
            throws IOException, InterruptedException {
        Path checkout = checkout(COLOURED);
        Path earlier = checkout.resolve("target/central/maven-central/earlier-layout.txt");
        Files.createDirectories(earlier.getParent());
        Files.writeString(earlier, "");

        Run run = layOut(checkout);

        assertThat(run.exitCode()).isEqualTo(1);
        assertThat(run.output()).contains(
                "dist/central.sh: restest-core/target/runtime-dependencies.txt holds a control"
                        + " character, at line 3,",
                "    org.yaml:snakeyaml:jar:2.6:compile^[[36m -- module org.yaml.snakeyaml^[[m\n",
                "colour codes",
                "    ./mvnw -q --batch-mode package -Pcentral -DskipTests -pl restest-cli -am\n");
        assertThat(earlier).exists();
        assertThat(poms(checkout)).isEmpty();
    }

    @Test
    @DisplayName("a list of libraries without control characters gets its POM written, scope"
            + " included, and the run goes on to Maven")
    void a_list_without_control_characters_gets_its_pom_and_the_run_goes_on_to_maven()
            throws IOException, InterruptedException {
        Path checkout = checkout(COLOURED.replace(ESCAPE + "[36m", "").replace(ESCAPE + "[m", ""));

        Run run = layOut(checkout);

        assertThat(run.exitCode()).isEqualTo(REACHED_MAVEN);
        assertThat(run.output()).doesNotContain("dist/central.sh:");
        assertThat(checkout.resolve("target/central/maven-central/es/us/isa/restest/restest-core/"
                + VERSION + "/restest-core-" + VERSION + ".pom"))
                .content()
                .contains("      <artifactId>snakeyaml</artifactId>\n",
                        "      <scope>compile</scope>\n")
                .doesNotContain(ESCAPE);
    }

    private record Run(int exitCode, String output) {
    }

    // restest-cli, which runs with restest-core, and restest-core, whose list holds the given line:
    // not restest-cli's, which the script reads first, to show that every list is checked. And a
    // stub mvnw, so that nothing reaches the network.
    private Path checkout(String coreLibrary) throws IOException {
        Path checkout = directory.resolve("checkout");
        Files.createDirectories(checkout.resolve("dist"));
        for (String script : List.of("dist/central.sh", "dist/version.sh")) {
            Path copy = checkout.resolve(script);
            Files.copy(RepositoryRoot.locate().resolve(script), copy);
            executable(copy);
        }
        executable(Files.writeString(checkout.resolve("mvnw"),
                "#!/bin/sh\nexit " + REACHED_MAVEN + "\n"));
        Files.writeString(checkout.resolve("pom.xml"),
                "<project>\n    <version>" + VERSION + "</version>\n</project>\n");
        module(checkout, "restest-cli",
                "   es.us.isa.restest:restest-core:jar:" + VERSION
                        + ":compile -- module io.restest.core",
                "   org.yaml:snakeyaml:jar:2.6:compile -- module org.yaml.snakeyaml");
        Files.createDirectories(checkout.resolve("restest-cli/target/lib"));
        module(checkout, "restest-core", coreLibrary);
        return checkout;
    }

    private static void executable(Path file) throws IOException {
        Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rwxr-xr-x"));
    }

    private static void module(Path checkout, String name, String... libraries)
            throws IOException {
        Path target = Files.createDirectories(checkout.resolve(name).resolve("target"));
        for (String suffix : List.of(".jar", "-sources.jar", "-javadoc.jar")) {
            Files.createFile(target.resolve(name + "-" + VERSION + suffix));
        }
        Files.writeString(target.resolve("flattened-pom.xml"), """
                <?xml version="1.0" encoding="UTF-8"?>
                <project xmlns="http://maven.apache.org/POM/4.0.0">
                  <modelVersion>4.0.0</modelVersion>
                  <groupId>es.us.isa.restest</groupId>
                  <artifactId>%s</artifactId>
                  <version>%s</version>
                  <name>%s</name>
                </project>
                """.formatted(name, VERSION, name));
        Files.writeString(target.resolve("runtime-dependencies.txt"),
                "\nThe following files have been resolved:\n"
                        + String.join("\n", libraries) + "\n");
    }

    private Run layOut(Path checkout) throws IOException, InterruptedException {
        Path output = directory.resolve("output.txt");
        Process process = new ProcessBuilder("sh", "dist/central.sh", "target/central")
                .directory(checkout.toFile())
                .redirectErrorStream(true)
                .redirectOutput(output.toFile())
                .start();
        boolean ended = process.waitFor(1, TimeUnit.MINUTES);
        if (!ended) {
            process.destroyForcibly();
        }
        assertThat(ended).describedAs("dist/central.sh had not ended after a minute").isTrue();
        return new Run(process.exitValue(), Files.readString(output));
    }

    private static List<Path> poms(Path checkout) throws IOException {
        try (Stream<Path> files = Files.walk(checkout.resolve("target/central"))) {
            return files.filter(file -> file.toString().endsWith(".pom")).toList();
        }
    }
}
