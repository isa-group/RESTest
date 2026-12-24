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

import io.restest.core.event.RunListener;
import io.restest.core.execution.BodyValue;
import io.restest.core.execution.Intent;
import io.restest.core.execution.ParameterValue;
import io.restest.core.execution.TestCase;
import io.restest.core.execution.ValueOrigin;
import io.restest.core.gen.GeneratedValue;
import io.restest.core.gen.ValueProvider;
import io.restest.core.gen.ValueRequest;
import io.restest.core.json.JsonValue;
import io.restest.core.model.ApiModel;
import io.restest.core.model.BodyContent;
import io.restest.core.model.Operation;
import io.restest.core.model.OperationId;
import io.restest.core.model.Parameter;
import io.restest.core.model.ParameterLocation;
import io.restest.core.model.RequestBodyModel;
import io.restest.core.schema.CanonicalSchema;
import io.restest.core.schema.NothingSchema;
import io.restest.core.schema.SchemaReference;
import io.restest.core.schema.UnsupportedSchema;
import io.restest.core.settings.Settings;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.SplittableRandom;
import java.util.random.RandomGenerator;

/**
 * Builds the requests of a run: which operation, and a value for every parameter and body it
 * sends. A {@link Campaign} says where the values come from and how much of the run each strategy
 * gets. Optional parameters and bodies go in some of the time; a strategy may also change a request
 * the API accepted, or start a series from a creation.
 *
 * <p>The same seed and the same answers give the same requests; a run that depends on the API's
 * answers ({@link #dependsOnResponses()}) may differ when its answers do. The identifier of each
 * test case is drawn afresh. Two generators never affect each other, and one is used from one
 * thread at a time.
 */
public final class RandomTestCaseGenerator {

    private final ApiModel model;
    private final Settings settings;
    private final long seed;
    private final RandomGenerator random;
    private final ValueProvider values;
    private final ObservedValues observed;
    private final AcceptedRequests accepted;
    private final Mutations mutations;
    private final Campaign campaign;
    private final List<Strategy> strategies;
    // Null when every strategy of the plan pushes at the API.
    private final Strategy likeliest;
    private final int sharesInTotal;
    private final List<Operation> testable;
    private final Map<OperationId, String> untestable;
    private final List<OperationId> campaignExcludedOperations;
    // Null when no strategy sends series, every series is off, or no creation can start one.
    private final Sequences sequences;
    // For each strategy that sends series, by name: its sources for the steps after the creation,
    // drawing from a source of their own.
    private final Map<String, ValueProvider> sourcesOfLaterSteps;

    /** A generator for this API, starting from a seed of the system's choosing. */
    public RandomTestCaseGenerator(ApiModel model) {
        this(model, new SplittableRandom().nextLong());
    }

    /**
     * A generator for this API using only the dictionaries that travel with the tool.
     *
     * @param seed the number every draw of the run derives from
     */
    public RandomTestCaseGenerator(ApiModel model, long seed) {
        this(model, seed, Dictionaries.fuzzing().map(List::of).orElse(List.of()));
    }

    /**
     * A generator for this API using these dictionaries, following the plan RESTest carries.
     *
     * @param seed the number every draw of the run derives from
     */
    public RandomTestCaseGenerator(ApiModel model, long seed, List<Dictionary> dictionaries) {
        this(model, seed, dictionaries, Campaigns.carried());
    }

    /**
     * A generator for this API, following the plan it is given.
     *
     * @param seed the number every draw of the run derives from
     * @param dictionaries the dictionaries to draw on, the plan deciding which are used where
     */
    public RandomTestCaseGenerator(ApiModel model, long seed, List<Dictionary> dictionaries,
            Campaign campaign) {
        this(model, seed, dictionaries, campaign, Settings.defaults());
    }

