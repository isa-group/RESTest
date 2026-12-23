# ADR-0052: One word for each concept

**Status:** Accepted
**Date:** 2026-12-23

## Context

The code of RESTest gives one concept several names, and one name several concepts. The pages for
users and the code also use two sets of words for the same things.

- **Words for users.** The manual and the reference pages say *plan*, *series*, *reply* and
  *sample*. `docs/manual/11-glossary.md` defines plan and series.
- **Words of the code.** Identifiers say `Campaign`, `Sequences`, `HttpResponseRecord` and
  `ExampleValueProvider`. "Glossary" in `docs/DESIGN.md` is a second glossary, for contributors.

Examples, at commit `e4cd3e82`:

- **"step" has six meanings:**
  - a request of a series: `SequenceStep`;
  - a group of the opening lap: `OpeningLap.Step`, and the index `Scheduler.step`;
  - an order to the request loop: `Scheduler.Step`;
  - an element of a path into a body: the parameter `steps` of `Shapes.replaced(in, steps, with)`;
  - a random generator: the field `Sequences.steps`;
  - an entry of the `sources` of a strategy: a local `steps` in `CampaignDocument`.
- **"place" has six meanings:**
  - where a key travels: `Place`, in `restest-core`;
  - the placeholder `{petId}` of a path template: `Operation.placeOf`;
  - an operation at an address of a thing a run created: `Creations.Placed`;
  - a value a mutation changes: `Mutations.Place`;
  - a path a dictionary names: `WhereAValueCanGo.places`;
  - two cache keys: `ImpliedFormats.Place` and `RandomValueProvider.Place`.
- **"series" and "sequence" share one package:** `SeriesPlan`, `SeriesSetup` and the field
  `Scheduler.series`, which holds a `Sequences`.
- **Two types one letter apart,** in `restest-cli`: `StopsFromOutside` hears the signal,
  `StopFromOutside` holds the stop of one run.
- **One constant name, two meanings:** `ObservedValues.NAME` is the plan word `observed`;
  `ObservedValues.Remembered.Under.NAME` is a kind of key of a memory.
- **The two glossaries disagree.** `docs/DESIGN.md` says *response* and *sequence*; the manual says
  *reply* and *series*. Four terms are defined in both: black-box testing, the OpenAPI document,
  idle time and the opening lap. Neither glossary links the other.

Some words are public, and users and programs read them:

- **The command line.** `docs/command-line.md`, "What frozen means", keeps every option for 2.x,
  `--campaign` and `--print-campaign` among them.
- **The settings,** such as the group `sequences`.
- **The plan,** such as the kind `sequences` and the source `example`.
- **`report.json` and `run.sqlite`,** such as `testCase.sequence.step` and the outcome `answered`.

## Decision

### 1. The rule

- **An identifier takes the word of the code.** Prose takes the word for users: the documentation,
  the messages RESTest prints, comments and Javadoc.
- **A reference in prose keeps the exact spelling** of an identifier, a public name or an external
  term: "`Sequences` builds the series", "`schedule.openingLapPatience`", "an OpenAPI `example`".
- **An identifier that mirrors a protected name keeps the word of that name,** even where it is the
  word for users: `CheckSettings.replyOffSchema` mirrors `checks.replyOffSchema`.
- **A name that is already clear stays.** This record retires names, not words: the table of §4
  lists each name it retires.

The code already follows the rule for comments: the Javadoc of `HttpResponseRecord` begins "A reply
read whole", that of `Sequences` "The short series of requests", that of `Campaign` "The plan a run
follows".

### 2. The words

| Concept | Word of the code | Word for users | Why they differ |
|---|---|---|---|
| The file that says how a run builds its requests | `Campaign` | plan | `--campaign` and `--print-campaign` are frozen; "plan" is shorter and plainer |
| A few requests about a thing a run created | `Sequence` | series | `sequences` is the settings group, the strategy kind and `testCase.sequence`; "series" is plainer |
| One request of a series | step (`SequenceStep`) | step | The same word; `sequence.step` in `report.json` |
| What the API sends back | `Response` in the HTTP model types | reply | The HTTP standard, OkHttp and swagger-parser say response; the manual says reply |
| A value the document writes down to show a real one | `example` | sample | `example` is the OpenAPI keyword, the plan word and the origin `example` in `report.json` |
| A group of the opening lap | `Stage` (row 2 of §4) | stage | The same word; "step" keeps one meaning, a request of a series |
| What the scheduler tells the request loop to do next | `Instruction` (row 1) | — | Users never see it |
| An element of a path into a value | segment (rows 6 to 10) | — | As in a JSON pointer; "path" is the whole |
| Where in a request a key travels | `Place` | where a key goes; `in` in `report.json` | `Place` keeps one meaning; the other places move |
| The `{name}` of a path template | placeholder (row 19) | — | OpenAPI calls it a template expression; "placeholder" is plainer |
| A path a dictionary names in a request | path (rows 22 and 23) | the place in the request, as `docs/dictionary-format.md` says | `body.owner.email` is a path |
| How the program hears that it is told to stop, such as by Ctrl-C | `StopSignals` (row 27) | stopped from outside | It hears the signal |
| The stop of one run from outside | `StopFromOutside` | cut short | It stays |
| An answer to a request | answered, as a verb | answered | `answered` is an outcome in `report.json` and `run.sqlite`. The noun is reply or response, except for what came back whatever it was, a reply or a failure (§5) |

