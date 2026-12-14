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
import static org.assertj.core.api.InstanceOfAssertFactories.STRING;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

class ThresholdRulesTest {

    // What a module POM may configure of PIT; the parent POM configures the rest.
    private static final List<String> PIT_SETTINGS_A_MODULE_MAY_SET = List.of("coverageThreshold");

    // The modules with production code that PIT skips for the cost of their run. Each POM gives
    // the reason and the condition to come back in.
    private static final List<String> EXCLUDED_FOR_COST =
            List.of("restest-gen", "restest-exec", "restest-cli");

    // A value set in a profile would escape the rules on the top-level properties whenever that
    // profile is active.
    private static final List<String> PROPERTIES_ONLY_AT_THE_TOP =
            List.of("skipPitest", "mutation.threshold");

    // The one form of skipPitest the mutation job in ci.yml matches, once XML comments are left
    // out. Maven also reads " true ", TRUE or a CDATA section as a skip.
    private static final String SKIP_AS_THE_MUTATION_JOB_READS_IT = "<skipPitest>true</skipPitest>";

    private static final String POM_NAMESPACE = "http://maven.apache.org/POM/4.0.0";

    @TempDir
    Path root;

    @Test
    @DisplayName("every POM keeps to the threshold policy (ADR-0050)")
    void every_pom_keeps_to_the_threshold_policy() {
        assertThat(violations(RepositoryRoot.locate()))
                .describedAs("PIT is configured in the parent POM; a module may only lower the"
                        + " mutation threshold, in its top-level properties, and skip PIT only when"
                        + " it is excluded for cost in this test, with its reason in its POM")
                .isEmpty();
    }

    @Test
    @DisplayName("a repository shaped as this one breaks no rule")
    void a_repository_shaped_as_this_one_breaks_no_rule() throws IOException {
        repository();

        assertThat(violations(root)).isEmpty();
    }

    @Test
    @DisplayName("a module that sets the mutation threshold in the configuration of PIT is"
            + " reported")
    void a_threshold_in_the_configuration_of_pit_is_reported() throws IOException {
        repository();
        module("restest-core", true, """
                <build><plugins><plugin>
                  <groupId>org.pitest</groupId>
                  <artifactId>pitest-maven</artifactId>
                  <configuration><mutationThreshold>60</mutationThreshold></configuration>
                </plugin></plugins></build>
                """);

        assertThat(violations(root)).singleElement(STRING)
                .contains("restest-core", "<mutationThreshold>");
    }

    @Test
    @DisplayName("a module that skips PIT in the plugin is reported, though no property says so")
    void a_skip_in_the_plugin_is_reported() throws IOException {
        repository();
        module("restest-core", true, """
                <profiles><profile><id>quiet</id><build><pluginManagement><plugins><plugin>
                  <artifactId>pitest-maven</artifactId>
                  <configuration><skip>true</skip></configuration>
                </plugin></plugins></pluginManagement></build></profile></profiles>
                """);

        assertThat(violations(root)).singleElement(STRING)
                .contains("restest-core", "<skip>", "profiles/profile/build/pluginManagement");
    }

    @Test
    @DisplayName("a module that binds PIT to a phase of its own is reported")
    void executions_of_pit_in_a_module_are_reported() throws IOException {
        repository();
        module("restest-oracles", true, """
                <build><plugins><plugin>
                  <artifactId>pitest-maven</artifactId>
                  <executions><execution><phase>none</phase></execution></executions>
                </plugin></plugins></build>
                """);

        assertThat(violations(root)).singleElement(STRING)
                .contains("restest-oracles", "<executions>");
    }

    @Test
    @DisplayName("a mutation threshold equal to the global, above it, or not a number is reported")
    void a_threshold_not_under_the_global_is_reported() throws IOException {
        repository();
        module("restest-core", true, properties("<mutation.threshold>85</mutation.threshold>"));
        module("restest-oracles", true, properties("<mutation.threshold>90</mutation.threshold>"));
        module("restest-arch-tests", false,
                properties("<mutation.threshold>high</mutation.threshold>"));

        assertThat(violations(root)).satisfiesExactlyInAnyOrder(
                violation -> assertThat(violation).contains("restest-core", "85", "under the 85"),
                violation -> assertThat(violation).contains("restest-oracles", "90"),
                violation -> assertThat(violation).contains("restest-arch-tests", "'high'",
                        "not a number"));
    }

