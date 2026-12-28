package io.restest.arch;

import static org.assertj.core.api.Assertions.assertThat;

import com.puppycrawl.tools.checkstyle.DefaultConfiguration;
import com.puppycrawl.tools.checkstyle.XpathFileGeneratorAstFilter;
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
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;
import net.sourceforge.pmd.cpd.CPDConfiguration;
import net.sourceforge.pmd.cpd.CpdAnalysis;
import net.sourceforge.pmd.cpd.Mark;
import org.junit.jupiter.api.Test;

class TemporaryExceptionsTest {

    private static final Path ROOT = RepositoryRoot.locate();

    private static final Path CHECKS_OF_TESTS = ROOT.resolve("config/checkstyle/checkstyle-tests.xml");

    private static final Path EXCEPTIONS = ROOT.resolve("config/checkstyle/exceptions-in-tests");

    // What the build gives the property that names the list of a module, here for any module.
    private static final String LIST_OF_A_MODULE = EXCEPTIONS.resolve("module.xml").toString();

    private static final Path COPIES = ROOT.resolve("config/cpd/copies-in-tests.txt");

    // The size of copy that ADR-0049 refuses, and that the build gives CPD.
    private static final int COPY_TOKENS = 100;

    private static final Pattern FOUND_LENGTH = Pattern.compile("\\(found ([0-9,]+)\\)");

    @Test
    void the_exceptions_of_each_module_name_every_error_in_its_tests_once() {
        List<String> modules = RepositoryRoot.declaredModules(ROOT);
        List<String> differences = new ArrayList<>();
        listsToDelete(modules).forEach(list -> differences.add("delete " + ROOT.relativize(list)
                + ", since it names no module or no finding"));
        for (String module : modules) {
            Path list = EXCEPTIONS.resolve(module + ".xml");
            List<String> expected = entriesOfTheFindings(testSources(module));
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

    // XpathFileGeneratorAstFilter keeps the query of each finding in a static map, which two
    // audits at once would share; the lock holds from the audit to the last query read.
    private static synchronized List<String> entriesOfTheFindings(List<File> files) {
        Properties properties = new Properties();
        properties.setProperty("checkstyle.exceptions.file", LIST_OF_A_MODULE);
        DefaultConfiguration configuration = withTheQueryGenerator(CheckstyleAudit.load(CHECKS_OF_TESTS, properties));
        return CheckstyleAudit.run(configuration, files, XpathFileGeneratorAstFilter::findCorrespondingXpathQuery)
                .stream()
                .filter(finding -> finding.severity() == SeverityLevel.ERROR)
                .map(TemporaryExceptionsTest::entry)
                .sorted()
                .toList();
    }

    // Changes the configuration it is given: the two filters that read the list go, and the filter
    // that writes the query of each finding comes in, as Checkstyle's own -g does.
    private static DefaultConfiguration withTheQueryGenerator(DefaultConfiguration checker) {
        int removed = 0;
        for (Configuration module : checker.getChildren()) {
            if (readsTheList(module, "SuppressionFilter")) {
                checker.removeChild(module);
                removed++;
            }
            if (module.getName().equals("TreeWalker")) {
                DefaultConfiguration treeWalker = (DefaultConfiguration) module;
                for (Configuration filter : treeWalker.getChildren()) {
                    if (readsTheList(filter, "SuppressionXpathFilter")) {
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

    private static boolean readsTheList(Configuration module, String filter) {
        return module.getName().equals(filter) && LIST_OF_A_MODULE.equals(CheckstyleAudit.setting(module, "file"));
    }

    // The line of the list that names a finding. A finding of the syntax tree is named by the
    // path to its element, a line too long by its length, and any other finding by its file.
    private static String entry(CheckstyleAudit.Finding finding) {
        String files = "files=\"" + filesPattern(ROOT.relativize(finding.file())) + "\" ";
        String ruleAttribute = finding.id() == null
                ? "checks=\"" + finding.check() + "\""
                : "id=\"" + finding.id() + "\"";
        if (finding.query() != null) {
            String oneLine = finding.query().replace(" | \n", " | ");
            return "  <suppress-xpath " + files + ruleAttribute + " query=\"" + xml(oneLine) + "\"/>";
        }
        Matcher length = FOUND_LENGTH.matcher(finding.message());
        if (finding.check().equals("LineLength") && length.find()) {
            return "  <suppress " + files + ruleAttribute + " message=\"\\(found " + length.group(1) + "\\)\"/>";
        }
        return "  <suppress " + files + ruleAttribute + "/>";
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
    private static List<Path> listsToDelete(List<String> modules) {
        try (Stream<Path> lists = Files.list(EXCEPTIONS)) {
            return lists.filter(list -> !modules.contains(list.getFileName().toString().replaceFirst("\\.xml$", ""))
                            || exceptionEntries(list).isEmpty())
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
    // names the file of each place of a copy, so a third place changes the line; the build reads
    // the line as the set of its files.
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

    // A file by its package and name with dots. The extension stays: the build matches a line as a
    // substring of the path, and FooTest alone would also match FooTestSupport.java.
    private static String sourceName(Mark mark, List<Path> roots) {
        Path file = Path.of(mark.getLocation().getFileId().getAbsolutePath());
        Path root = roots.stream().filter(file::startsWith).findFirst()
                .orElseThrow(() -> new IllegalStateException(file + " is in no source folder of its module"));
        return root.relativize(file).toString().replace(File.separatorChar, '.');
    }
}
