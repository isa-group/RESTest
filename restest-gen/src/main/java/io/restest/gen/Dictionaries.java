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
package io.restest.gen;

import io.restest.core.gen.ValueRequest;
import io.restest.core.json.JsonException;
import io.restest.core.json.JsonValue;
import io.restest.core.model.ApiModel;
import io.restest.core.model.Operation;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Gathers the dictionaries of a run and reports what is wrong with them.
 *
 * <p>A run holds the fuzzing list RESTest carries and the dictionaries of the files it is given,
 * one per file. A directory gives every regular file directly in it whose name ends in
 * {@code .yaml}, {@code .yml} or {@code .json}, sorted by path. A path that cannot be read, a file
 * that is not a dictionary and a directory with no such file are reported and skipped; the other
 * files are still read.
 */
public final class Dictionaries {

    private static final String SHIPPED_FUZZING = "fuzzing-dictionary.yaml";

    private static final String SHIPPED_DESCRIPTION =
            "the list of values to push with that is built into RESTest";

    private static final int NAMED_IN_FULL = 3;

    private static final String NO_SUCH_OPERATION = "no such operation in this API";

    private static final String UNREADABLE_OPERATION =
            "an operation the document could not be read for";

    private Dictionaries() {
    }

    /**
     * What gathering the dictionaries found.
     *
     * @param shipped the fuzzing list RESTest carries, empty when this build cannot read it
     * @param fromTheUser the dictionaries read from the files given, in the order they were read
     * @param problems what to tell the person running it, empty when there is nothing to say
     * @param refused the paths that gave no dictionary, and the list RESTest carries when it could
     *     not be read; each is also among the problems
     * @param read where each dictionary came from, in the order of {@link #dictionaries()}
     */
    public record Found(Optional<Dictionary> shipped, List<ValueDictionary> fromTheUser,
            List<String> problems, List<Refused> refused, List<Read> read) {

        public Found {
            Objects.requireNonNull(shipped, "shipped");
            fromTheUser = List.copyOf(Objects.requireNonNull(fromTheUser, "fromTheUser"));
            problems = List.copyOf(Objects.requireNonNull(problems, "problems"));
            refused = List.copyOf(Objects.requireNonNull(refused, "refused"));
            read = List.copyOf(Objects.requireNonNull(read, "read"));
            // Checked so that read cannot disagree with dictionaries().
            List<String> held = new ArrayList<>(shipped.map(Dictionary::name).stream().toList());
            fromTheUser.forEach(dictionary -> held.add(dictionary.name()));
            if (!held.equals(read.stream().map(Read::name).toList())) {
                throw new IllegalArgumentException("where each list came from must name the lists "
                        + "the run holds, in order: " + held + " against " + read);
            }
        }

        /**
         * Every dictionary of the run: the fuzzing list RESTest carries when there is one, then
         * those from the files.
         */
        public List<Dictionary> dictionaries() {
            List<Dictionary> all = new ArrayList<>(shipped.map(List::of).orElse(List.of()));
            all.addAll(fromTheUser);
            return List.copyOf(all);
        }
    }

    /**
     * A dictionary the run holds, and where it was read from.
     *
     * @param from the path of its file, or the description of the list RESTest carries
     */
    public record Read(String name, String from) {

        public Read {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(from, "from");
        }
    }

    /**
     * A path that gave the run no dictionary, or the list RESTest carries when it could not be
     * read.
     *
     * @param from the path, or the description of the list RESTest carries
     * @param reason the message for the person running it
     */
    public record Refused(String from, String reason) {

        public Refused {
            Objects.requireNonNull(from, "from");
            Objects.requireNonNull(reason, "reason");
        }
    }

    /** The fuzzing list RESTest carries, or empty when this build cannot read it. */
    public static Optional<Dictionary> fuzzing() {
        try {
            return Optional.of(shipped());
        } catch (IOException | JsonException beyondHelp) {
            // The file is part of this build, so the failure is not the user's; gather reports it.
            return Optional.empty();
        }
    }