### 3. The protected names

No rename touches these names. An identifier that mirrors one keeps its word.

- **The command line,** as `docs/command-line.md`, "What frozen means", lists it:
  - every command, option and environment variable, `--campaign` and `--print-campaign` among them;
  - every exit code;
  - the file names `report.json`, `report.html` and `run.sqlite`;
  - the prefixes `header:`, `query:` and `cookie:` of `--auth`.
- **The settings:** every group and key of `SettingKey`. Among them, those with the words of §2:
  - `sequences.readAfterDelete`, `sequences.deleteTwice`, `sequences.writeUnderDeleted`,
    `sequences.putTwice`, `sequences.safeGet`, `sequences.createTwice`;
  - `engine.maxRetainedResponseBytes`, `memory.longestReplyRead`, `memory.asDeepAsAReplyIsRead`;
  - `checks.replyOffSchema`, `checks.noReplyInTime`;
  - `schedule.openingLap`, `schedule.openingLapPatience`,
    `schedule.stopWhenTheOpeningLapIsRefused`;
  - `generation.decimalPlaces`.
- **The plan:**
  - the members `version`, `strategies`, `operations`, `methods`, `only`, `name`, `share`, `kind`,
    `sources`, `source`, `dictionary`, `weighted`, `weight`;
  - the kinds `nominal`, `fuzzing`, `mutation`, `sequences`;
  - the sources `enum`, `example`, `default`, `observed`, `random`, `dictionaries`, and the list
    `fuzzing`;
  - the shapes of a series `readAfterDelete`, `deleteTwice`, `writeUnderDeleted`, `putTwice`,
    `safeGet`, `createTwice`;
  - the page and the schema users link to: `docs/campaign-format.md`, `schemas/campaign.schema.json`.
- **A dictionary:** `keyedBy` and its value `operationAndParameter`, and every member
  `docs/dictionary-format.md` describes.
- **`report.json`:** every member and every value word `docs/report.md` describes. Among them:
  - `run.plan`, `replies`, `operationsAnswering500`, `operationsAnsweringAny5xx`,
    `operationsAnswering2xx`, `countedOver` and its value `replies`, `meanResponseTime`;
  - `keysHeld`, `keysNotGiven`, `in` and its values;
  - `leftAloneByThePlan`, `nothingAnswered`, `noReply`, `noReplyDeclared`;
  - in an interaction: `testCase.sequence` with `shape`, `step`, `follows` and `description`; the
    outcome kinds `answered`, `malformed` and `failed`; `timedOutWaitingFor` with `reply` and
    `connection`; the origin `example`.
  - The names of the fault catalogue, such as `returnsMismatchResponseWithSchema`, are not those of
    RESTest.
- **`run.sqlite`:**
  - the table `interaction`;
  - its columns `id`, `test_case`, `operation`, `method`, `url`, `status_code`, `outcome`,
    `sent_at`, `sent_at_nanos`, `elapsed_nanos`, `document`, and its four indexes;
  - the outcome values `answered`, `malformed` and `failed`.
- **The identifiers that mirror one of these,** which keep their word:
  - `SequenceSettings`, `Settings.sequences`, `withSequences`;
  - `CheckSettings.replyOffSchema`, `noReplyInTime`;
  - `MemorySettings.longestReplyRead`, `asDeepAsAReplyIsRead`;
  - `EngineSettings.maxRetainedResponseBytes`, `DEFAULT_MAX_RETAINED_RESPONSE_BYTES`,
    `withMaxRetainedResponseBytes`;
  - `Strategy.sendsSequences`, `Campaign.PlannedStrategy.sendsSequences`,
    `CampaignDocument.Kind.SEQUENCES`;
  - `TestCase.sequence`, `SequenceStep` and its `step`;
  - `JsonReport.Invocation.plan`, `OperationState.LEFT_ALONE_BY_THE_PLAN`,
    `Verdict.NOTHING_ANSWERED`, `StatusClass.NO_REPLY`, `WhyNotJudged.NO_REPLY_DECLARED`,
    `NoReplyInTimeOracle`, `InteractionOutcome.Answered`, `InteractionQuery.Outcome.ANSWERED`,
    `EngineStatistics.meanResponseTime`;
  - `RunCommand.campaignFile`, `printTheCampaign`;
  - `Campaign.Builtin.EXAMPLE`, `ValueOrigin.Declared.Statement.EXAMPLE`, `ObservedValues.NAME`;
  - `Place.Where` and its `reportWord`.
