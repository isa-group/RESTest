# The plan file

Pass `--campaign plan.yaml` to choose which operations RESTest tests and where it gets request values.
Without a file, RESTest uses its own plan. Print it with `restest run --print-campaign`.

## What a plan says

[Start the clinic](manual/03-a-first-run.md#a-practice-api) and save this as `plan.yaml` to test two reads.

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
  only: [listOwners, getOwner]
```

```bash
restest run http://localhost:9966/petclinic/v3/api-docs --budget 30s --campaign plan.yaml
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

Use whole shares from 1 to 100 totalling 100.
After the [opening lap](#the-first-round-of-a-run), RESTest draws a strategy by share for each new request.
Later steps of a series keep their strategy and take priority over new draws.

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
| Resource kind | An `id` from `GET /api/owners` for `{ownerId}`, even when the names differ |
| Plural identifier | One identifier for `{ids}` |
| Resource name | A product name for `{productName}`. A single word like `{username}` needs its own name |
| Named shape | An object from a reply with `readOnly` properties removed. RESTest changes one value when possible and records when it cannot |

RESTest excludes deletions, fuzzing requests and mutations from accepted inputs.
It checks type, string length and closed lists before offering values.
See [memory settings](settings.md#memory) for lookup order and limits.

See [Getting the seed back](switches.md#getting-the-seed-back) for all four dependencies on replies.
Use [`--store`](report.md#runsqlite) to inspect requests and replies.
Lost requests and requests still pending at shutdown have no record.

## Choosing instead of ordering

A `weighted` map asks every member and draws among **only the answers** in proportion to their weights.
In the clinic plan, dictionaries have weight 50. If only samples and invention answer, they split the draw 20 to 25.

- Use at least two sources with whole weights from 1 to 100 totalling 100.
- For named lists, use `weighted: {random: 30, example: 10, dictionary: {clinic: 40, bodies: 20}}`.
- RESTest asks in a fixed order regardless of key order.
  It tries `example`, `random`, `observed`, `dictionaries`, `default`, `enum`, then individual dictionaries by name.

For each nested value, `random` first asks the other sources in the strategy.
If none answers, it tries to invent a value.

In some `POST` bodies, [`generation.freshWhereMade`](settings.md#generation) lets `random` invent a value even when `observed` answers.
RESTest keeps the observed value if the property name suggests one or more identifiers.

- In a group of `random` and `default`, RESTest uses any sendable default for that part regardless of the weights.
- If several other sources in the group answer, RESTest still chooses among them by weight.

## Changing one thing in a request that worked

A `mutation` strategy selects a request the API accepted for that operation.
If none qualifies or no change applies, RESTest builds an ordinary request from the listed sources.
See [mutation settings](settings.md#mutation) for the changes RESTest can make.

RESTest avoids changes that would target a different address or disappear in transit.

- It never drops or empties a path value.
- It never drops or moves a header the client supplies itself.
- It leaves form bodies alone.

## Series of requests around a thing the run created

A `sequences` strategy uses its listed sources for each request.
When it draws a `POST`, RESTest chooses among the [series](settings.md#sequences) the document supports.

1. RESTest sends the `POST`, such as `POST /api/owners`.
2. For steps that need the new identifier, RESTest checks the reply body and then `Location`.
   It ignores identifiers inside lists.
3. RESTest waits for each reply before sending the next step. A failed prerequisite stops the series.

If the path ends in a parameter, RESTest treats the address as an existing resource.
It can repeat that `POST` but cannot identify a new resource for other steps.
Replies stay within the series.

## The first round of a run

The **opening lap** tries each eligible operation once before random draws, within the budget.
It uses the first `nominal` strategy or, failing that, the first strategy other than `fuzzing`.
A plan with only `fuzzing` skips the lap.

| Stage | Operations |
|---|---|
| 1 | List resources, such as `GET /api/owners` |
| 2 | Create with `POST` |
| 3 | Read one resource, such as `GET /api/owners/{ownerId}` |
| 4 | Change with `PUT` or `PATCH` |
| 5 | Delete |

Between stages RESTest [waits for replies](settings.md#schedule) so later requests can use earlier identifiers.

- Outside `weighted` groups, sources keep their positions. RESTest uses only sources the strategy names.
- Inside a `weighted` group, the opening lap replaces the [usual draw](#choosing-instead-of-ordering) with its own order.
  RESTest takes the first answer from `enum`, observed values, dictionaries, samples, defaults and finally `random`.
- RESTest omits optional parameters but includes documented bodies even when optional.
- For `GET` and `HEAD`, RESTest omits optional bodies and excludes operations that require one.

## Which operations a run may touch

Omit `operations` to allow all testable operations. When you give both filters, each operation must match both.

| Filter | Accepted values |
|---|---|
| `methods` | HTTP methods in any case. Use `[GET, HEAD, OPTIONS, TRACE]` for safe methods. This excludes searches using `POST` |
| `only` | A declared `operationId` or a method in capitals, one space and the path exactly as the document writes it |

## What a run tells you about a plan

RESTest warns about missing dictionaries and unknown operations under `only`.
It also warns when a source follows `random` or a group containing `random`.
RESTest rarely reaches that source because `random` usually supplies a value.
It stops on an unreadable plan to avoid losing operation filters.
See [what the schema checks](schemas.md#what-a-schema-cannot-say) before running.

## How much of a run pushes at the API

[Compare shares](switches.md#how-much-of-the-run-each-strategy-gets) or
[remove fuzzing draws](switches.md#values-nobody-sensible-would-send).
Mutations can still send individual values from the `fuzzing` list.