    /**
     * The fuzzing list RESTest carries, read from {@code fuzzing-dictionary.yaml}. A test reads it,
     * so a mistake in that file fails the build.
     *
     * @throws IOException if this build does not carry the file
     * @throws JsonException if the file is not a list of values by kind
     */
    static Dictionary shipped() throws IOException {
        try (InputStream stream = Dictionaries.class.getResourceAsStream(SHIPPED_FUZZING)) {
            if (stream == null) {
                throw new IOException("this build of RESTest does not carry " + SHIPPED_FUZZING);
            }
            return DictionaryDocument.readOwn(
                    new String(stream.readAllBytes(), StandardCharsets.UTF_8), SHIPPED_DESCRIPTION);
        }
    }

    /**
     * Reads the fuzzing list RESTest carries and the dictionaries at these locations, and reports
     * what is wrong with them, such as entries for an operation or a place the API does not have,
     * or two dictionaries with one name.
     *
     * @param locations files and directories, read in this order
     * @param model the API the entries are checked against
     */
    public static Found gather(List<Path> locations, ApiModel model) {
        Objects.requireNonNull(locations, "locations");
        Objects.requireNonNull(model, "model");
        List<String> problems = new ArrayList<>();
        List<Refused> refused = new ArrayList<>();
        List<Read> readFrom = new ArrayList<>();
        Optional<Dictionary> carried;
        try {
            carried = Optional.of(shipped());
            readFrom.add(new Read(carried.get().name(), SHIPPED_DESCRIPTION));
        } catch (IOException | JsonException beyondHelp) {
            carried = Optional.empty();
            refuse(new Refused(SHIPPED_DESCRIPTION, "RESTest's own list of values to push with "
                    + "could not be read, so nothing will be pushed at the API. This is a fault in "
                    + "this build of the tool, not in anything you did: "
                    + beyondHelp.getMessage()), problems, refused);
        }

        List<ValueDictionary> fromTheUser = new ArrayList<>();
        // Pairs rather than a map keyed by dictionary, so that two files never become one entry,
        // whatever equals a dictionary has.
        List<ReadFromAFile> fromFiles = new ArrayList<>();
        for (Path location : locations) {
            for (Path file : filesUnder(location, problems, refused)) {
                read(file, problems, refused).ifPresent(dictionary -> {
                    if (dictionary.holdsNoValues()) {
                        problems.add(file + " holds no values at all, so it adds nothing to the "
                                + "run");
                    }
                    ValueDictionary named =
                            normalizeOperationKeys(dictionary, model, file, problems);
                    fromTheUser.add(named);
                    fromFiles.add(new ReadFromAFile(named, file));
                    readFrom.add(new Read(named.name(), file.toString()));
                });
            }
        }
        // After every file is read, since a whole body given in one file is the reason reported for
        // its pieces in any file.
        Set<String> givenAWholeBody = operationsGivenAWholeBody(fromTheUser);
        fromFiles.forEach(held ->
                reportUnusedEntries(held.dictionary(), model, held.file(), givenAWholeBody,
                        problems));
        reportNamesUsedTwice(fromTheUser, problems);
        return new Found(carried, fromTheUser, problems, refused, readFrom);
    }

    private static void refuse(Refused refusal, List<String> problems, List<Refused> refused) {
        problems.add(refusal.reason());
        refused.add(refusal);
    }

    // The fuzzing list is not counted: DictionaryDocument.read refuses its name in a file.
    private static void reportNamesUsedTwice(List<ValueDictionary> found, List<String> problems) {
        java.util.Set<String> seen = new java.util.LinkedHashSet<>();
        for (Dictionary dictionary : found) {
            if (!seen.add(dictionary.name())) {
                problems.add("more than one list of values is called '" + dictionary.name()
                        + "', so nothing can say which of them a value came from, and a plan naming "
                        + "it would have two things to point at");
            }
        }
    }

