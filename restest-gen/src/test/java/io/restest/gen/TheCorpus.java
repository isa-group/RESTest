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
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;

final class TheCorpus {

    private TheCorpus() {
    }

    private static final Map<Path, ApiModel> READ = new ConcurrentHashMap<>();

    static ApiModel priority(String api) {
        Path document = specifications().resolve("restleague-2027").resolve(api)
                .resolve("openapi.yaml");
        if (!Files.isRegularFile(document)) {
            throw new IllegalArgumentException("the priority corpus has no " + api);
        }
        return parse(document);
    }

    static ApiModel community(String api) {
        Path document = specifications().resolve("community").resolve(api)
                .resolve("openapi.yaml");
        if (!Files.isRegularFile(document)) {
            throw new IllegalArgumentException("the community corpus has no " + api);
        }
        return parse(document);
    }

    static List<Path> all() {
        try (Stream<Path> tree = Files.walk(specifications())) {
            return tree.filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString()
                            .matches("openapi\\.(yaml|yml|json)"))
                    .filter(path -> !path.toString().contains("fixtures"))
                    .sorted()
                    .toList();
        } catch (IOException unreadable) {
            throw new UncheckedIOException(unreadable);
        }
    }

    static ApiModel parse(Path document) {
        return READ.computeIfAbsent(document.toAbsolutePath().normalize(),
                path -> new SwaggerSpecificationParser().parse(path.toString()));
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
