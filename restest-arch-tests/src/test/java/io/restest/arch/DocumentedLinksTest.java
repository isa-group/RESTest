package io.restest.arch;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class DocumentedLinksTest {

    static final Pattern LINK = Pattern.compile("\\]\\(([^)\\s]+)\\)");

    static final Pattern ANOTHER_SITE = Pattern.compile("^[A-Za-z][A-Za-z0-9+.-]*:.*");

    private static final Pattern HEADING = Pattern.compile("^#{1,6} (.*)$");

    private static final Set<String> NOT_OURS = Set.of("target", "node_modules", ".git", ".claude");

    @Test
    @DisplayName("every link between the repository's documents leads to a page and a heading that "
            + "exist")
    void every_link_leads_somewhere() throws IOException {
        Path root = RepositoryRoot.locate();
        List<Path> pages = pages(root);
        assertThat(pages)
                .describedAs("the README at least should have been found under %s", root)
                .contains(root.resolve("README.md"));

        Map<Path, Set<String>> headings = new HashMap<>();
        List<String> broken = new ArrayList<>();
        for (Path page : pages) {
            for (String target : linksIn(page)) {
                if (ANOTHER_SITE.matcher(target).matches()) {
                    continue;
                }
                int hash = target.indexOf('#');
                String file = hash < 0 ? target : target.substring(0, hash);
                Path resolved = file.isEmpty() ? page : page.getParent().resolve(file).normalize();
                if (!Files.exists(resolved)) {
                    broken.add(root.relativize(page) + " links to " + target
                            + ", which is not in the repository");
                } else if (hash >= 0 && resolved.toString().endsWith(".md")
                        && !headings.computeIfAbsent(resolved, DocumentedLinksTest::anchorsOf)
                                .contains(target.substring(hash + 1))) {
                    broken.add(root.relativize(page) + " links to " + target + ", and "
                            + root.relativize(resolved) + " has no heading by that name");
                }
            }
        }
        assertThat(broken).describedAs("links that lead nowhere").isEmpty();
    }

    private static List<Path> pages(Path root) throws IOException {
        try (Stream<Path> files = Files.walk(root)) {
            return files
                    .filter(file -> file.toString().endsWith(".md"))
                    .filter(file -> {
                        for (Path part : root.relativize(file)) {
                            if (NOT_OURS.contains(part.toString())) {
                                return false;
                            }
                        }
                        return true;
                    })
                    .sorted()
                    .toList();
        }
    }

    static List<String> linksIn(Path page) {
        List<String> targets = new ArrayList<>();
        for (String line : outsideCode(lines(page))) {
            Matcher link = LINK.matcher(line);
            while (link.find()) {
                targets.add(link.group(1));
            }
        }
        return targets;
    }

    private static Set<String> anchorsOf(Path page) {
        Set<String> anchors = new HashSet<>();
        Map<String, Integer> seen = new HashMap<>();
        boolean titled = false;
        for (String line : outsideCode(lines(page))) {
            Matcher heading = HEADING.matcher(line);
            if (!heading.matches()) {
                continue;
            }
            String anchor = heading.group(1).trim().toLowerCase(Locale.ROOT)
                    .replaceAll("[^\\p{L}\\p{N} _-]", "")
                    .replace(' ', '-');
            int times = seen.merge(anchor, 1, Integer::sum);
            if (!titled && line.startsWith("# ")) {
                titled = true;
                continue;
            }
            anchors.add(times == 1 ? anchor : anchor + "-" + (times - 1));
        }
        return anchors;
    }

    static List<String> lines(Path page) {
        return RepositoryRoot.read(page).replace("\r\n", "\n").lines().toList();
    }

    static List<String> outsideCode(List<String> lines) {
        List<String> outside = new ArrayList<>();
        boolean inCode = false;
        for (String line : lines) {
            if (line.startsWith("```")) {
                inCode = !inCode;
            } else if (!inCode) {
                outside.add(line);
            }
        }
        return outside;
    }
}
