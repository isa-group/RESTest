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

import io.restest.core.json.JsonException;
import io.restest.core.model.ApiModel;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Finds the plan of a run and reports what looks wrong with it.
 *
 * <p>The plan is the file a person names, or else the one RESTest carries,
 * {@code default-campaign.yaml}. A named plan that cannot be read is refused with a
 * {@link JsonException}. When this build cannot read the carried one, {@link #plainest} replaces it
 * and a problem says so. A plan naming operations the API does not have, dictionaries the run does
 * not hold, or a source after {@code random} is reported, and still followed.
 */
public final class Campaigns {

    static final String SHIPPED = "default-campaign.yaml";

    private static final String SHIPPED_DESCRIPTION = "the plan built into RESTest";

    private Campaigns() {
    }

    /**
     * The plan of a run, and what looks wrong with it.
     *
     * @param problems what to tell the person running it, empty when there is nothing to say
     */
    public record Found(Campaign campaign, List<String> problems) {

        public Found {
            Objects.requireNonNull(campaign, "campaign");
            problems = List.copyOf(Objects.requireNonNull(problems, "problems"));
        }
    }

    /**
     * The plan RESTest carries, read from {@code default-campaign.yaml}.
     *
     * @throws IOException if this build does not carry the file
     * @throws JsonException if the file is not a plan of this version
     */
    public static Campaign shipped() throws IOException {
        return CampaignDocument.read(shippedText(), SHIPPED_DESCRIPTION);
    }

    /**
     * The text of the plan RESTest carries, comments included, for a person to start a plan from.
     *
     * @throws IOException if this build does not carry the file
     */
    public static String shippedText() throws IOException {
        try (InputStream stream = Campaigns.class.getResourceAsStream(SHIPPED)) {
            if (stream == null) {
                throw new IOException("this build of RESTest does not carry " + SHIPPED);
            }
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    /**
     * The plan of this run, the file named or else the one RESTest carries, and what looks wrong
     * with it.
     *
     * @param model the API, which the operations the plan names are checked against
     * @param listsHandedOver the names of the dictionaries of the run, which the dictionaries the
     *     plan names are checked against
     * @throws JsonException if a file is named and cannot be read
     */
    public static Found gather(Optional<Path> file, ApiModel model, Set<String> listsHandedOver) {
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(model, "model");
        Objects.requireNonNull(listsHandedOver, "listsHandedOver");
        List<String> problems = new ArrayList<>();

        Campaign campaign = file.map(Campaigns::read).orElseGet(() -> carried(problems));
        report(campaign, model, listsHandedOver, problems);
        return new Found(campaign, List.copyOf(problems));
    }

    // Refused rather than replaced by the carried plan, which keeps no operation out, where the
    // named one may keep a run to the safe methods.
    private static Campaign read(Path file) {
        try {
            return CampaignDocument.read(Files.readString(file), file.toString());
        } catch (IOException | UncheckedIOException cannotOpen) {
            throw new JsonException(file + " could not be read: " + reasonFor(cannotOpen));
        }
    }

    // The message of a NoSuchFileException is the path alone.
    private static String reasonFor(Exception thrown) {
        String said = thrown.getMessage();
        if (thrown instanceof NoSuchFileException) {
            return "there is no such file";
        }
        return said == null || said.isBlank() ? thrown.getClass().getSimpleName() : said;
    }

    /**
     * The plan RESTest carries, or {@link #plainest} when this build cannot read it, with no
     * problem reported; {@link #gather} reports it.
     */
    public static Campaign carried() {
        return carried(new ArrayList<>());
    }

    // A last resort, so that a build that cannot read its own plan still sends requests.
    private static Campaign carried(List<String> problems) {
        try {
            return shipped();
        } catch (IOException | JsonException beyondHelp) {
            problems.add("RESTest's own plan could not be read, so this run follows the plainest "
                    + "one there is. This is a fault in this build of the tool, not in anything "
                    + "you did: " + beyondHelp.getMessage());
            return plainest();
        }
    }

    /**
     * One strategy, {@code nominal}, that asks RESTest's own sources in turn, in the order of
     * {@link Campaign.Builtin}, for every operation.
     */
    static Campaign plainest() {
        List<Campaign.Entry> sources = new ArrayList<>();
        for (Campaign.Builtin source : Campaign.Builtin.values()) {
            sources.add(new Campaign.Entry.Single(new Campaign.Source.Builtin(source)));
        }
        return new Campaign(
                List.of(new Campaign.PlannedStrategy("nominal", Campaign.WHOLE, sources)),
                WhichOperations.everything());
    }

    // Adds each problem instead of throwing, because the rest of the plan may still be usable.
    private static void report(Campaign campaign, ApiModel model, Set<String> listsHandedOver,
            List<String> problems) {
        List<String> stale = campaign.operations().namesNothingMatches(model);
        if (!stale.isEmpty()) {
            problems.add("the plan keeps this run to " + stale.size() + " operation(s) this API "
                    + "does not have (" + String.join(", ", stale) + "), which usually means the "
                    + "plan was written against an older version of the document");
        }
        for (Campaign.PlannedStrategy strategy : campaign.strategies()) {
            strategy.sources().stream()
                    .flatMap(entry -> entry.sources().stream())
                    // The fuzzing list is RESTest's own, never handed over; Dictionaries reports a
                    // build that cannot read it.
                    .filter(source -> source instanceof Campaign.Source.OneList list
                            && !list.name().equals(FuzzingList.NAME)
                            && !listsHandedOver.contains(list.name()))
                    .map(source -> ((Campaign.Source.OneList) source).name())
                    .distinct()
                    .forEach(missing -> problems.add("the strategy called '" + strategy.name()
                            + "' draws on a list of values called '" + missing + "', and no list of "
                            + "that name was handed over - so nothing will come from it"));
            reportAnythingUnreachable(strategy, problems);
        }
    }

    // Reported, not refused: a schema nothing satisfies leaves invention without an answer, so the
    // sources after it can still be asked.
    private static void reportAnythingUnreachable(Campaign.PlannedStrategy strategy,
            List<String> problems) {
        List<Campaign.Entry> entries = strategy.sources();
        for (int at = 0; at < entries.size() - 1; at++) {
            boolean invents = entries.get(at).sources().stream()
                    .anyMatch(source -> source instanceof Campaign.Source.Builtin builtin
                            && builtin.which() == Campaign.Builtin.RANDOM);
            if (invents) {
                problems.add("the strategy called '" + strategy.name() + "' asks for '"
                        + Campaign.Builtin.RANDOM.inAPlan() + "' before "
                        + (entries.size() - at - 1) + " other source(s). Invention fits a value to "
                        + "whatever it is asked about, so it answers where anything could, and "
                        + "what comes after it will hardly ever be reached");
                return;
            }
        }
    }
}
