package io.restest.arch;

import static org.assertj.core.api.Assertions.assertThat;

import com.puppycrawl.tools.checkstyle.api.Configuration;
import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

class TestCheckRulesTest {

    private static final Path ROOT = RepositoryRoot.locate();

    private static final Path CHECKS_OF_TESTS = ROOT.resolve("config/checkstyle/checkstyle-tests.xml");

    private static final Path CHECKS_OF_PRODUCTION = ROOT.resolve("config/checkstyle/checkstyle.xml");

    // Files that break a rule on purpose. They are resources, so the build does not check them.
    private static final Path PLANTED = ROOT.resolve("restest-arch-tests/src/test/resources/test-checks");

    // A planted line ends with the rules it breaks, as "// expect: testMethodName parameterNumber".
    private static final Pattern EXPECTED_RULES = Pattern.compile("// expect: (.+)$");

    // The checks of checkstyle.xml that C16 leaves out: C8 replaces the three on Javadoc, and the
    // permanent exceptions name production files.
    private static final Set<String> NOT_KEPT_IN_TESTS = Set.of("MissingJavadocType",
            "InvalidJavadocPosition", "MatchXpath#privateJavadoc", "SuppressionXpathSingleFilter");

    // The id tells two copies of a check apart, and the language fixes the message of a long line;
    // neither changes what a check reports.
    private static final Set<String> SETTINGS_THAT_MAY_DIFFER = Set.of("id", "localeLanguage");

    @Test
    void every_planted_breach_is_reported_on_its_line_with_its_rule() {
        List<File> files = planted("Comments.java", "Annotations.java", "DisplayNames.java");

        assertThat(findings(files)).containsExactlyInAnyOrderElementsOf(expected(files));
    }

    @Test
    void a_slash_and_a_star_outside_a_comment_are_no_comment() {
        assertThat(findings(planted("CommentLookalikes.java"))).isEmpty();
    }

    @Test
    void a_long_parameterised_test_a_complex_constructor_and_a_long_test_name_pass() {
        assertThat(findings(planted("Accepted.java"))).isEmpty();
    }

    @Test
    void a_check_kept_in_tests_has_the_settings_it_has_in_production() {
        List<Configuration> production = CheckstyleAudit.checksOf(load(CHECKS_OF_PRODUCTION));
        List<Configuration> tests = CheckstyleAudit.checksOf(load(CHECKS_OF_TESTS));

        assertThat(production.stream()
                .filter(check -> !NOT_KEPT_IN_TESTS.contains(key(check)))
                .filter(check -> tests.stream().noneMatch(candidate -> keeps(check, candidate)))
                .map(check -> key(check) + " " + settings(check)))
                .describedAs("checks of %s that %s does not have with the same settings",
                        ROOT.relativize(CHECKS_OF_PRODUCTION), ROOT.relativize(CHECKS_OF_TESTS))
                .isEmpty();
    }

    // Errors and warnings alike, each as "File.java:12 rule".
    private static List<String> findings(List<File> files) {
        return CheckstyleAudit.run(load(CHECKS_OF_TESTS), files).stream()
                .map(finding -> finding.file().getFileName() + ":" + finding.line() + " " + finding.rule())
                .toList();
    }

    private static List<String> expected(List<File> files) {
        List<String> expected = new ArrayList<>();
        for (File file : files) {
            List<String> lines = RepositoryRoot.read(file.toPath()).lines().toList();
            for (int index = 0; index < lines.size(); index++) {
                Matcher rules = EXPECTED_RULES.matcher(lines.get(index));
                int line = index + 1;
                if (rules.find()) {
                    Stream.of(rules.group(1).trim().split("\\s+"))
                            .forEach(rule -> expected.add(file.getName() + ":" + line + " " + rule));
                }
            }
        }
        return expected;
    }

    // Without the property that names a list, the configuration lets no finding pass.
    private static Configuration load(Path configuration) {
        return CheckstyleAudit.load(configuration, new Properties());
    }

    private static List<File> planted(String... names) {
        return Stream.of(names).map(name -> PLANTED.resolve(name).toFile()).toList();
    }

    private static boolean keeps(Configuration production, Configuration test) {
        String id = CheckstyleAudit.setting(production, "id");
        return production.getName().equals(test.getName())
                && (id == null || id.equals(CheckstyleAudit.setting(test, "id")))
                && settings(production).equals(settings(test));
    }

    private static String key(Configuration check) {
        String id = CheckstyleAudit.setting(check, "id");
        return id == null ? check.getName() : check.getName() + "#" + id;
    }

    private static Map<String, String> settings(Configuration check) {
        Map<String, String> settings = new TreeMap<>(check.getMessages());
        for (String name : check.getPropertyNames()) {
            if (!SETTINGS_THAT_MAY_DIFFER.contains(name)) {
                settings.put(name, CheckstyleAudit.setting(check, name));
            }
        }
        return settings;
    }
}
