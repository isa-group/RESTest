package io.restest.arch;

import static org.assertj.core.api.Assertions.assertThat;

import com.puppycrawl.tools.checkstyle.Checker;
import com.puppycrawl.tools.checkstyle.ConfigurationLoader;
import com.puppycrawl.tools.checkstyle.DefaultConfiguration;
import com.puppycrawl.tools.checkstyle.PropertiesExpander;
import com.puppycrawl.tools.checkstyle.XpathFileGeneratorAstFilter;
import com.puppycrawl.tools.checkstyle.api.AuditEvent;
import com.puppycrawl.tools.checkstyle.api.AuditListener;
import com.puppycrawl.tools.checkstyle.api.CheckstyleException;
import com.puppycrawl.tools.checkstyle.api.Configuration;
import com.puppycrawl.tools.checkstyle.api.SeverityLevel;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;
import net.sourceforge.pmd.cpd.CPDConfiguration;
import net.sourceforge.pmd.cpd.CpdAnalysis;
import net.sourceforge.pmd.cpd.Mark;
import org.junit.jupiter.api.Test;

class TestCheckRulesTest {

    private static final Path ROOT = RepositoryRoot.locate();

    private static final Path CHECKS_OF_TESTS = ROOT.resolve("config/checkstyle/checkstyle-tests.xml");

    private static final Path CHECKS_OF_PRODUCTION = ROOT.resolve("config/checkstyle/checkstyle.xml");

    private static final Path EXCEPTIONS = ROOT.resolve("config/checkstyle/exceptions-in-tests");

    // What the build gives the property that names the list of a module, here for any module.
    private static final String LIST_OF_A_MODULE = EXCEPTIONS.resolve("module.xml").toString();

    private static final Path COPIES = ROOT.resolve("config/cpd/copies-in-tests.txt");

    // The size of copy that ADR-0049 refuses, and that the build gives CPD.
    private static final int COPY_TOKENS = 100;

    private static final Path PLANTED = ROOT.resolve("restest-arch-tests/src/test/resources/test-checks");

    // The checks of checkstyle.xml that C16 leaves out: C8 replaces the three on Javadoc, and the
    // permanent exceptions name production files.
    private static final Set<String> NOT_KEPT_IN_TESTS = Set.of("MissingJavadocType",
            "InvalidJavadocPosition", "MatchXpath#privateJavadoc", "SuppressionXpathSingleFilter");

    // The id tells two copies of a check apart, and the language fixes the message an entry for a
    // long line matches; neither changes what a check reports.
    private static final Set<String> SETTINGS_THAT_MAY_DIFFER = Set.of("id", "localeLanguage");

    private static final Pattern FOUND_LENGTH = Pattern.compile("\\(found ([0-9,]+)\\)");

    @Test
    void every_planted_breach_is_reported_with_its_line_and_rule() {
        List<String> findings = audit(planted("Comments.java", "Annotations.java", "DisplayNames.java"))
                .stream().map(Finding::summary).toList();

        assertThat(findings).containsExactlyInAnyOrder(
                "Comments.java:3 blockComment",
                "Comments.java:8 blockComment",
                "Comments.java:12 blockComment",
                "Annotations.java:12 testMethodName",
                "Annotations.java:11 testComplexity",
                "Annotations.java:12 supportParameterNumber",
                "Annotations.java:25 testMethodName",
                "Annotations.java:24 testComplexity",
                "Annotations.java:25 supportParameterNumber",
                "Annotations.java:38 testMethodName",
                "Annotations.java:37 testComplexity",
                "Annotations.java:51 testMethodName",
                "Annotations.java:50 testComplexity",
                "Annotations.java:64 testMethodName",
                "Annotations.java:63 testComplexity",
                "Annotations.java:64 supportParameterNumber",
                "Annotations.java:77 testMethodName",
                "Annotations.java:76 testComplexity",
                "Annotations.java:77 supportParameterNumber",
                "Annotations.java:90 testMethodName",
                "Annotations.java:89 testComplexity",
                "Annotations.java:90 supportParameterNumber",
                "Annotations.java:103 testMethodName",
                "Annotations.java:102 testComplexity",
                "Annotations.java:103 supportParameterNumber",
                "Annotations.java:116 testMethodName",
                "Annotations.java:115 testComplexity",
                "Annotations.java:116 supportParameterNumber",
                "Annotations.java:129 testMethodName",
                "Annotations.java:128 testComplexity",
                "Annotations.java:129 supportParameterNumber",
                "Annotations.java:141 supportParameterNumber",
                "Annotations.java:153 supportMethodName",
                "DisplayNames.java:10 displayName",
                "DisplayNames.java:15 displayName",
                "DisplayNames.java:20 displayName");
    }