    /**
     * A generator for this API, following the plan it is given, with these settings: what an
     * invented value may look like and which changes and series are on, among others.
     *
     * @param seed the number every draw of the run derives from
     * @param dictionaries the dictionaries to draw on, the plan deciding which are used where
     */
    public RandomTestCaseGenerator(ApiModel model, long seed, List<Dictionary> dictionaries,
            Campaign campaign, Settings settings) {
        this.model = Objects.requireNonNull(model, "model");
        this.settings = Objects.requireNonNull(settings, "settings");
        Objects.requireNonNull(campaign, "campaign");
        this.seed = seed;
        Objects.requireNonNull(dictionaries, "dictionaries");
        // L64X128MixRandom fails without jdk.random, an optional module on Java 21 and 22.
        this.random = new SplittableRandom(seed);
        this.campaign = campaign;
        // Only when the plan names the observed source: otherwise nothing listens to the replies
        // for values.
        this.observed = PlannedSources.usesObservedValues(campaign)
                ? new ObservedValues(model, settings.memory()) : null;
        PlannedSources.Ingredients ingredients = new PlannedSources.Ingredients(dictionaries, model,
                random, observed, settings.generation());
        this.strategies = PlannedSources.strategiesFor(campaign, ingredients);
        this.sharesInTotal = this.strategies.stream().mapToInt(Strategy::share).sum();
        MutationSetup mutation = mutationSetup(dictionaries);
        this.accepted = mutation.accepted();
        this.mutations = mutation.mutations();
        // testability() asks the values chosen on the next line, and sequenceSetup the operations
        // testability() finds testable, so these three keep this order.
        this.values = valuesForTestability();
        this.likeliest = likeliestStrategy(ingredients);
        Testability testability = testability();
        this.campaignExcludedOperations = List.copyOf(testability.campaignExcluded());
        this.testable = List.copyOf(testability.testable());
        // Not Map.copyOf, whose iteration order is unspecified and, in the JDK, differs between
        // runs: the command line names the first operation that cannot be tested.
        this.untestable = Collections.unmodifiableMap(testability.untestable());
        SequenceSetup sequenceSetup = sequenceSetup(ingredients, this.testable);
        this.sequences = sequenceSetup.sequences();
        this.sourcesOfLaterSteps = sequenceSetup.sourcesOfLaterSteps();
    }

    private MutationSetup mutationSetup(List<Dictionary> dictionaries) {
        // Without a strategy that changes accepted requests, or with every kind of change off,
        // nothing listens for them, and such a strategy builds its requests as an ordinary one with
        // the same sources would, drawing the same numbers.
        if (this.strategies.stream().noneMatch(Strategy::mutatesAccepted)
                || !Mutations.anythingSwitchedOn(settings.mutation())) {
            return new MutationSetup(null, null);
        }
        return new MutationSetup(new AcceptedRequests(model, settings.mutation()),
                new Mutations(model, settings.mutation(), settings.generation(), random,
                        Mutations.awkwardValuesIn(dictionaries)));
    }

    private ValueProvider valuesForTestability() {
        // The provider values() returns, and the one asked whether an operation can be tested: an
        // ordinary strategy's by preference, never one that pushes while another does not, since
        // awkward values answer for almost anything, even where no value meant to work does.
        return this.strategies.stream()
                .filter(Strategy::isOrdinary)
                .findFirst()
                .or(() -> this.strategies.stream().filter(way -> !way.pushesAtTheApi())
                        .findFirst())
                .orElse(this.strategies.get(0))
                .values();
    }

    private Strategy likeliestStrategy(PlannedSources.Ingredients ingredients) {
        // The plan's strategy that valuesForTestability picks, chosen by the same rule, or none
        // when every strategy pushes; its groups of sources ranked rather than drawn among. Its
        // numbers come from a copy of the seed, since a split of the generator's own moves it on.
        return campaign.strategies().stream()
                .filter(Campaign.PlannedStrategy::isOrdinary)
                .findFirst()
                .or(() -> campaign.strategies().stream()
                        .filter(planned -> !planned.pushesAtTheApi())
                        .findFirst())
                .map(planned -> new Strategy(planned.name(), planned.share(), false,
                        PlannedSources.valuesFor(PlannedSources.askedInTurn(planned),
                                ingredients.drawingOn(new SplittableRandom(seed).split()))))
                .orElse(null);
    }