    @Test
    @DisplayName("a module with production code that skips PIT and is not excluded for cost is"
            + " reported; one without production code is not")
    void a_skip_outside_the_exclusions_for_cost_is_reported() throws IOException {
        repository();
        module("restest-core", true, properties("<skipPitest>true</skipPitest>"));
        module("restest-arch-tests", false, properties("<skipPitest>true</skipPitest>"));

        assertThat(violations(root)).singleElement(STRING)
                .contains("restest-core", "EXCLUDED_FOR_COST");
    }

    @Test
    @DisplayName("a module excluded for cost that no longer skips PIT is reported, and told to skip"
            + " it or leave the list")
    void an_exclusion_for_cost_that_no_longer_skips_is_reported() throws IOException {
        repository();
        module("restest-exec", true, "");
        module("restest-cli", true, properties("<mutation.threshold>80</mutation.threshold>"));

        assertThat(violations(root)).satisfiesExactlyInAnyOrder(
                violation -> assertThat(violation).contains("restest-exec", "remove the entry"),
                violation -> assertThat(violation).contains("restest-cli", "remove the entry"));
    }

    @Test
    @DisplayName("a module excluded for cost whose skipPitest is written otherwise is told how to"
            + " write it")
    void an_exclusion_for_cost_with_a_skip_written_otherwise_is_told_how_to_write_it()
            throws IOException {
        repository();
        module("restest-exec", true, properties("<skipPitest> true </skipPitest>"));

        assertThat(violations(root)).satisfiesExactlyInAnyOrder(
                violation -> assertThat(violation).contains("restest-exec",
                        "exactly <skipPitest>true</skipPitest>"),
                violation -> assertThat(violation).contains("restest-exec",
                        "does not read it as skipped", "set <skipPitest>true</skipPitest>"));
    }

    @Test
    @DisplayName("skipPitest or a mutation threshold set in a profile is reported")
    void a_property_of_the_policy_in_a_profile_is_reported() throws IOException {
        repository();
        module("restest-core", true, properties("<mutation.threshold>82</mutation.threshold>")
                + """
                <profiles><profile><id>fast</id><properties>
                  <skipPitest>true</skipPitest>
                  <mutation.threshold>10</mutation.threshold>
                </properties></profile></profiles>
                """);

        // The third: the literal in a profile also makes the mutation job leave core out of its
        // check, though Maven would score it while the profile is inactive.
        assertThat(violations(root)).satisfiesExactlyInAnyOrder(
                violation -> assertThat(violation).contains("restest-core", "skipPitest", "fast"),
                violation -> assertThat(violation).contains("restest-core", "mutation.threshold",
                        "fast"),
                violation -> assertThat(violation).contains("restest-core", "EXCLUDED_FOR_COST"));
    }

    @ParameterizedTest(name = "skipPitest written as [{0}] is reported")
    @ValueSource(strings = {" true ", "TRUE", "yes", "false", "\n    true\n", "<![CDATA[true]]>",
        "&#116;rue"})
    void skip_pitest_written_otherwise_than_exactly_true_is_reported(String value)
            throws IOException {
        repository();
        module("restest-core", true, properties("<skipPitest>" + value + "</skipPitest>"));

        assertThat(violations(root)).singleElement(STRING)
                .contains("restest-core", "exactly <skipPitest>true</skipPitest>");
    }

