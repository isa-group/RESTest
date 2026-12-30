# The switches

Compare two runs that differ by one idea to measure its effect. This comparison is an **ablation**.

[Start the clinic](manual/03-a-first-run.md#a-practice-api) and run the baseline.

```bash
restest run http://localhost:9966/petclinic/v3/api-docs --budget 30s --seed 7 --out baseline
```

[Reset the clinic](manual/03-a-first-run.md#running-it-again) by removing and recreating its container.
Run again with the same seed and budget, this time without the opening lap.

```bash
restest run http://localhost:9966/petclinic/v3/api-docs --budget 30s --seed 7 --out comparison --set schedule.openingLap=false
```

Compare the results and the `settings` entries in each `report.json`. Repeat with other seeds.
A [seed alone](#getting-the-seed-back) cannot reproduce choices that depend on replies.
See [every setting](settings.md#every-setting) for definitions and [precedence](settings.md#the-four-places-a-setting-can-be-given) for overrides.

## Every switch

### Reaching every operation, and early

Compare [scheduling](settings.md#schedule), [memory](settings.md#memory) and [generation](settings.md#generation).
The lookup order, plural gaps and name gaps need `memory.identifiersByResource`.

| Switch | Default | Idea | What the run loses when off |
|---|---|---|---|
| `schedule.openingLap` | `true` | The opening lap | An initial request per eligible operation before random draws |
| `memory.identifiersByResource` | `true` | Identifiers by resource | Lookup by resource kind for path identifiers |
| `memory.identifiersByResourceFirst` | `true` | The order identifiers are looked for in | Priority for likely resource identifiers over matching names |
| `generation.impliedFormats` | `true` | Implied kinds | Values inferred from names or descriptions |
| `memory.rememberAcceptedRequests` | `true` | Accepted values | Reuse of values from accepted requests across operations |
| `memory.pluralIdentifiers` | `true` | Plural and name gaps | Single identifiers for plural gaps such as `{ids}` |
| `memory.namesByResource` | `true` | Plural and name gaps | Resource names for gaps such as `{productName}` |
| `generation.omitHalProperties` | `true` | HAL's own properties | Removal of `_links` and `_embedded` from request bodies |
| `generation.freshWhereMade` | `true` | Made afresh | Fresh alternatives to remembered values in `POST` bodies |
| `generation.optionalParametersBySize` | `true` | Optional parameters by number | Preference for requests with few optional parameters |

### Breaking things in more ways

These rows describe [changes to accepted requests](settings.md#mutation) and [series](settings.md#sequences).
Other sources can still supply invalid values.

| Switch | Default | Idea | What the run loses when off |
|---|---|---|---|
| `mutation.violations` | `true` | One value changed | All deliberate changes to accepted requests |
| `mutation.dropRequired` | `true` | One value changed | Omission of a required field or parameter |
| `mutation.wrongLocation` | `true` | One value changed | Moving a required parameter to another location |
| `mutation.wrongType` | `true` | One value changed | Substitution of a different type |
| `mutation.outsideABound` | `true` | One value changed | Values just outside a bound |
| `mutation.breakAnEnumeration` | `true` | One value changed | Values outside a closed list |
| `mutation.breakAPattern` | `true` | One value changed | Strings that break a pattern |
| `mutation.breakAFormat` | `true` | Words that only look like their format | Plausible but invalid strings such as `2021-02-30` |
| `mutation.sendNull` | `true` | One value changed | Forbidden `null` properties |
| `mutation.sendEmpty` | `true` | One value changed | Forbidden empty strings, lists or objects |
| `mutation.oversize` | `true` | One value changed | Strings and lists beyond their size limits |
| `mutation.wrongRoot` | `true` | Bodies of the wrong shape | A different type at the root of a body |
| `mutation.emptyBody` | `true` | Bodies of the wrong shape | Zero bytes for a required body |
| `mutation.notJson` | `true` | Bodies of the wrong shape | Malformed JSON bodies |
| `mutation.wrongContentType` | `true` | Bodies of the wrong shape | An unsupported media type for an accepted body |
| `mutation.beyondItsWidth` | `true` | Bodies of the wrong shape | Numeric width tests such as `2147483648` for `int32` |
| `sequences.readAfterDelete` | `true` | Series | Reading after deletion |
| `sequences.deleteTwice` | `true` | Series | A second deletion |
| `sequences.writeUnderDeleted` | `true` | Series | Writing below a deleted resource |
| `sequences.putTwice` | `true` | Series | Comparing reads after identical replacements |
| `sequences.safeGet` | `true` | Series | Checking whether reads changed a resource |
| `sequences.createTwice` | `true` | Series | Repeating a creation |

### Judging what came back

Disabling a [check](settings.md#checks) can change the exit code.
It leaves request generation and [raw counts](faults.md#switching-a-check-off) intact.

| Switch | Default | Idea | What the run loses when off |
|---|---|---|---|
| `checks.internalServerError` | `true` | Internal server error | HTTP 500 findings (`F100`) |
| `checks.otherServerError` | `true` | Other server error | Server error findings other than 500 and 501 (`F121`) |
| `checks.replyOffSchema` | `true` | Reply off schema | Reply body schema findings (`F200`) |
| `checks.notImplemented` | `true` | Not implemented | HTTP 501 findings (`F205`) |
| `checks.invalidDataAccepted` | `true` | Invalid data accepted | Findings for accepted invalid changes (`F206`) |
| `checks.noReplyInTime` | `true` | No reply in time | Findings for missing replies on open connections (`F312`) |
| `checks.undeclaredStatusCode` | `true` | Undeclared status code | Undeclared status findings below 500 (`F920`) |
| `checks.undeclaredContentType` | `true` | Undeclared content type | Undeclared content type findings below 500 (`F921`) |

### Run controls and output

Keep these fixed when comparing ideas. Timing and stop conditions can change how many requests fit.
See [engine](settings.md#engine), [schedule](settings.md#schedule), [checks](settings.md#checks) and [report](settings.md#report).

| Switch | Default | Idea | What the run loses when off |
|---|---|---|---|
| `checks.failOnWarnings` | `false` | How a run ends | Exit code 1 for warnings alone |
| `engine.followRedirects` | `false` | Redirections | Following redirects |
| `schedule.stopAfterRequests` | `false` | A run of a known size | A request count limit |
| `report.html` | `true` | The page | The HTML report |
| `schedule.stopWhenTheOpeningLapIsRefused` | `true` | A run the API refuses | Early termination after an opening lap of 401 replies |
| `engine.limitTheRate` | `false` | Rate limit | Minimum spacing between sends |
| `schedule.waitWhenToldTo` | `true` | An API that asks the run to wait | Pauses requested by the API |

Use these files to disable the three controls that default to `true`.

**The page**

```yaml
report:
  html: false
```

**A run the API refuses**

```yaml
schedule:
  stopWhenTheOpeningLapIsRefused: false
```

**An API that asks the run to wait**

```yaml
schedule:
  waitWhenToldTo: false
```

## What leaving each one on costs

| Idea | Cost when enabled |
|---|---|
| The opening lap | One request per eligible operation and [waits between stages](settings.md#schedule) within the budget |
| Identifiers by resource | Memory for objects grouped by resource kind |
| The order identifiers are looked for in | None beyond the existing lookups |
| Implied kinds | Fewer ordinary strings where RESTest infers a format, according to [`generation.impliedFormatChance`](settings.md#generation) |
| Accepted values | Memory for request values. Reusing unique values can cause conflicts |
| Plural and name gaps | Memory for names from lists of strings |
| HAL's own properties | A traversal of the body |
| Made afresh | Fresh values can replace valid references in `POST` bodies according to [`generation.freshWhereMadeChance`](settings.md#generation) |
| Optional parameters by number | Fewer requests with many optional parameters |
| One value changed | Part of the [mutation share](#how-much-of-the-run-each-strategy-gets) and memory for accepted requests per operation under [`mutation.acceptedKept`](settings.md#mutation) |
| Words that only look like their format | Part of the same mutation share |
| Bodies of the wrong shape | Part of the same mutation share |
| Series | The [series share](#how-much-of-the-run-each-strategy-gets) plus later steps ahead of ordinary requests |
| Internal server error | One status check per reply |
| Other server error | One status check per reply |
| Reply off schema | JSON validation can reduce throughput |
| Not implemented | One status check per reply |
| Invalid data accepted | A check of the expected outcome and a status comparison for requests that expect refusal |
| No reply in time | A check of how each unanswered request ended |
| Undeclared status code | A lookup of declared status codes for replies below 500 |
| Undeclared content type | A lookup of declared media types for replies below 500 with bodies |
| How a run ends | Warnings alone can fail a build |
| Redirections | Extra requests when the client follows redirects |
| A run of a known size | A request limit can leave part of the time budget unused |
| The page | Time and disk space for the HTML report |
| A run the API refuses | An early stop can leave part of the budget unused |
| Rate limit | [Spacing between sends](settings.md#engine) can reduce throughput |
| An API that asks the run to wait | [Requested pauses](settings.md#schedule) can reduce throughput and change which operations run |

See [historical measurements](https://github.com/isa-group/RESTest/blob/history/2.0-development/docs/switches.md).

## Switching off one idea

Save one block as `without.yaml` and pass `--settings without.yaml`.
To combine files, merge their entries under each group once.
The three files for changes leave the other types of change available.

**The opening lap**

```yaml
schedule:
  openingLap: false
```

**Identifiers by resource**

```yaml
memory:
  identifiersByResource: false
```

**The order identifiers are looked for in**

```yaml
memory:
  identifiersByResourceFirst: false
```

**Implied kinds**

```yaml
generation:
  impliedFormats: false
```

**Accepted values**

```yaml
memory:
  rememberAcceptedRequests: false
```

**Plural and name gaps**

```yaml
memory:
  pluralIdentifiers: false
  namesByResource: false
```

**HAL's own properties**

```yaml
generation:
  omitHalProperties: false
```

**Made afresh**

```yaml
generation:
  freshWhereMade: false
```

**Optional parameters by number**

```yaml
generation:
  optionalParametersBySize: false
```

**One value changed**

```yaml
mutation:
  dropRequired: false
  wrongLocation: false
  wrongType: false
  outsideABound: false
  breakAnEnumeration: false
  breakAPattern: false
  sendNull: false
  sendEmpty: false
  oversize: false
```

**Words that only look like their format**

```yaml
mutation:
  breakAFormat: false
```

**Bodies of the wrong shape**

```yaml
mutation:
  wrongRoot: false
  emptyBody: false
  notJson: false
  wrongContentType: false
  beyondItsWidth: false
```

**Series**

```yaml
sequences:
  readAfterDelete: false
  deleteTwice: false
  writeUnderDeleted: false
  putTwice: false
  safeGet: false
  createTwice: false
```

**Internal server error**

```yaml
checks:
  internalServerError: false
```

**Other server error**

```yaml
checks:
  otherServerError: false
```

**Reply off schema**

```yaml
checks:
  replyOffSchema: false
```

**Not implemented**

```yaml
checks:
  notImplemented: false
```

**Invalid data accepted**

```yaml
checks:
  invalidDataAccepted: false
```

**No reply in time**

```yaml
checks:
  noReplyInTime: false
```

**Undeclared status code**

```yaml
checks:
  undeclaredStatusCode: false
```

**Undeclared content type**

```yaml
checks:
  undeclaredContentType: false
```

## Switching off a whole family

Compare the defaults with each of these three files. Keep the checks unchanged.

- **Reach** combines the first table except lookup order, which has no effect without resource lookup.
- **Break** disables changes and series. Their strategies fall back to ordinary requests. The `fuzzing` share stays the same.
- **Both** combines those files.

**Reach**

```yaml
schedule:
  openingLap: false

generation:
  optionalParametersBySize: false
  impliedFormats: false
  omitHalProperties: false
  freshWhereMade: false

memory:
  identifiersByResource: false
  rememberAcceptedRequests: false
  pluralIdentifiers: false
  namesByResource: false
```

**Break**

```yaml
mutation:
  violations: false

sequences:
  readAfterDelete: false
  deleteTwice: false
  writeUnderDeleted: false
  putTwice: false
  safeGet: false
  createTwice: false
```

**Both**

```yaml
schedule:
  openingLap: false

generation:
  optionalParametersBySize: false
  impliedFormats: false
  omitHalProperties: false
  freshWhereMade: false

memory:
  identifiersByResource: false
  rememberAcceptedRequests: false
  pluralIdentifiers: false
  namesByResource: false

mutation:
  violations: false

sequences:
  readAfterDelete: false
  deleteTwice: false
  writeUnderDeleted: false
  putTwice: false
  safeGet: false
  createTwice: false
```

## What is not a switch

Start from `restest run --print-campaign` for the version under test.
An older [plan](campaign-format.md) can omit strategies or use an incompatible format.

| Comparison | Change |
|---|---|
| Dictionary | Omit `--dictionary`. Keep `dictionaries` in the plan |
| Samples or defaults | Remove `example` or `default` from each group and redistribute its weight. Keep `enum` for closed lists |
| Credentials | Omit `--auth` and unset `RESTEST_AUTH` |
| Whole objects from replies | Remove `observed` to disable all reuse through that source, including resource lookup |
| Variants within one change | The six malformed JSON variants share one switch. Implied formats also switch together |
| Request headers | No switch changes the preference for JSON in `Accept` |

### How much of the run each strategy gets

Run `restest run --print-campaign` to see the default shares. Change `share` in the plan and keep the total at 100.
Disabling a strategy through settings preserves its share for ordinary requests.
Removing it redistributes the draws according to your new shares.

### Values nobody sensible would send

Remove the `fuzzing` strategy and redistribute its share to stop those draws.
`mutation.wrongType` can still draw individual values from the same list.

### The memory of what the API returned

Save this plan as `without-observed.yaml`.
It removes `observed` from three groups and scales the remaining weights from 15, 20, 40 and 5 to 19, 25, 50 and 6.

```yaml
version: 2

strategies:

  - name: nominal
    share: 45
    kind: nominal
    sources:
      - source: enum
      - weighted: {example: 19, random: 25, dictionaries: 50, default: 6}

  - name: sequences
    share: 15
    kind: sequences
    sources:
      - source: enum
      - weighted: {example: 19, random: 25, dictionaries: 50, default: 6}

  - name: mutation
    share: 30
    kind: mutation
    sources:
      - source: enum
      - weighted: {example: 19, random: 25, dictionaries: 50, default: 6}

  - name: fuzzing
    share: 10
    kind: fuzzing
    sources:
      - source: random
```

## Getting the seed back

Remove four dependencies on replies to repeat random choices with `--seed`.
Use `--campaign without-observed.yaml` for `observed` and save the following as `independent.yaml`.
Pass `--settings independent.yaml` to disable changes to accepted requests, series and requested waits.

```yaml
mutation:
  violations: false

sequences:
  readAfterDelete: false
  deleteTwice: false
  writeUnderDeleted: false
  putTwice: false
  safeGet: false
  createTwice: false

schedule:
  waitWhenToldTo: false
```

RESTest then omits the warning about reply-dependent choices.
Time limits can still change the number of requests. See [run limits](settings.md#schedule).