    private Testability testability() {
        List<Operation> canBeTried = new ArrayList<>();
        Map<OperationId, String> cannot = new LinkedHashMap<>();
        List<OperationId> campaignExcluded = new ArrayList<>();
        for (Operation operation : model.operations()) {
            // Kept apart from the untestable ones, and not checked: the plan excludes them.
            if (!campaign.operations().matches(operation)) {
                campaignExcluded.add(operation.id());
                continue;
            }
            Optional<String> problem = untestableReason(operation);
            if (problem.isPresent()) {
                cannot.put(operation.id(), problem.get());
            } else {
                canBeTried.add(operation);
            }
        }
        return new Testability(canBeTried, cannot, campaignExcluded);
    }

    private SequenceSetup sequenceSetup(PlannedSources.Ingredients ingredients,
            List<Operation> testable) {
        // A copy of the seed, since a split of random would move it on. Its first split is the
        // likeliest request's source, so it is skipped; the next decides which series a creation
        // starts, and the one after draws for the steps after the creation.
        if (this.strategies.stream().noneMatch(Strategy::sendsSequences)
                || !settings.sequences().anyOn()) {
            return new SequenceSetup(null, Map.of());
        }
        SplittableRandom root = new SplittableRandom(seed);
        root.split();
        RandomGenerator shapes = root.split();
        RandomGenerator laterStepDraws = root.split();
        Map<String, ValueProvider> byStrategy = new LinkedHashMap<>();
        for (Campaign.PlannedStrategy planned : campaign.strategies()) {
            if (planned.sendsSequences()) {
                byStrategy.put(planned.name(),
                        PlannedSources.valuesFor(planned, ingredients.drawingOn(laterStepDraws)));
            }
        }
        // Twice the requests a run may keep awaiting an answer, workAheadFactor times
        // maxConcurrency, to leave room for answers not yet passed on.
        int mostAwaited = (int) Math.min(Integer.MAX_VALUE, 2L
                * settings.schedule().workAheadFactor() * settings.engine().maxConcurrency());
        Sequences candidate = new Sequences(model, Creations.among(testable),
                settings.sequences(), settings.generation().hardNestingDepth(),
                Math.max(1, mostAwaited), new Sequences.Draws(shapes, laterStepDraws),
                this::fillForASequence);
        return candidate.startsAny()
                ? new SequenceSetup(candidate, Collections.unmodifiableMap(byStrategy))
                : new SequenceSetup(null, Map.of());
    }

    private record MutationSetup(AcceptedRequests accepted, Mutations mutations) {
    }

    private record Testability(List<Operation> testable,
            Map<OperationId, String> untestable, List<OperationId> campaignExcluded) {
    }

    private record SequenceSetup(Sequences sequences, Map<String, ValueProvider> sourcesOfLaterSteps) {
    }

    /** The number this generator's decisions come from. */
    public long seed() {
        return seed;
    }

    /** The operations that can be attempted. */
    public List<Operation> testableOperations() {
        return testable;
    }

    /** The operations that cannot be attempted, and why, in document order. */
    public Map<OperationId, String> untestableOperations() {
        return untestable;
    }

    /**
     * The operations the plan excludes, in the order the document declares them. None of them is
     * among {@link #untestableOperations()}.
     */
    public List<OperationId> campaignExcludedOperations() {
        return campaignExcludedOperations;
    }

    /**
     * What to subscribe to the events of the run, in this order: the memory of observed values,
     * when the plan names that source, and the memory of accepted requests, when a strategy changes
     * them and a kind of change is on. Empty otherwise; a series still hears the replies, through
     * the {@link Scheduler}.
     */
    public List<RunListener> runListeners() {
        List<RunListener> listening = new ArrayList<>(2);
        if (observed != null) {
            listening.add(observed);
        }
        if (accepted != null) {
            listening.add(accepted);
        }
        return List.copyOf(listening);
    }