    private static Optional<ValueDictionary> read(Path file, List<String> problems,
            List<Refused> refused) {
        try {
            return Optional.of(DictionaryDocument.read(Files.readString(file), file.toString()));
        } catch (IOException unreadable) {
            refuse(new Refused(file.toString(), file + " could not be read: "
                    + unreadable.getMessage()), problems, refused);
        } catch (JsonException notADictionary) {
            refuse(new Refused(file.toString(), notADictionary.getMessage()), problems, refused);
        }
        return Optional.empty();
    }

    private static boolean looksLikeADictionary(Path file) {
        String name = file.getFileName().toString();
        return name.endsWith(".yaml") || name.endsWith(".yml") || name.endsWith(".json");
    }

    private static List<Path> filesUnder(Path location, List<String> problems,
            List<Refused> refused) {
        if (Files.isDirectory(location)) {
            try (Stream<Path> inIt = Files.list(location)) {
                List<Path> files = inIt
                        .filter(Files::isRegularFile)
                        .filter(Dictionaries::looksLikeADictionary)
                        .sorted()
                        .toList();
                if (files.isEmpty()) {
                    refuse(new Refused(location.toString(),
                            location + " holds no .yaml, .yml or .json dictionary"),
                            problems, refused);
                }
                return files;
            } catch (IOException | UncheckedIOException unreadable) {
                refuse(new Refused(location.toString(),
                        location + " could not be listed: " + unreadable.getMessage()),
                        problems, refused);
                return List.of();
            }
        }
        if (!Files.isReadable(location)) {
            refuse(new Refused(location.toString(), "there is no dictionary at " + location),
                    problems, refused);
            return List.of();
        }
        return List.of(location);
    }

    // An operation may be written by its identifier or by its method and path; entries under the
    // second move to the first.
    private static ValueDictionary normalizeOperationKeys(ValueDictionary values,
            ApiModel model, Path file, List<String> problems) {
        Set<String> declared = model.operations().stream()
                .map(operation -> operation.id().value())
                .collect(java.util.stream.Collectors.toSet());
        Map<String, String> renaming = new java.util.LinkedHashMap<>();
        for (Operation operation : model.operations()) {
            String methodAndPath = operation.method() + " " + operation.path();
            // Nothing to rename where the identifier already is the method and path, as when the
            // document declares none.
            if (!methodAndPath.equals(operation.id().value())
                    && !declared.contains(methodAndPath)) {
                renaming.put(methodAndPath, operation.id().value());
            }
        }
        reportOperationAliasConflicts(values, renaming, file, problems);
        return values.withOperationsRenamed(renaming);
    }

    // The two keys are different strings, so the reader's check of duplicate keys misses them;
    // ValueDictionary.withOperationsRenamed keeps the entry under the identifier.
    private static void reportOperationAliasConflicts(ValueDictionary values,
            Map<String, String> renaming, Path file, List<String> problems) {
        Set<String> written = values.entriesByOperation().keySet();
        List<String> both = renaming.entrySet().stream()
                .filter(naming -> written.contains(naming.getKey())
                        && written.contains(naming.getValue()))
                .map(naming -> naming.getValue() + " (also written as " + naming.getKey() + ")")
                .toList();
        if (!both.isEmpty()) {
            problems.add(file + ": " + both.size() + (both.size() == 1
                    ? " operation is written under both of the names it answers to ("
                    : " operations are written under both of the names they answer to (")
                    + String.join(", ", both.subList(0, Math.min(NAMED_IN_FULL, both.size())))
                    + (both.size() > NAMED_IN_FULL ? ", …" : "") + "), and where the two give "
                    + "values for the same place the one under the identifier is used");
        }
    }

    private record ReadFromAFile(ValueDictionary dictionary, Path file) {
    }

    private static Set<String> operationsGivenAWholeBody(List<ValueDictionary> dictionaries) {
        Set<String> given = new java.util.LinkedHashSet<>();
        for (ValueDictionary values : dictionaries) {
            values.entriesByOperation().forEach((operation, entries) -> {
                if (entries.containsKey(ValueRequest.THE_BODY)) {
                    given.add(operation);
                }
            });
        }
        return given;
    }