    @Test
    void a_slash_and_a_star_outside_a_comment_are_no_comment() {
        assertThat(audit(planted("CommentLookalikes.java"))).isEmpty();
    }

    @Test
    void a_long_parameterised_test_a_complexity_of_five_and_a_long_test_name_pass() {
        assertThat(audit(planted("Accepted.java"))).isEmpty();
    }

    @Test
    void the_exceptions_of_each_module_name_every_error_in_its_tests_once() {
        List<String> modules = RepositoryRoot.declaredModules(ROOT);
        List<String> differences = new ArrayList<>(listsToDelete(modules));
        for (String module : modules) {
            Path list = EXCEPTIONS.resolve(module + ".xml");
            List<String> expected = audit(testSources(module)).stream()
                    .filter(finding -> finding.severity() == SeverityLevel.ERROR)
                    .map(TestCheckRulesTest::entry)
                    .sorted()
                    .toList();
            List<String> listed = exceptionEntries(list);
            minus(listed, expected).forEach(line -> differences.add("delete from " + ROOT.relativize(list)
                    + ", since its finding is gone or another line names it:\n" + line));
            minus(expected, listed).forEach(line -> differences.add("not in " + ROOT.relativize(list)
                    + ", so fix the finding, since a list only shrinks:\n" + line));
        }

        assertThat(String.join("\n", differences))
                .describedAs("each list names every error in the tests of its module, once each")
                .isEmpty();
    }

    @Test
    void the_list_of_copies_names_every_copy_once() {
        List<String> expected = RepositoryRoot.declaredModules(ROOT).stream()
                .flatMap(module -> copies(ROOT.resolve(module)).stream())
                .toList();
        List<String> listed = RepositoryRoot.read(COPIES).lines().filter(line -> !line.startsWith("#")).toList();
        List<String> differences = new ArrayList<>();
        minus(listed, expected).forEach(line -> differences.add("delete from " + ROOT.relativize(COPIES)
                + ", since its copy is gone or another line names it:\n" + line));
        minus(expected, listed).forEach(line -> differences.add("not in " + ROOT.relativize(COPIES)
                + ", so remove the copy, since the list only shrinks:\n" + line));

        assertThat(String.join("\n", differences))
                .describedAs("the list names every copy of %s tokens or more, once each", COPY_TOKENS)
                .isEmpty();
    }

    @Test
    void a_check_kept_in_tests_has_the_settings_it_has_in_production() {
        List<Configuration> production = modules(load(CHECKS_OF_PRODUCTION));
        List<Configuration> tests = modules(load(CHECKS_OF_TESTS));

        assertThat(production.stream()
                .filter(check -> !NOT_KEPT_IN_TESTS.contains(key(check)))
                .filter(check -> tests.stream().noneMatch(candidate -> keeps(check, candidate)))
                .map(check -> key(check) + " " + settings(check)))
                .describedAs("checks of %s that %s does not have with the same settings",
                        ROOT.relativize(CHECKS_OF_PRODUCTION), ROOT.relativize(CHECKS_OF_TESTS))
                .isEmpty();
    }

    record Finding(Path file, int line, String check, String id, SeverityLevel severity,
            String message, String query) {

        String rule() {
            return id == null ? check : id;
        }

        String summary() {
            return file.getFileName() + ":" + line + " " + rule();
        }
    }

    // XpathFileGeneratorAstFilter keeps the query of each finding in a static map, which two
    // audits at once would share.
    private static synchronized List<Finding> audit(List<File> files) {
        List<Finding> findings = new ArrayList<>();
        Checker checker = new Checker();
        try {
            checker.setModuleClassLoader(Checker.class.getClassLoader());
            checker.configure(withoutTheExceptions(load(CHECKS_OF_TESTS)));
            checker.addListener(new Collector(findings));
            checker.process(files);
        } catch (CheckstyleException e) {
            throw new IllegalStateException("Checkstyle could not run " + CHECKS_OF_TESTS, e);
        } finally {
            checker.destroy();
        }
        return findings;
    }

    private static DefaultConfiguration load(Path configuration) {
        Properties properties = new Properties();
        properties.setProperty("checkstyle.exceptions.file", LIST_OF_A_MODULE);
        try {
            return (DefaultConfiguration) ConfigurationLoader.loadConfiguration(configuration.toString(),
                    new PropertiesExpander(properties));
        } catch (CheckstyleException e) {
            throw new IllegalStateException("Could not read " + configuration, e);
        }
    }

