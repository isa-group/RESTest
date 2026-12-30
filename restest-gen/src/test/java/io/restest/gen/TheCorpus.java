package io.restest.gen;

import io.restest.core.model.ApiModel;
import io.restest.core.model.HttpMethod;
import io.restest.core.model.Operation;
import io.restest.spec.SwaggerSpecificationParser;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.ToLongFunction;
import java.util.stream.Stream;

final class TheCorpus {

    private TheCorpus() {
    }

    private static final Map<Path, ApiModel> READ = new ConcurrentHashMap<>();

    record Document(String api, ApiModel model) {
    }

    static ApiModel priority(String api) {
        return parse(fileIn("priority", "restleague-2027", api));
    }

    static ApiModel community(String api) {
        return parse(fileIn("community", "community", api));
    }

    static List<Document> documents() {
        return all().stream()
                .map(file -> new Document(file.getParent().getFileName().toString(),
                        parse(file)))
                .toList();
    }

    static Map<String, Integer> nonZeroCountPerApi(ToLongFunction<ApiModel> count) {
        Map<String, Integer> found = new TreeMap<>();
        for (Document document : documents()) {
            long inThisApi = count.applyAsLong(document.model());
            if (inThisApi > 0) {
                found.put(document.api(), (int) inThisApi);
            }
        }
        return found;
    }

    private static List<Path> all() {
        Path corpus = specifications();
        try (Stream<Path> tree = Files.walk(corpus)) {
            return tree.filter(Files::isRegularFile)
                    .filter(file -> file.getFileName().toString()
                            .matches("openapi\\.(yaml|yml|json)"))
                    .filter(file -> !corpus.relativize(file).startsWith("fixtures"))
                    .sorted()
                    .toList();
        } catch (IOException unreadable) {
            throw new UncheckedIOException(unreadable);
        }
    }

    private static Path fileIn(String corpusName, String folder, String api) {
        Path apiFolder = specifications().resolve(folder).resolve(api);
        List<Path> files = Stream.of("openapi.yaml", "openapi.yml", "openapi.json")
                .map(apiFolder::resolve)
                .filter(Files::isRegularFile)
                .toList();
        if (files.isEmpty()) {
            throw new IllegalArgumentException("the " + corpusName + " corpus has no " + api);
        }
        if (files.size() > 1) {
            throw new IllegalArgumentException("the " + corpusName + " corpus has more than one document for "
                    + api + ": " + files);
        }
        return files.get(0);
    }

    private static ApiModel parse(Path file) {
        return READ.computeIfAbsent(file.toAbsolutePath().normalize(),
                absolute -> new SwaggerSpecificationParser().parse(absolute.toString()));
    }

    static Operation operation(ApiModel model, HttpMethod method, String path) {
        return model.operations().stream()
                .filter(operation -> operation.method() == method && operation.path().equals(path))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException(model.title() + " has no "
                        + method + " " + path));
    }

    private static Path specifications() {
        Path candidate = Path.of("").toAbsolutePath();
        while (candidate != null) {
            if (Files.isRegularFile(candidate.resolve("pom.xml"))
                    && Files.isDirectory(candidate.resolve("restest-spec"))) {
                return candidate.resolve("restest-spec/src/test/resources/specifications");
            }
            candidate = candidate.getParent();
        }
        throw new IllegalStateException("Could not find the checkout above "
                + Path.of("").toAbsolutePath() + ", and the corpus lives in it");
    }
}