    /**
     * Whether what this run sends depends on what the API answers, so that the same seed gives a
     * similar run rather than the same one: when {@link #runListeners()} is not empty, or a
     * creation can start a series.
     */
    public boolean dependsOnResponses() {
        return !runListeners().isEmpty() || sequences != null;
    }

    /**
     * The series a creation may start: nothing when the plan sends none, every series is switched
     * off, or no creation of the run can start one.
     */
    Optional<Sequences> sequences() {
        return Optional.ofNullable(sequences);
    }

    /** The plan this run is following. */
    public Campaign campaign() {
        return campaign;
    }

    /** Where values come from, in the order they are asked. */
    public ValueProvider values() {
        return values;
    }

    /**
     * The names of the dictionaries, not of the strategies, this run pushes at the API with:
     * {@code fuzzing} when one of its strategies pushes, and none otherwise. A strategy that
     * pushes is left out of a run that holds no dictionary of that name.
     */
    public Set<String> fuzzingDictionaryNames() {
        return strategies.stream().anyMatch(Strategy::pushesAtTheApi)
                ? Set.of(FuzzingList.NAME)
                : Set.of();
    }

    /**
     * A test case for one of the operations that can be attempted, chosen at random.
     *
     * @return empty when no operation can be attempted, or the one drawn could not be filled in
     */
    public Optional<TestCase> generate() {
        if (testable.isEmpty()) {
            return Optional.empty();
        }
        return generate(testable.get(random.nextInt(testable.size())));
    }

    /**
     * A test case for one particular operation.
     *
     * @return empty when the operation cannot be attempted, or a value it requires could not be
     *     found this time
     */
    public Optional<TestCase> generate(Operation operation) {
        Objects.requireNonNull(operation, "operation");
        if (untestable.containsKey(operation.id())) {
            // One untestableOperations names: a request built for it could not be sent, or would
            // lack a value it requires.
            return Optional.empty();
        }
        return fill(operation);
    }

    /**
     * The one request this operation is most likely to accept: every required value, no optional
     * parameter, and the body where one can be built, unless it is optional and the method is
     * {@code GET} or {@code HEAD}.
     * Its values come from the strategy {@link #values()} comes from, with the sources of each
     * group asked in turn, the enumeration first and invention last. It draws from a source of its
     * own, so what {@link #generate} builds after it is the same whether or not it was asked for.
     *
     * @return empty when a value it requires could not be found, the operation cannot be attempted,
     *     or every strategy of the plan pushes at the API
     */
    Optional<TestCase> likeliestRequest(Operation operation) {
        Objects.requireNonNull(operation, "operation");
        if (likeliest == null || untestable.containsKey(operation.id())) {
            return Optional.empty();
        }
        return fill(operation, likeliest, new Likeliest());
    }

    /** Whether the plan has a strategy for the likeliest request: none when every one pushes. */
    boolean hasLikeliestStrategy() {
        return likeliest != null;
    }

    private Optional<TestCase> fill(Operation operation) {
        Strategy strategy = nextStrategy();
        if (strategy.mutatesAccepted() && mutations != null) {
            // Nothing is drawn when nothing has been accepted yet: the request is then built below
            // as by a strategy that does not change accepted requests.
            Optional<TestCase> changed = accepted.oneOf(operation.id(), random)
                    .flatMap(base -> mutations.changeOneThingIn(operation, base));
            if (changed.isPresent()) {
                return changed;
            }
        }
        if (strategy.sendsSequences() && sequences != null && sequences.startsOn(operation)) {
            // startsOn draws nothing, so an operation that starts no series is built below as it
            // would have been. A creation that cannot be built is not built again the ordinary
            // way, which would draw twice.
            return sequences.begin(operation, strategy.values(),
                    sourcesOfLaterSteps.get(strategy.name()));
        }
        return fill(operation, strategy, new Drawn(random));
    }

