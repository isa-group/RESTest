# The plan file

Pass `--campaign plan.yaml` to choose which operations RESTest tests and where it gets request values.
Without a file, RESTest uses its own plan. Print it with `restest run --print-campaign > plan.yaml`.

## What a plan says

Save this as `plan.yaml` in a built checkout to test two reads in the [clinic](manual/03-a-first-run.md).

```yaml
version: 2
strategies:
  - name: owners
    share: 100
    kind: nominal
    sources:
      - source: enum
      - weighted: {example: 20, random: 25, dictionaries: 50, default: 5}
operations:
  methods: [GET]
  only: [listOwners, "GET /owners/{ownerId}"]
```

```bash
spec=restest-spec/src/test/resources/specifications/restleague-2027/pet-clinic/openapi.yaml
./restest run "$spec" --url http://localhost:9966/petclinic/api --campaign plan.yaml
```

| Field | What to write |
|---|---|
| `version` | `2` for this format |
| `strategies` | One or more ways to build a request |
| `operations` | Optional filters that narrow the set of testable operations |

Check the file with the [JSON Schema](schemas.md).
Use [settings](settings.md) for limits and switches.
[ADR-0023](adr/0023-the-campaign-file.md) and [ADR-0034](adr/0034-version-2-of-the-plans-format.md) explain the format.

## Strategies

Give each strategy a unique `name` for reports, a `share`, a `kind` and a nonempty list of `sources`.
Several strategies can share a kind.