    // The two filters that read the list go, and the filter that writes the query of each
    // finding comes in, as Checkstyle's own -g does.
    private static DefaultConfiguration withoutTheExceptions(DefaultConfiguration checker) {
        int removed = 0;
        for (Configuration module : checker.getChildren()) {
            if (readsTheExceptions(module, "SuppressionFilter")) {
                checker.removeChild(module);
                removed++;
            }
            if (module.getName().equals("TreeWalker")) {
                DefaultConfiguration treeWalker = (DefaultConfiguration) module;
                for (Configuration filter : treeWalker.getChildren()) {
                    if (readsTheExceptions(filter, "SuppressionXpathFilter")) {
                        treeWalker.removeChild(filter);
                        removed++;
                    }
                }
                treeWalker.addChild(new DefaultConfiguration(XpathFileGeneratorAstFilter.class.getName()));
            }
        }
        if (removed != 2) {
            throw new IllegalStateException(CHECKS_OF_TESTS + " should read the list of a module"
                    + " through one SuppressionFilter and one SuppressionXpathFilter, and has " + removed);
        }
        return checker;
    }

    private static boolean readsTheExceptions(Configuration module, String filter) {
        return module.getName().equals(filter) && LIST_OF_A_MODULE.equals(setting(module, "file"));
    }

    private record Collector(List<Finding> findings) implements AuditListener {

        @Override
        public void addError(AuditEvent event) {
            String source = event.getSourceName();
            String check = source.substring(source.lastIndexOf('.') + 1).replaceFirst("Check$", "");
            findings.add(new Finding(Path.of(event.getFileName()), event.getLine(), check,
                    event.getModuleId(), event.getSeverityLevel(), event.getMessage(),
                    XpathFileGeneratorAstFilter.findCorrespondingXpathQuery(event)));
        }

        @Override
        public void addException(AuditEvent event, Throwable throwable) {
            throw new IllegalStateException("Checkstyle failed on " + event.getFileName(), throwable);
        }

        @Override
        public void auditStarted(AuditEvent event) {
        }

        @Override
        public void auditFinished(AuditEvent event) {
        }

        @Override
        public void fileStarted(AuditEvent event) {
        }

        @Override
        public void fileFinished(AuditEvent event) {
        }
    }

    // The line of the list that names a finding. A finding of the syntax tree is named by the
    // path to its element, a line too long by its length, and any other finding by its file.
    private static String entry(Finding finding) {
        String files = "files=\"" + filesPattern(ROOT.relativize(finding.file())) + "\" ";
        String rule = finding.id() == null ? "checks=\"" + finding.check() + "\"" : "id=\"" + finding.id() + "\"";
        if (finding.query() != null) {
            String query = finding.query().replace(" | \n", " | ");
            return "  <suppress-xpath " + files + rule + " query=\"" + xml(query) + "\"/>";
        }
        Matcher length = FOUND_LENGTH.matcher(finding.message());
        if (finding.check().equals("LineLength") && length.find()) {
            return "  <suppress " + files + rule + " message=\"\\(found " + length.group(1) + "\\)\"/>";
        }
        return "  <suppress " + files + rule + "/>";
    }

    // The path from the root of the repository, as a regular expression that holds on Windows too.
    private static String filesPattern(Path relative) {
        StringBuilder pattern = new StringBuilder();
        for (Path part : relative) {
            pattern.append("[/\\\\]").append(part.toString().replaceAll("([\\\\.\\[\\]{}()*+?^$|])", "\\\\$1"));
        }
        return pattern.append('$').toString();
    }

    private static String xml(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace("\"", "&quot;");
    }

    // Every line between the tags of the root element is an entry, so that a line is an entry.
    // A module without a list has no exception.
    private static List<String> exceptionEntries(Path list) {
        if (!Files.exists(list)) {
            return List.of();
        }
        List<String> lines = RepositoryRoot.read(list).lines().toList();
        int start = lines.indexOf("<suppressions>");
        int end = lines.indexOf("</suppressions>");
        if (start < 0 || end != lines.size() - 1) {
            throw new IllegalStateException(list + " should hold <suppressions> on a line of its"
                    + " own, and end with </suppressions> on its last line");
        }
        return lines.subList(start + 1, end);
    }