    // One request of a series, filled as the likeliest request is when no source of optional
    // parameters is given. A later step that draws them has a source of its own, since drawing
    // from the generator's numbers when an answer arrives would change what it builds next.
    private Optional<TestCase> fillForASequence(Operation operation, ValueProvider values,
            Optional<RandomGenerator> optionalParameters) {
        if (untestable.containsKey(operation.id())) {
            return Optional.empty();
        }
        Strategy series = new Strategy("series", 1, false, values);
        return fill(operation, series,
                optionalParameters.<Filling>map(Drawn::new).orElseGet(Likeliest::new));
    }

    // How much of what an operation merely accepts goes into a request. Under either, a body a GET
    // or a HEAD merely accepts is left out: the client that sends requests refuses to build it.
    private sealed interface Filling permits Drawn, Likeliest {
    }

    // Some of it, decided by chance from these numbers.
    private record Drawn(RandomGenerator decisions) implements Filling {
    }

    // None of the optional parameters, and the body where it can be built and the client does not
    // refuse one; chance decides neither.
    private record Likeliest() implements Filling {
    }

    // What the operation merely accepts is decided by chance only under Drawn, from its numbers:
    // the generator's own, except for a later step of a series.
    private Optional<TestCase> fill(Operation operation, Strategy strategy, Filling filling) {
        List<ParameterValue> chosen = new ArrayList<>();
        int optionalRemaining = 0;
        for (Parameter parameter : operation.parameters()) {
            if (!parameter.required()) {
                optionalRemaining++;
            }
        }
        boolean bySize = settings.generation().optionalParametersBySize();
        int stillToInclude = filling instanceof Drawn(RandomGenerator decisions) && bySize
                ? chooseOptionalParameterCount(optionalRemaining, decisions) : 0;
        for (Parameter parameter : operation.parameters()) {
            if (!parameter.required()) {
                boolean include = includesNextOptional(filling, bySize, stillToInclude,
                        optionalRemaining);
                optionalRemaining--;
                if (include) {
                    stillToInclude--;
                } else {
                    continue;
                }
            }
            Optional<GeneratedValue> value = strategy.values().offer(ask(operation, parameter));
            if (value.isPresent()) {
                chosen.add(ParameterValue.of(parameter.name(), parameter.location(),
                        value.get().value(), value.get().origin()));
            } else if (parameter.required()) {
                return Optional.empty();
            }
        }
        Optional<RequestBodyModel> declared = operation.requestBody();
        Optional<BodyValue> body = declared.isEmpty()
                ? Optional.empty()
                : body(operation, declared.get(), strategy, filling);
        if (declared.isPresent() && body.isEmpty() && declared.get().required()) {
            // The document requires a body, and none could be built.
            return Optional.empty();
        }
        return Optional.of(TestCase.of(operation.id(), chosen, body,
                intentOf(strategy, chosen, body)));
    }

    // Under Drawn, with optionalParametersBySize on, the chance of how many are still wanted out of
    // how many are left, so that every subset of the drawn count is equally likely; with it off, a
    // coin of optionalBodyChance. Never under Likeliest.
    private boolean includesNextOptional(Filling filling, boolean bySize, int stillToInclude,
            int optionalRemaining) {
        return filling instanceof Drawn(RandomGenerator decisions) && (!bySize
                ? decisions.nextDouble() < settings.generation().optionalBodyChance()
                : stillToInclude > 0 && (stillToInclude == optionalRemaining
                        || decisions.nextDouble() < (double) stillToInclude / optionalRemaining));
    }

    // A strategy that pushes can build a request with no awkward value, such as one for an
    // operation without parameters or body: not PUSHING, since an ordinary strategy could build it
    // too. Any body makes it PUSHING, whatever its values.
    private static Intent intentOf(Strategy strategy, List<ParameterValue> chosen,
            Optional<BodyValue> body) {
        if (!strategy.pushesAtTheApi()) {
            return Intent.UNKNOWN;
        }
        boolean carriesSomethingAwkward = body.isPresent() || chosen.stream()
                .map(ParameterValue::origin)
                .anyMatch(origin -> origin instanceof ValueOrigin.Generated made
                        && FuzzingList.NAME.equals(made.source()));
        return carriesSomethingAwkward ? Intent.PUSHING : Intent.UNKNOWN;
    }