RESTest draws a strategy for each ordinary turn. Use whole shares from 1 to 100 totalling 100.
The [opening lap](#the-first-round-of-a-run) and later steps of a series can change the proportions you see.

| `kind` | How RESTest builds the request |
|---|---|
| `nominal` | Uses the listed sources to build a request the API can accept |
| `fuzzing` | Tries the built-in list of awkward values first. Uses the listed sources where that list cannot supply a value |
| `mutation` | [Changes an accepted request](#changing-one-thing-in-a-request-that-worked) when possible |
| `sequences` | Uses a creation to start a [series](#series-of-requests-around-a-thing-the-run-created) when possible |

RESTest records `fuzzing` requests separately in the summary.
An API can accept an unusual value without breaking its contract.

## Sources

RESTest tries entries in order for each value and takes the **first answer**.
Put `enum` first to respect closed lists. Put `random` last or in the last group because it usually answers.

| Entry | Where the value comes from |
|---|---|
| `source: enum` | The closed list in the document |
| `source: example` | A sample in the document |
| `source: default` | The value the document gives for omission |
| `source: observed` | Earlier replies and accepted requests in this run |
| `source: dictionaries` | All supplied [dictionaries](dictionary-format.md) in command-line order, together as one source |
| `source: random` | A value RESTest invents for the declared shape |
| `dictionary: clinic` | One dictionary by its internal name |
| `weighted: {random: 90, default: 10}` | One answer drawn from the group |

For `limit: {type: integer, default: 20, example: 5}`, `example` supplies 5 and `default` supplies 20.
A dictionary named `observed` needs `dictionary: observed`.
RESTest reserves `fuzzing` for its own list. Select it through the strategy kind.

### What observed can reuse

| Match | What RESTest can offer |
|---|---|
| Parameter or property name | Values from successful replies under names the document requests |
| Accepted input | Parameters and named body values for another operation, such as a registration password for login |
| Resource kind | An `id` from `GET /owners` for `{ownerId}`, even when the names differ |
| Plural identifier | One identifier for `{ids}` |
| Resource name | A product name for `{productName}`. A single word like `{username}` needs its own name |
| Named shape | An object from a reply with `readOnly` properties removed. RESTest changes one value when possible and records when it cannot |

RESTest excludes deletions, fuzzing requests and mutations from accepted inputs.
It checks type, string length and closed lists before offering values.
See [memory settings](settings.md#memory) for lookup order and limits.

See [Getting the seed back](switches.md#getting-the-seed-back) for all four dependencies on replies.
Use [`--store`](report.md#runsqlite) to inspect recorded exchanges.
Lost requests and requests still pending at shutdown have no record.

## Choosing instead of ordering

A `weighted` map asks every member and draws among **only the answers** in proportion to their weights.
In the clinic plan, dictionaries have weight 50. If only samples and invention answer, they split the draw 20 to 25.

- Use at least two sources with whole weights from 1 to 100 totalling 100.
- For named lists, use `weighted: {random: 30, example: 10, dictionary: {clinic: 40, bodies: 20}}`.
- RESTest asks in a fixed order regardless of key order.
  It tries `example`, `random`, `observed`, `dictionaries`, `default`, `enum`, then individual dictionaries by name.
- When invention builds a body, it asks the same strategy for properties without asking itself again.
  In a group of `random` and `default`, only `default` can answer that inner query.

## Changing one thing in a request that worked

A `mutation` strategy selects a request the API accepted for that operation.
If none qualifies or no change applies, RESTest builds an ordinary request from the listed sources.
The default plan uses the same sources as `nominal` for this fallback.

RESTest records the original request, the change and the expectation of refusal.
See [mutation settings](settings.md#mutation) for all 15 changes and [switch files](switches.md#breaking-things-in-more-ways) to compare them.

| Target | Possible changes |
|---|---|
| One parameter or nested property | Omit a required value, exceed a bound, or send `AVAILABLE` outside a list containing only `available` |
| A declared format | Send `2021-02-30` for a date, `a@b.` for email or `256.1.1.1` for IPv4 |
| A type | Replace an integer with `1.5`. Wrong types draw on built-in values, independently of your dictionaries |
| A numeric width | Try `2147483648` for `int32`. Inside bodies a further candidate can test parser length limits |
| A whole JSON body | Change the root type, send zero bytes or use an unsupported media type |
| JSON syntax | Truncate, send plain text, append text, insert a raw newline in a string, omit a colon or add a trailing comma |

RESTest avoids changes that would target a different address or disappear in transit.

- It never drops or empties a path value.
- It never drops or moves a header the client supplies itself.
- It leaves form bodies alone.

## Series of requests around a thing the run created

When `sequences` draws a creation, RESTest chooses among the series the document supports.
Other turns use the strategy sources normally. The default plan uses the same sources as `nominal`.

1. RESTest sends a `POST`, such as `POST /owners`.
2. It looks for the new identifier in the reply, then in `Location`. It ignores identifiers inside lists.
3. It sends later steps ahead of ordinary turns, waiting for each reply.
   A failed prerequisite stops the series. A `POST` ending in a path parameter only qualifies for repeated creation.

| Series | Steps after creation |
|---|---|
| `readAfterDelete` | Read, delete, read again and check resources below the deleted one |
| `deleteTwice` | Delete twice |
| `writeUnderDeleted` | Delete, then add or change a resource below it |
| `putTwice` | Replace, read, repeat the replacement and read again |
| `safeGet` | Read, make other reads and repeat the original read |
| `createTwice` | Repeat the creation |

Each step records its series, position and earlier exchanges.
Replies stay within the series. See [series settings](settings.md#sequences) to choose which series can run.

## The first round of a run

The **opening lap** tries each eligible operation once before random draws, within the budget.
It uses the first `nominal` strategy or, failing that, the first strategy other than `fuzzing`.
A plan with only `fuzzing` skips the lap.

| Stage | Operations |
|---|---|
| 1 | List resources, such as `GET /owners` |
| 2 | Create with `POST` |
| 3 | Read one resource, such as `GET /owners/{ownerId}` |
| 4 | Change with `PUT` or `PATCH` |
| 5 | Delete |

Between stages RESTest [waits for replies](settings.md#schedule) so later requests can use earlier identifiers.

- Outside groups, sources keep their positions. RESTest uses only sources the strategy names.
- Inside groups, RESTest tries closed lists, observed values, dictionaries, samples, defaults and invention in order.
- RESTest omits optional parameters but includes documented bodies even when optional.
- For `GET` and `HEAD`, RESTest omits optional bodies and excludes operations that require one.

## Which operations a run may touch

Omit `operations` to allow all testable operations. When you give both filters, each operation must match both.

| Filter | Accepted values |
|---|---|
| `methods` | HTTP methods in any case. Use `[GET, HEAD, OPTIONS, TRACE]` for safe methods. This excludes searches using `POST` |
| `only` | A declared `operationId` or a method and path as in the document |

## What a run tells you about a plan

RESTest warns about missing dictionaries, unknown operations under `only` and sources after invention.
It stops on an unreadable plan to avoid losing operation filters.
See [what the schema checks](schemas.md#what-a-schema-cannot-say) before running.

## How much of a run pushes at the API

[Compare shares](switches.md#how-much-of-the-run-each-strategy-gets) or
[remove fuzzing draws](switches.md#values-nobody-sensible-would-send) while accounting for mutations.