    private static void reportUnusedEntries(ValueDictionary values, ApiModel model,
            Path file, Set<String> givenAWholeBody, List<String> problems) {
        Map<String, Operation> operations = new java.util.LinkedHashMap<>();
        model.operations().forEach(operation -> operations.put(operation.id().value(), operation));
        Set<String> unreadable = new java.util.HashSet<>();
        model.unreadableOperations().forEach(issue ->
                unreadable.add(issue.operation().orElseThrow().value()));

        Map<String, List<String>> byReason = new java.util.LinkedHashMap<>();
        // An operation written with no entries adds nothing to the count, so a missing one is
        // listed apart.
        List<String> emptyAndMissing = new ArrayList<>();
        int entries = 0;
        for (Map.Entry<String, Map<String, List<JsonValue>>> named
                : values.entriesByOperation().entrySet()) {
            entries += named.getValue().size();
            Operation operation = operations.get(named.getKey());
            if (operation == null) {
                // Every entry under a missing operation counts as unused. One the document declares
                // but could not be read for is not called missing.
                String why = unreadable.contains(named.getKey())
                        ? UNREADABLE_OPERATION : NO_SUCH_OPERATION;
                if (named.getValue().isEmpty() && why.equals(NO_SUCH_OPERATION)) {
                    emptyAndMissing.add(named.getKey());
                }
                named.getValue().keySet().forEach(place ->
                        byReason.computeIfAbsent(why, ignored -> new ArrayList<>())
                                .add(place + " in " + named.getKey()));
                continue;
            }
            WhereAValueCanGo entryPlaces = WhereAValueCanGo.in(operation, model);
            // On a GET or a HEAD the reason given is the method, not the whole body, which is not
            // sent either.
            boolean wholeBodyIsSupplied = givenAWholeBody.contains(named.getKey())
                    && !entryPlaces.noBodyIsSent();
            for (String place : named.getValue().keySet()) {
                unusedEntryReason(place, entryPlaces, wholeBodyIsSupplied).ifPresent(why ->
                        byReason.computeIfAbsent(why, ignored -> new ArrayList<>())
                                .add(place + " in " + named.getKey()));
            }
        }
        if (!emptyAndMissing.isEmpty()) {
            problems.add(file + ": " + emptyAndMissing.size() + " operation(s) written with "
                    + "nothing under them are not in this API ("
                    + String.join(", ", emptyAndMissing.subList(0,
                            Math.min(NAMED_IN_FULL, emptyAndMissing.size())))
                    + (emptyAndMissing.size() > NAMED_IN_FULL ? ", …)" : ")"));
        }
        if (byReason.isEmpty()) {
            return;
        }
        int unusable = byReason.values().stream().mapToInt(List::size).sum();
        StringBuilder said = new StringBuilder(file + ": " + unusable + " of its " + entries
                + " entries will never be used:");
        String between = " ";
        for (Map.Entry<String, List<String>> reason : byReason.entrySet()) {
            List<String> where = reason.getValue();
            said.append(between).append(where.size()).append(" for ").append(reason.getKey())
                    .append(" (").append(String.join(", ",
                            where.subList(0, Math.min(NAMED_IN_FULL, where.size()))))
                    .append(where.size() > NAMED_IN_FULL ? ", …)" : ")");
            between = ", ";
        }
        problems.add(said.toString());
    }

    private static Optional<String> unusedEntryReason(String place, WhereAValueCanGo entryPlaces,
            boolean wholeBodyIsSupplied) {
        if (!entryPlaces.has(place)) {
            return Optional.of("no such parameter or piece of a body in that operation");
        }
        if (wholeBodyIsSupplied && WhereAValueCanGo.isInsideTheBody(place)) {
            return Optional.of("a piece of a body that is supplied whole, which is sent instead");
        }
        return entryPlaces.whyNothingWouldUseIt(place);
    }
}