- **The 17 names the naming review of Checkstyle warns about,** such as `WhereAValueCanGo` and
  `NamesTheDocumentAsksFor`. No row of §4 changes one of them.

### 4. The table of renames

A later change renames these names once, from this table, with the comments and tests that name
them. A method keeps the new names of its parameters too.

Each row names the file and line of its declaration at `e4cd3e82`. A file is named by its module and
package: `gen/Scheduler.java` is `restest-gen/src/main/java/io/restest/gen/Scheduler.java`, and
`core/gen/ValueRequest.java` is in the package `io.restest.core.gen` of `restest-core`. A line alone,
such as `:48`, is in the file of the row.

| # | Current name | New name | Meaning | Reason |
|---|---|---|---|---|
| 1 | `Scheduler.Step` (`gen/Scheduler.java:244`), with `Send`, `WaitForTheAnswers`, `EndOfAPass`, `TimeIsUp` | `Scheduler.Instruction` | What the request loop does next | "Step" is a request of a series |
| 2 | `OpeningLap.Step` (`gen/OpeningLap.java:37`) | `OpeningLap.Stage` | A group of the lap: lists, creations, reads of one thing, changes, deletions | The words of §2 |
| 3 | `OpeningLap.steps`, `OpeningLap.stepOf` (`:48`, `:59`), and the local `byStep` (`:49`) | `stages`, `stageOf`, `byStage` | The same | Row 2 |
| 4 | `Scheduler.step`, `Scheduler.inStep` (`gen/Scheduler.java:66`, `:67`) | `stage`, `inStage` | The index of the stage being sent, and how far through it | Row 2 |
| 5 | In `RunLoop`: `stepAnswered`, `sentInThisStep`, `finishLapStep`, `waitForTheStep` (`cli/RunLoop.java:206`, `:207`, `:244`, `:484`) | `stageAnswered`, `sentInThisStage`, `finishStage`, `waitForTheStage` | The answers to a stage of the lap | Row 2 |
| 6 | The parameter `steps` of `Shapes.replaced(in, steps, with)` and `Shapes.removed(in, steps)` (`gen/Shapes.java:145`, `:171`) | `segments` | The names and indexes that lead to a piece of a value | An element of a path is a segment, as in a JSON pointer |
| 7 | `Mutations.Place.steps`, the parameter `steps` of `addPlacesInside`, `followedBy(steps, step)` (`gen/Mutations.java:818`, `:242`, `:809`) | `segments`, `segments`, `followedBy(segments, segment)` | The same; the record keeps its text `path` beside it | Row 6 |
| 8 | `ObservedValueProvider.Value.steps`, the parameter `steps` of `valuesInside` (`gen/ObservedValueProvider.java:474`, `:477`) | `segments` | The path to a value inside a returned object | Row 6 |
| 9 | `ValueRequest.STEP` (`core/gen/ValueRequest.java:55`), the text `"."` | `PATH_SEPARATOR` | What separates the segments of `body.tags[].label` | It is a separator, not a step |
| 10 | `SpecificationDocument.step` (`oracles/SpecificationDocument.java:256`), `HidingTolerance.anyStep` (`oracles/HidingTolerance.java:130`) | `segment`, `anySegment` | One segment of a JSON pointer, or of a path the validator gives | Row 6 |
| 11 | The field `Sequences.steps` (`gen/Sequences.java:87`), `Sequences.Draws.steps` (`:669`), the local `steps` of `RandomTestCaseGenerator.seriesSetup` (`gen/RandomTestCaseGenerator.java:236`) | `laterStepDraws`, `Draws.laterSteps`, `laterStepDraws` | The random generator for the optional parameters and the values of the steps after the creation | A generator is named after what it draws |
| 12 | The local `steps` of `CampaignDocument` (`gen/CampaignDocument.java:164`) | `entries` | The entries of the `sources` of a strategy | `Campaign.Entry` is their type |
| 13 | `SeriesPlan` (`gen/SeriesPlan.java:37`) | `SequenceSteps` | The steps of each kind of series after its creation | Sequence in the code; "plan" is the plan file |
| 14 | `SeriesSetup`, `seriesSetup` (`gen/RandomTestCaseGenerator.java:264`, `:224`) | `SequenceSetup`, `sequenceSetup` | What setting up the series returns | Sequence in the code |
| 15 | `RandomTestCaseGenerator.fillForASeries` (`:421`) | `fillForASequence` | How one request of a series is filled | Sequence in the code; the strategy name `"series"` it builds stays |
| 16 | The field `Scheduler.series` (`gen/Scheduler.java:59`) | `sequences` | The `Sequences` of the run, null when it sends none | It holds a `Sequences`, as `generator.sequences()` does |
| 17 | `ReplyTally.seriesBegun`, `seriesNotBegun` and their getters (`report/ReplyTally.java:44`, `:45`, `:118`, `:123`); `ConsoleReport.printSeries` (`report/ConsoleReport.java:371`) | `sequencesBegun`, `sequencesNotBegun`, `printSequences` | Series whose creation was accepted, or not; the console lines about them | Sequence in the code |
| 18 | `RandomTestCaseGenerator.planExcludedOperations`, the component `Testability.planExcluded` (`gen/RandomTestCaseGenerator.java:78`, `:286`, `:261`) | `campaignExcludedOperations`, `campaignExcluded` | The operations the `operations` of the plan leaves out | `Campaign` in the code |
| 19 | `Operation.placeOf` (`core/model/Operation.java:163`) | `placeholderOf` | `{petId}` for `petId` | It returns the placeholder |
| 20 | `Creations.Placed` (`gen/Creations.java:315`), `Creations.Under.placed()` (`:339`), the parameter `placed` of `SeriesPlan.onTheThing` (`gen/SeriesPlan.java:222`) | `Creations.Addressed`, `addressed()`, `addressed` | An operation at an address that takes the identifier of the thing, and in which gap | `Place` is where a key travels; `Creations.Address.with` already returns it |
| 21 | `Mutations.Place`, `placesIn`, `addPlacesInside`, the parameters `place` (`gen/Mutations.java:818`, `:217`, `:242`) | `Mutations.Site`, `sitesIn`, `addSitesInside`, `site` | One value of a request a mutation can change | Same reason |
| 22 | `WhereAValueCanGo.places`, `Walker.places`, the parameters `place` of `has`, `isInsideTheBody`, `unusedTargetReason` (`gen/WhereAValueCanGo.java:69`, `:184`, `:125`, `:131`, `:140`) | `paths`, `paths`, `path` | A path a dictionary entry can name, such as `body.owner.email` | Same reason |
| 23 | The parameter `place` of `Dictionaries.unusedEntryReason(place, entryPlaces, ...)`, its local `entryPlaces` (`gen/Dictionaries.java:397`, `:361`); `DictionaryDocument.BY_OPERATION_AND_PLACE` (`gen/DictionaryDocument.java:44`) | `path`, `entryPaths`; `BY_OPERATION_AND_PARAMETER` | Row 22; the constant holds `operationAndParameter` | Row 22; the constant says its value |
| 24 | `ImpliedFormats.Place` (`gen/ImpliedFormats.java:86`) | `ImpliedFormats.NamedValue` | The name, its words and the description of a parameter or property | Same reason |
| 25 | `RandomValueProvider.Place` (`gen/RandomValueProvider.java:84`) | `RandomValueProvider.ImpliedFormatKey` | The key of the cache of implied formats | Same reason |
| 26 | The parameters `place` of `Sequences.fitting` and `Sequences.candidates` (`gen/Sequences.java:513`, `:531`) | `name` | The name of the parameter or property an identifier goes in | It holds a name |
| 27 | `StopsFromOutside` (`cli/StopsFromOutside.java:26`), the fields and parameters `stops` (`cli/Restest.java:146`, `:160`, `:202`, `:386`, `:389`; `cli/RunCommand.java:271`, `:281`) | `StopSignals`, `signals` | How the program hears Ctrl-C, `kill` or `docker stop` | One letter from `StopFromOutside`, which stays |
| 28 | `ObservedValues.Remembered.Under.NAME` (`gen/ObservedValues.java:453`) | `Under.OWN_NAME` | A memory keyed by the name of the property or parameter | `ObservedValues.NAME` is the plan word `observed` |
| 29 | `Restest.answer` (`cli/Restest.java:158`) | `exitCodeOf` | Runs the command and returns its exit code | An answer is a reply |
| 30 | `RefusedOpeningLap.answer` (`cli/RefusedOpeningLap.java:45`) | `verdict` | Whether the lap was refused | Same reason |
| 31 | `ObservedValues.answeredBy`, `NamesTheDocumentAsksFor.answeredBy` (`gen/ObservedValues.java:69`, `gen/NamesTheDocumentAsksFor.java:84`) | `keptUnder` | The names a value heard in a reply is kept under | Same reason |
| 32 | The local `answers` of `WeightedGroup.offer` (`gen/WeightedGroup.java:68`) | `offers` | What the sources of a group offer | Same reason |
| 33 | The parameter `samples` of `ExampleValueProvider.usable` and the local `samples` of `WhereAValueCanGo.hasSendableBodyExample` (`gen/ExampleValueProvider.java:68`, `gen/WhereAValueCanGo.java:165`) | `examples` | The examples of the document | `example` in the code |