    // From zero, one more while a draw falls under optionalParameterContinueChance, up to
    // howManyThereAre.
    private int chooseOptionalParameterCount(int howManyThereAre,
            RandomGenerator decisions) {
        int howManyToInclude = 0;
        while (howManyToInclude < howManyThereAre
                && decisions.nextDouble()
                        < settings.generation().optionalParameterContinueChance()) {
            howManyToInclude++;
        }
        return howManyToInclude;
    }

    // Where chance decides, an optional body has a coin of its own, apart from the count of
    // optional parameters: an operation may behave differently without it.
    private Optional<BodyValue> body(Operation operation, RequestBodyModel declared,
            Strategy strategy, Filling filling) {
        if (!declared.required()) {
            // Left out where the client refuses a body, with nothing drawn: a draw would move the
            // numbers every later decision comes from. Otherwise a coin decides under Drawn, and
            // Likeliest keeps it.
            boolean leftOut = RequestBuilder.disallowsRequestBody(operation.method())
                    || (filling instanceof Drawn(RandomGenerator decisions)
                            && decisions.nextDouble()
                                    >= settings.generation().optionalBodyChance());
            if (leftOut) {
                return Optional.empty();
            }
        }
        Optional<String> mediaType = RequestBuilder.mediaTypeToSend(declared);
        if (mediaType.isEmpty()) {
            return Optional.empty();
        }
        return writableBody(operation, declared, mediaType.get(), strategy.values())
                .map(value -> new BodyValue(mediaType.get(),
                        withoutHalProperties(value.value()), value.origin()));
    }

    // Without _links and _embedded, which HAL reserves for what a server writes, unless
    // generation.omitHalProperties is off. Every body fill builds passes here, whatever its source.
    private JsonValue withoutHalProperties(JsonValue body) {
        return settings.generation().omitHalProperties()
                ? HalProperties.withoutTheServersOwn(body)
                : body;
    }

    // Up to writableBodyAttempts draws: whether a value can be written as the media type depends
    // on the value, as a shape that allows anything gives a form an object only some of the time.
    private Optional<GeneratedValue> writableBody(Operation operation, RequestBodyModel declared,
            String mediaType, ValueProvider from) {
        for (int attempt = 0; attempt < settings.generation().writableBodyAttempts(); attempt++) {
            Optional<GeneratedValue> offered = from.offer(askForBody(operation, declared,
                    mediaType));
            if (offered.isEmpty()) {
                return Optional.empty();
            }
            if (canBeWrittenAs(mediaType, offered.get().value())) {
                return offered;
            }
        }
        return Optional.empty();
    }

    // The fields of a form are the members of an object.
    private static boolean canBeWrittenAs(String mediaType, JsonValue value) {
        return !RequestBuilder.isForm(mediaType) || value instanceof JsonValue.JsonObject;
    }

    // What RequestBuilder cannot assemble first, since the document alone answers it and nothing is
    // drawn; then the body; then each required parameter, tried once with the sources of values(),
    // since no list says in advance which shapes they fail on.
    private Optional<String> untestableReason(Operation operation) {
        Optional<String> unassemblable = RequestBuilder.whatCannotBeAssembled(operation);
        if (unassemblable.isPresent()) {
            return unassemblable;
        }
        Optional<String> body = untestableBodyReason(operation);
        if (body.isPresent()) {
            return body;
        }
        for (Parameter parameter : operation.parameters()) {
            if (!parameter.required()) {
                continue;
            }
            CanonicalSchema schema = resolved(parameter.schema());
            if (schema instanceof NothingSchema) {
                return Optional.of("the parameter '" + parameter.name() + "' is required and its "
                        + "description allows no value at all");
            }
            if (schema instanceof UnsupportedSchema unsupported) {
                return Optional.of("the parameter '" + parameter.name() + "' is required and its "
                        + "description could not be read: " + unsupported.reason());
            }
            // values prefers a strategy that does not push: awkward values answer for any
            // parameter, and would make every operation look testable.
            if (values.offer(ask(operation, parameter)).isEmpty()) {
                return Optional.of("no value could be found for the required parameter '"
                        + parameter.name() + "'");
            }
        }
        return Optional.empty();
    }