    /**
     * Every break of the policy in the POMs of the repository at {@code root}, one line each,
     * naming its module; empty when every POM keeps to it.
     */
    static List<String> violations(Path root) {
        List<String> violations = new ArrayList<>();
        BigDecimal global =
                number(property(project(root.resolve("pom.xml")), "mutation.threshold"));
        if (global == null) {
            violations.add("pom.xml: mutation.threshold is missing or not a number");
        }
        for (String module : RepositoryRoot.declaredModules(root)) {
            Path pom = root.resolve(module).resolve("pom.xml");
            Element project = project(pom);
            pitBlocks(module, project, violations);
            threshold(module, project, global, violations);
            skipForm(module, project, pom, violations);
            // Production code is src/main/java, as the mutation job reads it, and not the absence
            // from VERIFICATION_ONLY_MODULES: a module with it is gated unless it skips.
            boolean production = Files.isDirectory(root.resolve(module).resolve("src/main/java"));
            if (production && mutationJobLeavesOut(pom) && !EXCLUDED_FOR_COST.contains(module)) {
                violations.add(module + ": has production code and the mutation job leaves it out"
                        + " of its check, but it is not in EXCLUDED_FOR_COST");
            }
            profileProperties(module, project, violations);
        }
        for (String module : EXCLUDED_FOR_COST) {
            Path pom = root.resolve(module).resolve("pom.xml");
            if (!Files.isRegularFile(pom) || !mutationJobLeavesOut(pom)) {
                violations.add(module + ": is in EXCLUDED_FOR_COST but the mutation job does not"
                        + " read it as skipped; set " + SKIP_AS_THE_MUTATION_JOB_READS_IT
                        + " in its top-level properties, or remove the entry if it is to be"
                        + " scored");
            }
        }
        return violations;
    }

    // Every pitest-maven block counts, in a profile or in pluginManagement too: a skip or a
    // narrower target written there would leave the gate as surely as one in build/plugins.
    private static void pitBlocks(String module, Element project, List<String> violations) {
        NodeList plugins = project.getElementsByTagName("plugin");
        for (int i = 0; i < plugins.getLength(); i++) {
            Element plugin = (Element) plugins.item(i);
            if (!"pitest-maven".equals(text(child(plugin, "artifactId")))) {
                continue;
            }
            String where = path(plugin);
            if (child(plugin, "executions") != null) {
                violations.add(module + ": the pitest-maven block in " + where + " declares"
                        + " <executions>; the mutation profile of the parent POM binds PIT");
            }
            for (Element setting : children(child(plugin, "configuration"))) {
                if (!PIT_SETTINGS_A_MODULE_MAY_SET.contains(setting.getTagName())) {
                    violations.add(module + ": the pitest-maven block in " + where + " sets <"
                            + setting.getTagName() + ">; a module POM may set only "
                            + PIT_SETTINGS_A_MODULE_MAY_SET + ", and the parent POM the rest");
                }
            }
        }
    }

    private static void threshold(String module, Element project, BigDecimal global,
            List<String> violations) {
        String value = property(project, "mutation.threshold");
        if (value == null) {
            return;
        }
        BigDecimal threshold = number(value);
        if (threshold == null) {
            violations.add(module + ": mutation.threshold '" + value + "' is not a number");
        } else if (global != null && threshold.compareTo(global) >= 0) {
            violations.add(module + ": mutation.threshold " + value + " is not under the "
                    + global.toPlainString() + " of the parent POM, which it would only repeat or"
                    + " raise");
        }
    }

    private static void profileProperties(String module, Element project,
            List<String> violations) {
        for (Element profile : children(child(project, "profiles"))) {
            for (Element property : children(child(profile, "properties"))) {
                if (PROPERTIES_ONLY_AT_THE_TOP.contains(property.getTagName())) {
                    violations.add(module + ": sets " + property.getTagName() + " in the profile "
                            + text(child(profile, "id")) + "; a module POM sets it only in its"
                            + " top-level <properties>");
                }
            }
        }
    }

    // Whether the mutation job leaves the module out of its check: the literal anywhere outside a
    // comment, a profile included, where Maven alone would not skip PIT.
    private static boolean mutationJobLeavesOut(Path pom) {
        return RepositoryRoot.readWithoutComments(pom).contains(SKIP_AS_THE_MUTATION_JOB_READS_IT);
    }