### 5. The names checked and kept

| Name | Why it stays |
|---|---|
| `SequenceStep` | It mirrors `testCase.sequence.step` of `report.json` |
| `Sequences` | Sequence is the word of the code for a series |
| `Sequences.Reply`, `OkHttpEngine.Reply` | Private records of what one reply held; the word for users reads well and touches nothing public |
| `ReplyTally` | It counts the replies of a run for the summary on the console |
| `RunEvent.ReplyNotJudged` | The event of a reply no check could judge; "reply" has one meaning there |
| The parameter `answer` of `Scheduler.heard` | What came back to the request sent, a reply or a failure: wider than a reply |
| `Scheduler.Step.WaitForTheAnswers`, which row 1 makes `Scheduler.Instruction.WaitForTheAnswers` | The same: what comes back to the requests of a stage |
| `RunLoop.Answers` | The same: it counts the requests answered, unanswered and lost |
| `CredentialPlan` | The qualifier says which plan: that of the keys |
| `Place` | Where a key travels, its one meaning once the other places move |
| `Placing` | It writes a key into a request already built, at its `Place` |
| `PlannedSources` | It turns the sources the plan names into providers of values |
| `RunEvent.TestCasePlanned` | A request decided on and not yet sent; the verb, not the plan file |
| `DateTimeTemplate.SAMPLE`, `fromSample` | A date written out in a description, not an OpenAPI example |
| `ImpliedFormats.A_SAMPLE` | The same: a sample written in a description |
| `Mutations.stepsPastALimit` | "Step" as in a step past a bound |
| `SpecificationDocument.MAX_REFERENCE_STEPS` | A hop from one reference to the next |
| The exception `notInOneStep` of `WholeFile` | A move of a file not made in one step |
| `AllOfMerger.answeredBefore` | The error for a kind of schema `mergeShapes` answers before it compares kinds; the verb |
| `GenerationSettings.decimalPlaces` | It mirrors `generation.decimalPlaces` |