    // Only a required body stands in the way: an optional one is left out where it cannot be
    // sent, and the document allows the request without it.
    private Optional<String> untestableBodyReason(Operation operation) {
        if (!operation.requiresBody()) {
            return Optional.empty();
        }
        RequestBodyModel declared = operation.requestBody().orElseThrow();
        Optional<String> mediaType = RequestBuilder.mediaTypeToSend(declared);
        if (mediaType.isEmpty()) {
            return Optional.of("it requires a request body, and the only way it is offered is "
                    + String.join(", ", declared.mediaTypes()) + ", which cannot be written yet");
        }
        CanonicalSchema schema =
                resolved(declared.contentFor(mediaType.get()).orElseThrow().schema());
        if (schema instanceof NothingSchema) {
            return Optional.of("it requires a request body and the description of that body allows "
                    + "no value at all");
        }
        if (schema instanceof UnsupportedSchema unsupported) {
            return Optional.of("it requires a request body and the description of that body could "
                    + "not be read: " + unsupported.reason());
        }
        // Asked of values, for the reason given for a parameter. A form is judged by the values
        // drawn, not by its shape: one that allows anything can still give an object.
        if (writableBody(operation, declared, mediaType.get(), values).isPresent()) {
            return Optional.empty();
        }
        // One more draw, for a form only, tells values that are never objects from no value at
        // all; any other media type can write any value.
        if (RequestBuilder.isForm(mediaType.get())
                && values.offer(askForBody(operation, declared, mediaType.get())).isPresent()) {
            return Optional.of("it requires a request body sent as the fields of a web form, and "
                    + "what can be built for that body is not an object, so there are no fields to "
                    + "name");
        }
        return Optional.of("no value could be found for the request body this operation requires");
    }

    // Drawn once per request, so that one request is built one way throughout.
    private Strategy nextStrategy() {
        if (strategies.size() == 1) {
            return strategies.get(0);
        }
        int drawn = random.nextInt(sharesInTotal);
        for (Strategy way : strategies) {
            drawn -= way.share();
            if (drawn < 0) {
                return way;
            }
        }
        return strategies.get(strategies.size() - 1);
    }

    // The parameter's examples travel apart from its shape, which other parameters may share. The
    // name of a referenced shape travels too: the memory of observed values keeps replies under it.
    private ValueRequest ask(Operation operation, Parameter parameter) {
        Optional<String> shape = parameter.schema() instanceof SchemaReference reference
                ? Optional.of(reference.name()) : Optional.empty();
        return new ValueRequest(operation.id(), parameter.name(), parameter.name(),
                parameter.location(), resolved(parameter.schema()), parameter.examples(), shape);
    }

    // As for a parameter, with the examples of this media type.
    private ValueRequest askForBody(Operation operation, RequestBodyModel body, String mediaType) {
        BodyContent content = body.contentFor(mediaType).orElseThrow();
        Optional<String> shape = content.schema() instanceof SchemaReference reference
                ? Optional.of(reference.name()) : Optional.empty();
        return new ValueRequest(operation.id(), ValueRequest.THE_BODY, ValueRequest.THE_BODY,
                ParameterLocation.BODY, resolved(content.schema()), content.examples(), shape);
    }

    private CanonicalSchema resolved(CanonicalSchema schema) {
        return schema instanceof SchemaReference reference
                ? model.resolve(reference).orElse(schema)
                : schema;
    }
}