    // Maven trims the value and PIT reads it without regard to case, so only the literal element
    // makes the mutation job and Maven agree on whether a module is scored.
    private static void skipForm(String module, Element project, Path pom,
            List<String> violations) {
        Element skip = child(child(project, "properties"), "skipPitest");
        if (skip != null && !(skip.getTextContent().equals("true") && mutationJobLeavesOut(pom))) {
            violations.add(module + ": writes skipPitest otherwise than exactly "
                    + SKIP_AS_THE_MUTATION_JOB_READS_IT + ", the one form Maven and the mutation"
                    + " job both read as a skip");
        }
    }

    private static String property(Element project, String name) {
        return text(child(child(project, "properties"), name));
    }

    private static BigDecimal number(String value) {
        if (value == null) {
            return null;
        }
        try {
            return new BigDecimal(value);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static Element project(Path pom) {
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            return factory.newDocumentBuilder().parse(pom.toFile()).getDocumentElement();
        } catch (Exception e) {
            throw new IllegalStateException("Could not read " + pom, e);
        }
    }

    private static Element child(Element parent, String name) {
        for (Element element : children(parent)) {
            if (element.getTagName().equals(name)) {
                return element;
            }
        }
        return null;
    }

    private static List<Element> children(Element parent) {
        List<Element> elements = new ArrayList<>();
        if (parent == null) {
            return elements;
        }
        for (Node node = parent.getFirstChild(); node != null; node = node.getNextSibling()) {
            if (node instanceof Element element) {
                elements.add(element);
            }
        }
        return elements;
    }

    private static String text(Element element) {
        return element == null ? null : element.getTextContent().trim();
    }

    // Where a block sits, as the elements above it: build/plugins, or profiles/profile/build/....
    private static String path(Element element) {
        List<String> names = new ArrayList<>();
        for (Node node = element.getParentNode(); node instanceof Element parent
                && parent.getParentNode() instanceof Element; node = parent.getParentNode()) {
            names.addFirst(parent.getTagName());
        }
        return String.join("/", names);
    }

    // The shape of this repository: a global of 85, a lower threshold in core, PIT skipped in the
    // three modules excluded for cost, the coverage threshold of oracles, and a module of tests.
    private void repository() throws IOException {
        Files.writeString(root.resolve("pom.xml"), """
                <project xmlns="%s">
                  <modules>
                    <module>restest-core</module>
                    <module>restest-gen</module>
                    <module>restest-exec</module>
                    <module>restest-oracles</module>
                    <module>restest-cli</module>
                    <!-- <module>restest-old</module> -->
                    <module>restest-arch-tests</module>
                  </modules>
                  <properties>
                    <mutation.threshold>85</mutation.threshold>
                  </properties>
                </project>
                """.formatted(POM_NAMESPACE));
        module("restest-core", true, properties("<mutation.threshold>82</mutation.threshold>"));
        module("restest-gen", true, properties("""
                <skipPitest>true</skipPitest>
                <mutation.threshold>81</mutation.threshold>
                """));
        module("restest-exec", true, properties("<skipPitest>true</skipPitest>"));
        module("restest-cli", true, properties("<skipPitest>true</skipPitest>"));
        module("restest-oracles", true, """
                <build><plugins><plugin>
                  <groupId>org.pitest</groupId>
                  <artifactId>pitest-maven</artifactId>
                  <configuration><coverageThreshold>90</coverageThreshold></configuration>
                </plugin></plugins></build>
                """);
        module("restest-arch-tests", false, "");
    }

    private void module(String name, boolean production, String content) throws IOException {
        Path module = Files.createDirectories(root.resolve(name));
        if (production) {
            Files.createDirectories(module.resolve("src/main/java"));
        }
        Files.writeString(module.resolve("pom.xml"),
                "<project xmlns=\"" + POM_NAMESPACE + "\">\n" + content + "</project>\n");
    }

    private static String properties(String content) {
        return "<properties>\n" + content + "\n</properties>\n";
    }
}