## Consequences

- **A later change renames once, from this table.** A rename found later joins the table first.
- **Each row names the declaration that holds its name.** A search for a retired name looks for it
  in that context, such as `Scheduler.Step` or `OpeningLap.steps(`. A search for an isolated word,
  such as step, place, answer or plan, finds every name this record keeps.
- **Users see one change: the groups of the opening lap are stages.** The pages of `docs/` say so
  from this record on. The meaning of `schedule.openingLapPatience` and the refusal of a negative
  patience say "step" until the rename, because a test holds `docs/settings.md` to `SettingKey`. No
  key, member, value or exit code changes.
- **New code takes these names** from now on.
- **The glossaries agree.** `docs/manual/11-glossary.md` defines every term a user meets. "Glossary"
  in `docs/DESIGN.md` defines the terms only contributors meet, links the manual for the others, and
  pairs each word for users with its word of the code.
- **It costs** one more page to read before naming something, and a table to keep up to date until
  the rename is done.

## Alternatives considered

| Alternative | Rejected because |
|---|---|
| Rename the public words too | `docs/command-line.md` freezes the command line for every 2.x version, and plans, settings files, scripts and stored runs read the other public names |
| The word of the code in comments and Javadoc too | The rename would also rewrite comments, and the code already uses the word for users in them |
| A mechanical rename of reply or plan in identifiers | `Response` is the word of HTTP, OkHttp and swagger-parser, and `Campaign` the word of `--campaign` |
| `Stage` in the code and *step* for users | Two words for one thing |
| *Step* everywhere for the groups of the lap | Two meanings of one word |
| Rename `CredentialPlan` to `KeyRoutes`, with its records | 15 Java files change, 8 of them production code, for a name the qualifier already makes clear |