    // A list goes with its last entry, and only a module of the build has one.
    private static List<String> listsToDelete(List<String> modules) {
        try (Stream<Path> lists = Files.list(EXCEPTIONS)) {
            return lists.filter(list -> !modules.contains(list.getFileName().toString().replaceFirst("\\.xml$", ""))
                            || exceptionEntries(list).isEmpty())
                    .map(list -> "delete " + ROOT.relativize(list) + ", since it names no module or no finding")
                    .toList();
        } catch (IOException e) {
            throw new IllegalStateException("Could not list " + EXCEPTIONS, e);
        }
    }

    // What is in the first list and not in the second, counting repeats.
    private static List<String> minus(List<String> from, List<String> taken) {
        Map<String, Integer> left = new HashMap<>();
        taken.forEach(line -> left.merge(line, 1, Integer::sum));
        List<String> rest = new ArrayList<>();
        for (String line : from) {
            if (left.getOrDefault(line, 0) > 0) {
                left.merge(line, -1, Integer::sum);
            } else {
                rest.add(line);
            }
        }
        return rest;
    }

    private static List<File> planted(String... names) {
        return Stream.of(names).map(name -> PLANTED.resolve(name).toFile()).toList();
    }

    private static List<File> testSources(String module) {
        Path sources = ROOT.resolve(module).resolve("src/test/java");
        if (!Files.isDirectory(sources)) {
            return List.of();
        }
        try (Stream<Path> walk = Files.walk(sources)) {
            return walk.filter(path -> path.toString().endsWith(".java")).map(Path::toFile).toList();
        } catch (IOException e) {
            throw new IllegalStateException("Could not read " + sources, e);
        }
    }

    // The copies of a module, main and test code together, as the build gives them to CPD. A line
    // names the file of each place of a copy, by its package and name with dots, so a third place
    // changes the line; the build reads the line as the set of its files.
    private static List<String> copies(Path module) {
        List<Path> roots = Stream.of("src/main/java", "src/test/java").map(module::resolve)
                .filter(Files::isDirectory).toList();
        CPDConfiguration configuration = new CPDConfiguration();
        configuration.setMinimumTileSize(COPY_TOKENS);
        configuration.setOnlyRecognizeLanguage(configuration.getLanguageRegistry().getLanguageById("java"));
        configuration.setSourceEncoding(StandardCharsets.UTF_8);
        roots.forEach(configuration::addInputPath);
        List<String> copies = new ArrayList<>();
        try (CpdAnalysis analysis = CpdAnalysis.create(configuration)) {
            analysis.performAnalysis(report -> report.getMatches().forEach(match -> copies.add(
                    StreamSupport.stream(match.spliterator(), false)
                            .map(mark -> sourceName(mark, roots))
                            .sorted().collect(Collectors.joining(",")))));
        } catch (IOException e) {
            throw new IllegalStateException("CPD could not read " + module, e);
        }
        return copies;
    }

    private static String sourceName(Mark mark, List<Path> roots) {
        Path file = Path.of(mark.getLocation().getFileId().getAbsolutePath());
        Path root = roots.stream().filter(file::startsWith).findFirst()
                .orElseThrow(() -> new IllegalStateException(file + " is in no source folder of its module"));
        return root.relativize(file).toString().replace(File.separatorChar, '.');
    }

    private static List<Configuration> modules(Configuration module) {
        List<Configuration> modules = new ArrayList<>(List.of(module));
        for (Configuration child : module.getChildren()) {
            modules.addAll(modules(child));
        }
        return modules;
    }

    private static boolean keeps(Configuration production, Configuration test) {
        String id = setting(production, "id");
        return production.getName().equals(test.getName())
                && (id == null || id.equals(setting(test, "id")))
                && settings(production).equals(settings(test));
    }

    private static String key(Configuration module) {
        String id = setting(module, "id");
        return id == null ? module.getName() : module.getName() + "#" + id;
    }

    private static Map<String, String> settings(Configuration module) {
        Map<String, String> settings = new TreeMap<>(module.getMessages());
        for (String name : module.getPropertyNames()) {
            if (!SETTINGS_THAT_MAY_DIFFER.contains(name)) {
                settings.put(name, setting(module, name));
            }
        }
        return settings;
    }

    private static String setting(Configuration module, String name) {
        try {
            return List.of(module.getPropertyNames()).contains(name) ? module.getProperty(name) : null;
        } catch (CheckstyleException e) {
            throw new IllegalStateException("Could not read " + name + " of " + module.getName(), e);
        }
    }
}
