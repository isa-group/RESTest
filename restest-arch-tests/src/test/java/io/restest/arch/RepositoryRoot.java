package io.restest.arch;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class RepositoryRoot {

    private static final Pattern MODULE = Pattern.compile("<module>\\s*([^<\\s]+)\\s*</module>");

    private static final Pattern XML_COMMENT = Pattern.compile("<!--.*?-->", Pattern.DOTALL);

    private RepositoryRoot() {
    }

    static final List<String> VERIFICATION_ONLY_MODULES = List.of("restest-arch-tests");

    static Path locate() {
        Path candidate = Path.of("").toAbsolutePath();
        while (candidate != null) {
            if (Files.isRegularFile(candidate.resolve("pom.xml"))
                    && Files.isDirectory(candidate.resolve("restest-core"))) {
                return candidate;
            }
            candidate = candidate.getParent();
        }
        throw new IllegalStateException(
                "Could not find the repository root above " + Path.of("").toAbsolutePath()
                        + ". The source-tree rules need the checkout to read.");
    }

    static List<String> declaredModules() {
        return declaredModules(locate());
    }

    static List<String> declaredModules(Path root) {
        Matcher matcher = MODULE.matcher(readWithoutComments(root.resolve("pom.xml")));
        List<String> modules = new ArrayList<>();
        while (matcher.find()) {
            modules.add(matcher.group(1));
        }
        if (modules.isEmpty()) {
            throw new IllegalStateException("The aggregator POM declares no modules, which cannot "
                    + "be right - the module regex has probably stopped matching.");
        }
        return List.copyOf(modules);
    }

    static String version() {
        Matcher version = Pattern.compile("^    <version>(.*)</version>$", Pattern.MULTILINE)
                .matcher(read(locate().resolve("pom.xml")).replace("\r", ""));
        if (!version.find()) {
            throw new IllegalStateException("The aggregator POM says no version of its own.");
        }
        return version.group(1);
    }

    static String readWithoutComments(Path file) {
        return XML_COMMENT.matcher(read(file)).replaceAll("");
    }

    static String read(Path file) {
        try {
            return Files.readString(file);
        } catch (IOException e) {
            throw new IllegalStateException("Could not read " + file, e);
        }
    }
}
