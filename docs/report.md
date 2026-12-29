# Reading a run report

Open `restest-out/report.html` for an overview. For scripts, read `report.json` and check
the [process exit code](command-line.md#exit-codes).

| To find | Look here |
|---|---|
| Target, progress and final counts | [Console](#on-the-screen) and [summary](#the-summary) |
| Why testing stopped | [Verdict](#verdict) and [credentials](#unauthorized) |
| What RESTest tested | [Operations](#operations) and [unchecked replies](#notchecked) |
| Why requests slowed down | [Waits](#toldtowait), [engine](#engine) and [timeline](#timeline) |
| What went wrong | [Fault codes](faults.md), [examples](#findings) and [totals](#totals) |
| Results for a script | [JSON reference](#reportjson) and [jq examples](#reading-it-with-jq) |
| Requests and replies | [HTML](#reporthtml) or the optional [SQLite database](#runsqlite) |

## Where the files go

RESTest writes to `restest-out/` in the current directory unless you set `--out`.
Reusing a directory can replace a stored run even if you omit `--store`.
Give each run you want to keep a separate directory.

```bash
restest run openapi.yaml --url http://localhost:8080 --out runs/before-the-fix
```

## On the screen

### Before the first request

```
RESTest testing Swagger Petstore - OpenAPI 3.0 at https://petstore3.swagger.io/api/v3

19 of 19 operations can be tested, seed 2692467261078506747, budget 10s
  2 of them ask for an API key that was not given (api_key, in the header api_key): --auth <key> gives it
  what it sends depends on the API's own replies, so the seed alone does not repeat this run; --store keeps what it sent
```

- An **eligible operation** is one RESTest can test and the plan allows.
- A **turn** gives an operation a chance to send one request.
- An **attempt** is a request RESTest tried to send, even if it never left the machine.

| Look for | Meaning |
|---|---|
| `RESTest testing` | API title and [base address](command-line.md#base-address) |
| `operations can be tested` | Eligible operations, seed and time budget. Some eligible operations may never get a turn |
| `goes with` or `goes with none` | Where RESTest sends a credential, how it masks it or why it cannot use it |
| `ask for an API key` | Operations that may refuse requests without [credentials](command-line.md#handing-over-a-key-or-a-token) |
| `declares an API key it asks for on no operation` | The document defines a key without requiring it |
| `left alone by the plan` | Operations the [plan](campaign-format.md) excludes |
| `the seed alone does not repeat this run` | Earlier replies can influence later requests. See [reproducibility](switches.md#getting-the-seed-back) |
| `setting(s)` | Check `--print-settings` for effective values and their sources |
| `no rate is kept to` | Set `engine.limitTheRate=true` to enforce the configured rate |
| `part(s) of the document could not be read` | Up to five issues. See [all issues](#documentissues) |

RESTest also sends diagnostics to standard error. Look for lines starting with `restest:`.

### While it runs

The console shows [faults](faults.md#how-a-fault-looks-on-the-screen) as RESTest finds them.
By default it prints up to 50 findings, including up to 10 warnings. [Console limits](settings.md#report) leave totals unchanged.

### The summary

This example uses the Web Fuzzing Dataset pet store container (`webfuzzing/wfd-swagger-petstore`)
with `--budget 1m --seed 42`.

```
514920 requests to 19 operations in 1m 0s, 1% of it idle
  opening lap: 19 requests in 185ms, 12 of 19 operations answered 2xx
  119648 2xx, 2 3xx, 139923 4xx, 245169 5xx, 10178 no reply
  40833 of them were pushing at the API with values nobody sensible would send, which accounts for some of the 139923 refusals above
  64658 of them changed one thing in a request the API had accepted
  6680 of them were steps of 2296 series about a thing the run created: readAfterDelete 2047, deleteTwice 1740, safeGet 1564, writeUnderDeleted 279, createTwice 1050; 21902 creation(s) meant to begin one were not accepted
  16 operation(s) answered 500, 16 answered some 5xx
247271 errors, on 16 operations:
  245169 x Internal server error  (F100)
        look in the API's log for what failed while it handled the request; the document is not what to fix
  2102 x Invalid data accepted  (F206)
        make the API refuse what its document forbids; where the document forbids more than the API should, loosen the document instead
27559 warnings, on 8 operations, which do not fail the run (checks.failOnWarnings):
  27559 x Reply off schema  (F200)
        the API and its document disagree about the reply's body: compare the places listed with the document, and fix whichever is wrong
some replies could not be checked; report.json names their operations:
  the shape of 414777 replies, on 19 operations: the document gives no shape
  the content type of 165743 replies, on 18 operations: the document declares the status code with no content type
```

#### Time and stopping conditions

The first line gives recorded [attempts](#before-the-first-request), operations, elapsed time and idle time.
Each percentage is a share of `wallClock`, the time the [engine](#engine) ran.

| Text on the first line | Meaning |
|---|---|
| `% of it idle` | No requests in flight |
| `% waiting as the API asked` | Idle time during [API pauses](#toldtowait) |
| `% keeping to the rate it was given` | Idle time while [the rate limit](#engine) prevented the next request |
| `cut short` | Someone [stopped the run](command-line.md#stopping-a-run) |
| `stopped: the API answered 401 to every request of the opening lap` | The API [refused the opening lap](#unauthorized) |

RESTest shows each optional percentage only if it rounds to at least 1%.

#### Requests and replies

| Look for | Meaning |
|---|---|
| `nothing was tested` | RESTest recorded no attempts. Check standard error |
| `opening lap` | Requests, time and successful operations in the [opening lap](campaign-format.md#the-first-round-of-a-run). Here `cut short` applies to the lap alone |
| `2xx`, `4xx`, `5xx`, `no reply` | Attempts by status class. `no reply` means no recorded status |
| `pushing` | Requests with unusual values. A refusal may be expected |
| `changed one thing` | Requests derived by changing an accepted request |
| `steps` and `creation(s)` | [Series](campaign-format.md#series-of-requests-around-a-thing-the-run-created) steps by kind and failed attempts to start a series |
| `told to wait` | Global and per-operation waits, durations and skipped [turns](#before-the-first-request) |
| `operation(s) answered 500` | Distinct operations returning `500` and any `5xx`. The second count includes the first |

#### Findings and gaps

| Look for | Meaning |
|---|---|
| `no faults found` | No enabled check reported a fault. Check for missing replies before treating this as success |
| `errors` and `warnings` | Findings and affected operations, then counts and advice by [fault code](faults.md#errors-and-warnings) |
| `some replies could not be checked` | Counts by check and [reason](#notcheckedreason) |
| `operations could not be tested` | Up to five examples. See [the full list](#skippedoperations) |
| `lists of values could not be read` | [Dictionaries](#dictionaries) RESTest rejected |

### The last lines

```
report written to restest-out/report.json (1.5 MiB)
page written to restest-out/report.html (1.5 MiB)
the run itself was not kept; pass --store to keep every request and reply
```

- **Files.** Check the paths and sizes. Without `--store`, RESTest skips [SQLite](#runsqlite).
  It also reports when it replaces an earlier stored run.
- **Skipped test cases.** RESTest could not assemble some requests.
- **Repeated keys.** RESTest masks credentials echoed in replies. If masking prevents JSON parsing,
  look for `keyHidden`.
- **Missing exchanges.** Standard error reports outstanding requests even on exit `0` or `1`.
  Requests lost inside RESTest can cause exit `4`.

## `report.json`

RESTest writes a temporary file and renames it when complete.
A complete file can still describe a partial run.

- The table lists top-level keys in file order. Empty lists stay present. Nested optional fields can be absent.
- `moment` values use UTC (`2026-10-03T09:21:07.412Z`).
- `length of time` values are ISO 8601 durations (`PT10.4S` means 10.4 seconds).
- [Limits](#limits) restrict examples and body excerpts. They do not reduce fault counts.

| Key | Value | Meaning |
|---|---|---|
| `tool` | object | [Program and version](#tool) |
| `faultCatalogue` | object | [Catalogue and version](#faultcatalogue) |
| `createdAt` | moment | Report creation time |
| `api` | object | [API title and base address](#api) |
| `run` | object | [Plan file, settings file and whether the run used `--store`](#run) |
| `cutShort` | `true` or `false` | Whether an external interruption stopped testing |
| `verdict` | text | [Run result](#verdict). Check the exit code separately |
| `unauthorized` | object or `null` | [Details of an initial `401` stop, otherwise `null`](#unauthorized) |
| `toldToWait` | object or `null` | [API pauses, or `null` when waiting is disabled](#toldtowait) |
| `totals` | object | [Request and fault counts, affected operations and elapsed time](#totals) |
| `operations` | list | [Operation states and results](#operations) |
| `skippedOperations` | list | [Operations RESTest could not test and why](#skippedoperations) |
| `documentIssues` | list | [Problems reading the specification](#documentissues) |
| `keysNotGiven` | list | [Missing API keys](#keysnotgiven) |
| `notChecked` | list | [Checks that could not judge replies, grouped by reason](#notchecked) |
| `dictionaries` | object | [Accepted and rejected dictionaries](#dictionaries) |
| `limits` | object | [Limits on detailed examples and body excerpts](#limits) |
| `settings` | list | [Effective settings and sources](#settings) |
| `engine` | object | [Timing and concurrency](#engine) |
| `phases` | list | [Opening lap statistics, when present](#phases) |
| `timeline` | object | [Outcome counts by time interval](#timeline) |
| `replies` | object | [Attempts by outcome](#replies) |
| `serverErrors` | object | [Operations returning `500` or any `5xx`](#servererrors) |
| `faultsByCategory` | list | [Faults by kind](#faultsbycategory) |
| `faultsByStatus` | list | [Faults by kind and status class](#faultsbystatus) |
| `faultsByOperation` | list | [Counts and first and last occurrences by operation and kind](#faultsbyoperation) |
| `findings` | list | [Selected examples with exchanges and `curl` commands](#findings) |

### `tool`

| Key | Value | Meaning |
|---|---|---|
| `name` | text | `RESTest` |
| `version` | text | RESTest version, or `unknown` for an unpackaged build without version information |

### `faultCatalogue`

| Key | Value | Meaning |
|---|---|---|
| `name` | text | `Web Fuzzing Commons` |
| `version` | text | Catalogue version, currently `0.9.0` |

RESTest assigns its own codes [`F920` and `F921`](faults.md#the-catalogue).

### `api`

| Key | Value | Meaning |
|---|---|---|
| `title` | text | The title the document gives the API |
| `baseUrl` | text | The address requests were sent to |

### `run`

The report omits the raw command line because it can contain credentials.

```json
{
"run": {"plan": null, "settingsFile": null, "stored": false}
}
```

| Key | Value | Meaning |
|---|---|---|
| `plan` | text or `null` | Path from `--campaign`, or `null` for the built-in plan |
| `settingsFile` | text or `null` | Path from `--settings`, or `null` if omitted |
| `stored` | `true` or `false` | Whether the run used `--store`. This does not guarantee a record for every request |

### `verdict`

The first matching row determines the verdict.

| Word | Ends with | When |
|---|---|---|
| `stopped` | `130` or `143` | An external interruption stopped the run |
| `unauthorized` | `5` | RESTest stopped after the API [refused the opening lap](#unauthorized) |
| `nothingTested` | `3` | The report recorded no attempts |
| `nothingAnswered` | `3` | No recorded attempt produced a complete reply |
| `errorsFound` | `1` | At least one error |
| `failedOnWarnings` | `1` | Warnings without errors and `checks.failOnWarnings=true` |
| `noErrorsFound` | `0` | No errors. Warnings may still appear |

**Use the process exit code in automation.** The report counts recorded exchanges.
The command also counts requests still outstanding when RESTest stops waiting.

- If every request remains outstanding, the report can say `nothingTested` while the command treats the run as `nothingAnswered`.
  The command returns `3` because it received no complete reply.
- An internal failure can return `4` even when the file shows an ordinary verdict.
- For an external stop, the [exit code](command-line.md#exit-codes) depends on the signal.

### `unauthorized`

By default, RESTest stops early when every request in the opening lap receives `401`.
RESTest waits for every request in the lap to finish before declaring a refusal.
If a request in the lap ends without a reply, the run continues.
Any status other than `401`, such as `403`, also prevents this stop if it arrives before RESTest decides.

Set `schedule.stopWhenTheOpeningLapIsRefused=false` to disable it.

Other runs record `null`. This example shows a refused credential.

```json
{
"unauthorized": {"at": "2026-10-28T12:00:00.181Z", "lapRequests": 9, "keysHeld": [{"in": "header", "name": "Authorization"}]}
}
```

| Key | Value | Meaning |
|---|---|---|
| `at` | moment | When RESTest decided to stop sending. Outstanding exchanges can still finish |
| `lapRequests` | number | Number of requests in the opening lap |
| `keysHeld` | list | Credential locations for [eligible operations](#before-the-first-request). See [missing keys](#keysnotgiven) for credentials the run lacked |

### `unauthorized.keysHeld[]`

| Key | Value | Meaning |
|---|---|---|
| `in` | text | [Location](#keysnotgivenin) in the request |
| `name` | text | Header, parameter, cookie or field name |

### `toldToWait`

A `429` pauses the operation. A `503` requires a readable `Retry-After` header to trigger a pause.

1. RESTest uses `Retry-After` when possible. For a `429` without a usable value, it starts at `schedule.firstGuessedWait`.
2. Consecutive guesses double up to `schedule.longestGuessedWait`.
3. Queued requests can still reach a paused operation. If another operation must wait too,
   RESTest pauses the whole API, including queued requests.
4. After the wait, RESTest builds new requests. It does not retry the refused request.

Wait durations end when RESTest stops sending. A queued request that never gets its turn can count as `noReply`.
With `schedule.waitWhenToldTo=false`, RESTest skips pauses and writes `null`. Enabled [fault checks](faults.md) still apply.

Here one operation waited 12 times while other operations could continue.

```json
{
"toldToWait": {"idle": "PT0S", "wholeApi": {"times": 0, "waited": "PT0S"}, "operations": [{"operation": "createTeleTan", "times": 12, "stated": 0, "waited": "PT41S", "turnsSkipped": 57728}]}
}
```

With waiting enabled but no pauses, the durations and counts are zero and `operations` is empty.

| Key | Value | Meaning |
|---|---|---|
| `idle` | length of time | Idle time while the whole API or all eligible operations waited |
| `wholeApi` | object | Number and duration of global pauses |
| `operations` | list | Operations in order of first pause |

### `toldToWait.wholeApi`

| Key | Value | Meaning |
|---|---|---|
| `times` | number | How many waits of the whole API began |
| `waited` | length of time | How long they lasted, in all |

### `toldToWait.operations[]`

| Key | Value | Meaning |
|---|---|---|
| `operation` | text | The operation, by the name the document gives it |
| `times` | number | Number of pauses. Replies to earlier requests can extend an existing pause |
| `stated` | number | Pauses with an explicit `Retry-After` value |
| `waited` | length of time | Total pause duration |
| `turnsSkipped` | number | Turns skipped during individual pauses, excluding global pauses |

### `totals`

| Key | Value | Meaning |
|---|---|---|
| `requests` | number | Recorded attempts, including failures |
| `operations` | number | Operations with at least one recorded attempt |
| `faults` | number | Total findings, including repeats |
| `faultKinds` | number | Distinct fault codes |
| `operationsWithFaults` | number | Operations with at least one finding |
| `errors` | number | Error count |
| `warnings` | number | Warning count. Errors plus warnings equal `faults` |
| `operationsWithErrors` | number | Operations with errors |
| `operationsWithWarnings` | number | Operations with warnings. An operation can count in both groups |
| `faultsWrittenInFull` | number | Examples in `findings` |
| `faultsCountedOnly` | number | Findings omitted from `findings` because of either size limit |
| `elapsed` | length of time | Run duration, including time spent reading the specification |

### `operations[]`

`state` tells you whether RESTest tested the operation. `replies.byClass` groups its attempts by status class.
Readable operations follow document path order. Unreadable operations come last and may lack a method and path.

The first two entries from a pet-clinic run follow.

```json
{
"operations": [
  {"operation": "getVisit", "method": "GET", "path": "/api/visits/{visitId}", "summary": "Get a visit by ID",
   "state": "tested", "requests": 148, "replies": {"byClass": {"2xx": 10, "4xx": 86, "5xx": 52}}},
  {"operation": "updateVisit", "method": "PUT", "path": "/api/visits/{visitId}", "summary": "Update a visit by ID",
   "state": "tested", "requests": 147, "replies": {"byClass": {"2xx": 1, "4xx": 110, "5xx": 36}}}
]
}
```

Match `operation` with [`faultsByOperation`](#faultsbyoperation) to find the corresponding faults.

| Key | Value | Meaning |
|---|---|---|
| `operation` | text | Identifier used throughout the report |
| `method` | text | HTTP method, when available |
| `path` | text | Path template, when available |
| `summary` | text | Optional description from the document |
| `state` | text | [Operation state](#operationsstate) |
| `reason` | text | Reason if RESTest could not test the operation |
| `requests` | number | Recorded attempts |
| `replies` | object | Outcomes by status class |

### `operations[].state`

| Word | What it means |
|---|---|
| `tested` | RESTest recorded at least one attempt |
| `notReached` | Eligible but no recorded attempt. Time may have run out or request generation failed |
| `couldNotBeTested` | Unreadable or unsupported operation. See `skippedOperations` |
| `leftAloneByThePlan` | The plan excluded this operation |

### `operations[].replies`

| Key | Value | Meaning |
|---|---|---|
| `byClass` | object | Status class counts for this operation, including `noReply` |

### `skippedOperations[]`

The console shows up to five skipped operations. This list includes all skips and excludes operations the plan filters out.

| Key | Value | Meaning |
|---|---|---|
| `operation` | text | The `operationId`, or method and path for missing or duplicate identifiers |
| `reason` | text | Why it could not be tested |

### `documentIssues[]`

Check the location and effect before deciding whether to fix the document. Example from pet-clinic.

```json
{
"documentIssues": [
  {"location": "info", "message": "attribute info.license.extensions is unexpected", "effect": "document"}
]
}
```

| Key | Value | Meaning |
|---|---|---|
| `location` | text | Location such as `paths./pets.get.parameters[2]` |
| `message` | text | Problem description |
| `operation` | text | Affected operation, when available |
| `effect` | text | [Effect on testing](#documentissueseffect) |

### `documentIssues[].effect`

| Word | What it means |
|---|---|
| `operationSkipped` | RESTest skips the operation |
| `degraded` | RESTest has less information to test the operation |
| `renamed` | RESTest uses a different name to avoid a duplicate identifier |
| `leftOut` | RESTest omits an unusable declaration, such as a path parameter without a matching placeholder |
| `document` | A document issue, including server or security declarations specific to one operation |

### `keysNotGiven[]`

Check this list if requests receive `401`. It includes missing keys that eligible operations request.
A key that no operation requests can appear on the console alone.

```json
{
"keysNotGiven": [{"scheme": "api_key", "in": "header", "name": "X-API-Key", "operations": 3}]
}
```

| Key | Value | Meaning |
|---|---|---|
| `scheme` | text | The name the document gives the key |
| `in` | text | Where it would go: one of the words below |
| `name` | text | The name it would go under there |
| `operations` | number | How many of the operations that can be tested ask for it |

### `keysNotGiven[].in`

| Word | Where the key would go |
|---|---|
| `header` | A header of the request |
| `query` | A parameter in the query of the address |
| `cookie` | A cookie |
| `formField` | A field of a body written as a web form |

### `notChecked[]`

The code identifies the check. RESTest uses `200` for schemas, `920` for status codes and `921` for content types.

Each entry counts replies an enabled check could not judge for one reason, largest count first.
One reply can appear under multiple checks. An empty list does not guarantee
[complete coverage](known-limitations.md#gaps-in-checks).

This example shows two checks on restcountries. Each operation list shows only its first two entries.

```json
{
"notChecked": [
  {"code": 200, "id": "SCHEMA_INVALID_RESPONSE",
   "label": "F200:Schema Violation: Received A Response From API With A Structure/Data That Is Not Matching Its Schema",
   "what": "the shape", "reason": "noShapeDeclared",
   "why": "the document gives no shape",
   "replies": 287676,
   "operations": [{"operation": "v1All", "replies": 13077}, {"operation": "v1Alphacode", "replies": 13077}]},
  {"code": 921, "id": "RESTEST_UNDECLARED_CONTENT_TYPE",
   "label": "F921:A Content Type The Document Does Not Declare",
   "what": "the content type", "reason": "noContentTypeDeclared",
   "why": "the document declares the status code with no content type",
   "replies": 286159,
   "operations": [{"operation": "v1All", "replies": 13077}, {"operation": "v1Alphacode", "replies": 13077}]}
]
}
```

| Key | Value | Meaning |
|---|---|---|
| `code` | number | Numeric fault code, such as `200` for `F200` |
| `id` | text | [Catalogue key](faults.md#the-catalogue), such as `SCHEMA_INVALID_RESPONSE`, or a RESTest key starting with `RESTEST_` |
| `label` | text | Code and name, as in [`faultsByCategory[]`](#faultsbycategory) |
| `what` | text | Aspect of the reply under review |
| `reason` | text | [Reason code](#notcheckedreason) |
| `why` | text | Console explanation |
| `replies` | number | Replies affected |
| `operations` | list | Affected operations, highest count first |

### `notChecked[].operations[]`

| Key | Value | Meaning |
|---|---|---|
| `operation` | text | The operation, named as in `skippedOperations` |
| `replies` | number | Affected replies from this operation |

### `notChecked[].reason`

Each check records at most one reason per reply. A body with no matching media type may
trigger [`F921`](faults.md#f921-undeclared-content-type) without a separate entry for the schema check.

| Reason | Check | When |
|---|---|---|
| `noShapeDeclared` | shape | The response declaration lacks a body schema |
| `notJson` | shape | The document gives a schema for the matching type. The reply media type is neither `application/json` nor a type ending in `+json` |
| `cutShort` | shape | The body exceeded `engine.maxRetainedResponseBytes` |
| `notUtf8` | shape | The reply specifies a character set other than UTF-8 |
| `shapeUnusable` | shape | RESTest could not load or apply the schema, for example because a reference failed |
| `keyHidden` | shape | RESTest could not parse the JSON after masking a credential |
| `noReplyDeclared` | status code | The operation declares no replies |
| `readInPart` | status code, content type | RESTest could read only some response declarations and found no match among them |
| `noContentTypeDeclared` | content type | The response declaration lists no media types |

### `dictionaries`

| Key | Value | Meaning |
|---|---|---|
| `read` | list | Every list of values the run read |
| `refused` | list | Rejected dictionary files |

### `dictionaries.read[]`, `dictionaries.refused[]`

| Key | Value | Meaning |
|---|---|---|
| `name` | text | In `read`: the name the plan calls the list by |
| `from` | text | The file it came from, or the list RESTest carries itself |
| `reason` | text | In `refused`: why it could not be read |

### `limits`

Each limit has a matching [report setting](settings.md#report).

| Key | Value | Meaning |
|---|---|---|
| `writeUpsPerOperationAndKind` | number | Maximum examples per operation and fault code (default 5) |
| `writeUpsInTotal` | number | Maximum examples across the report (default 1,000) |
| `mostBodyBytesKept` | number | Byte limit for each quoted request body, reply body or `sentAs`. Structured values and parameters can be longer |

### `settings[]`

Compare [settings](settings.md) between runs, including defaults.

| Key | Value | Meaning |
|---|---|---|
| `key` | text | Full name, such as `engine.maxConcurrency` |
| `value` | text | Value as text |
| `source` | text | `default`, `worked out` from another setting, `file`, `environment` or `command line` |

### `engine`

| Key | Value | Meaning |
|---|---|---|
| `requestsSent` | number | Attempts the engine finished, including requests it could not assemble and those it never sent before the deadline |
| `wallClock` | length of time | Time the engine ran |
| `idle` | length of time | Time with no request in flight, including [API pauses](#toldtowait) and rate limiting |
| `idleFraction` | number | Idle time divided by `wallClock`, rounded to three decimal places |
| `idleKeepingToTheRate` | length of time | Idle time waiting for the next permitted request under `engine.mostRequestsPerMinute` |
| `meanResponseTime` | length of time | Mean duration across attempts, including failures. Unsent attempts contribute zero time |
| `peakConcurrency` | number | Highest number of concurrent requests |
| `concurrencyLimit` | number | Concurrency limit at the end of the run. It can be lower than the peak |

### `phases[]`

| Key | Value | Meaning |
|---|---|---|
| `name` | text | `opening lap` |
| `startedAt` | moment | When it began |
| `finishedAt` | moment | When it ended |
| `elapsed` | length of time | How long it took |
| `cutShort` | `true` or `false` | Whether the phase ended before RESTest finished its planned requests |
| `requests` | number | Attempts in this phase |
| `operations` | number | Operations attempted |
| `operationsAnswering2xx` | number | Operations with at least one `2xx` |
| `replies` | object | Outcome counts for this phase |

### `phases[].replies`

| Key | Value | Meaning |
|---|---|---|
| `byClass` | object | Requests by how they ended: `2xx`, `4xx` and so on, and `noReply` when some got none |

### `timeline`

[`report.timelineIntervals`](settings.md#report) sets a maximum of 60 intervals by default.
RESTest divides the budget by that limit and rounds the interval length up to a whole millisecond.

| Budget | Interval | Intervals for the full budget |
|---|---|---|
| 1 second | 17 ms | 59 |
| 2 seconds | 34 ms | 59 |
| 1 minute | 1 second | 60 |

RESTest groups exchanges by `sentAt`, even when replies arrive later.
Early stops can shorten the list. The first intervals can be empty while RESTest reads the document.

Here are the first three intervals from a pet-clinic run.

```json
{
"timeline": {
  "startedAt": "2026-10-25T06:29:29.371167Z",
  "budget": "PT1M",
  "interval": "PT1S",
  "intervals": [
    {"byClass": {"2xx": 9, "3xx": 2}},
    {"byClass": {"2xx": 7, "3xx": 1, "5xx": 1}},
    {"byClass": {"2xx": 29, "3xx": 5, "4xx": 18, "5xx": 6}}
  ]
}
}
```

| Key | Value | Meaning |
|---|---|---|
| `startedAt` | moment | Start of the command, before reading the specification |
| `budget` | length of time | Time specified by `--budget` |
| `interval` | length of time | Rounded interval duration. The last interval can extend past the budget |
| `intervals` | list | Intervals that began before the run ended, including empty ones. The list always covers the last recorded attempt |

### `timeline.intervals[]`

| Key | Value | Meaning |
|---|---|---|
| `byClass` | object | Outcome counts for the interval, or `{}` for an empty interval |

### `replies`

An attempt can produce zero, one or several faults. Count each attempt once here.

| Key | Value | Meaning |
|---|---|---|
| `total` | number | Recorded attempts |
| `withNothingWrong` | number | Attempts without a finding. These can overlap with `notChecked` |
| `byClass` | object | Counts by status class, such as `2xx`, or `noReply` when no status arrived |
| `commonest` | list | Most frequent status codes, up to `report.commonestStatusCodesListed` (default 10) |

### `replies.commonest[]`

| Key | Value | Meaning |
|---|---|---|
| `status` | number | A status code |
| `count` | number | How many replies carried it |

### `serverErrors`

These counts include observed server errors even when the corresponding fault check is off.

| Key | Value | Meaning |
|---|---|---|
| `operationsAnswering500` | number | Operations that answered 500 at least once |
| `operationsAnsweringAny5xx` | number | Operations that answered any 5xx at least once |
| `countedOver` | text | `replies`: counted over what the API answered, not over faults |
| `distinctBy` | text | `operation`: an operation counts once however many times it answered so |

### Faults

See [how RESTest counts faults](faults.md#how-faults-are-counted). The following tables count all findings, including repeats.

### `faultsByCategory[]`

In the order the kinds were first found.

| Key | Value | Meaning |
|---|---|---|
| `code` | number | Numeric fault code, such as `100` for `F100` |
| `id` | text | [Catalogue key](faults.md#the-catalogue), such as `HTTP_STATUS_500`, or a RESTest key starting with `RESTEST_` |
| `descriptiveName` | text | Full name of the fault |
| `testCaseLabel` | text | Suggested test name |
| `label` | text | Code and name, such as `F100:HTTP Status 500` |
| `severity` | text | [`error` or `warning`](faults.md#errors-and-warnings) |
| `title` | text | Console title, such as `Internal server error` |
| `advice` | text | Suggested action from the summary. Only this table includes it |
| `count` | number | Number of findings of this kind |

### `faultsByStatus[]`

Use `statusClass` to find faults even on successful requests (`2xx`).

| Key | Value | Meaning |
|---|---|---|
| `code` | number | Numeric fault code, such as `100` for `F100` |
| `id` | text | [Catalogue key](faults.md#the-catalogue), such as `HTTP_STATUS_500`, or a RESTest key starting with `RESTEST_` |
| `label` | text | Code and name, such as `F100:HTTP Status 500` |
| `severity` | text | [`error` or `warning`](faults.md#errors-and-warnings) |
| `title` | text | Console title, such as `Internal server error` |
| `statusClass` | text | `2xx`, `5xx` and so on, or `noReply` |
| `count` | number | How many faults |

### `faultsByOperation[]`

Each row counts one kind of fault on one operation.

| Key | Value | Meaning |
|---|---|---|
| `operation` | text | The operation |
| `code` | number | Numeric fault code, such as `100` for `F100` |
| `id` | text | [Catalogue key](faults.md#the-catalogue), such as `HTTP_STATUS_500`, or a RESTest key starting with `RESTEST_` |
| `label` | text | Code and name, such as `F100:HTTP Status 500` |
| `severity` | text | [`error` or `warning`](faults.md#errors-and-warnings) |
| `title` | text | Console title, such as `Internal server error` |
| `count` | number | How many faults of this kind on this operation |
| `writtenInFull` | number | How many of them are written out under `findings` |
| `countedOnly` | number | How many are only counted |
| `firstSeenAt` | moment | When the first was found |
| `lastSeenAt` | moment | Time of the latest occurrence |

### `findings[]`

RESTest saves examples in discovery order until either [limit](#limits) applies.
Use `faultsByOperation` for counts after the report stops saving examples.

| Key | Value | Meaning |
|---|---|---|
| `category` | object | Fault classification. Find advice under `faultsByCategory` |
| `context` | text | Optional distinction between variants. Current checks omit it |
| `operation` | text | Operation identifier |
| `summary` | text | Short explanation |
| `details` | list of text | Additional details, such as fields that failed validation |
| `curl` | text | Command for this step alone. Review it and replace complete credential placeholders before replaying it |
| `status` | number | Only when a status code arrived: what the API answered |
| `statusClass` | text | `2xx`, `5xx` and so on, or `noReply` |
| `interaction` | object | Test case, recorded request and outcome |

### `findings[].category`

| Key | Value | Meaning |
|---|---|---|
| `code` | number | Numeric fault code, such as `100` for `F100` |
| `id` | text | [Catalogue key](faults.md#the-catalogue), such as `HTTP_STATUS_500`, or a RESTest key starting with `RESTEST_` |
| `descriptiveName` | text | Full name of the fault |
| `testCaseLabel` | text | Suggested test name |
| `label` | text | Code and name, such as `F100:HTTP Status 500` |
| `severity` | text | [`error` or `warning`](faults.md#errors-and-warnings) |
| `title` | text | Console title, such as `Internal server error` |

### `findings[].interaction`

Use `id` to find the exchange in [SQLite](#runsqlite) when you run with `--store`.

| Key | Value | Meaning |
|---|---|---|
| `id` | text | Exchange identifier |
| `sentAt` | moment | When sending began, or when RESTest gave up on an unsent request |
| `elapsed` | length of time | Attempt duration, zero for an unsent request |
| `testCase` | object | Planned values, sources and expected result |
| `request` | object | Recorded request with credentials masked |
| `outcome` | object | Reply or failure |

### `findings[].interaction.testCase`

| Key | Value | Meaning |
|---|---|---|
| `id` | text | Test case identifier |
| `operation` | text | The operation |
| `parameters` | list | Each parameter sent |
| `body` | object | Only when a body was sent: the body as it was chosen |
| `intent` | text | Expected outcome or strategy. Values are `acceptable`, `refusalExpected`, `pushing` and `unknown` |
| `mutation` | object | Change to an accepted request, for mutations only |
| `sequence` | object | Series and step, only for requests in a series |

### `findings[].interaction.testCase.parameters[]`

| Key | Value | Meaning |
|---|---|---|
| `name` | text | Parameter name |
| `in` | text | Where it goes: `PATH`, `QUERY`, `HEADER` or `COOKIE` |
| `value` | any | The value, as JSON |
| `origin` | object | Where the value came from |

### `findings[].interaction.testCase.body`

| Key | Value | Meaning |
|---|---|---|
| `mediaType` | text | The media type it was sent as, such as `application/json` |
| `value` | any | The body, as JSON |
| `origin` | object | Where it came from |
| `sentAs` | text | Override text for a deliberately altered body, possibly truncated. `value` holds the original input |
| `sentAsBytes` | number | Original byte count when RESTest truncates `sentAs` |

### `findings[].interaction.testCase.parameters[].origin`, `findings[].interaction.testCase.body.origin`

Where a value came from. Which of these keys are there depends on `kind`.

| Key | Value | Meaning |
|---|---|---|
| `kind` | text | `declared`, `generated` or `derived` |
| `stated` | text | For `declared`, the declaration type (`default`, `enumeration` or `example`) |
| `source` | text | For `generated`, the plan source, dictionary or mutation |
| `from` | text | For `derived`, the source exchange identifier |
| `description` | text | For `derived`: how it was taken |

### `findings[].interaction.testCase.mutation`

| Key | Value | Meaning |
|---|---|---|
| `of` | text | The `id` of the accepted exchange this request changes |
| `operator` | text | The kind of change, such as `dropRequired` or `notJson`: [the table of them](campaign-format.md#changing-one-thing-in-a-request-that-worked) |
| `in` | text | Where the change is: `PATH`, `QUERY`, `HEADER`, `COOKIE` or `BODY` |
| `path` | text | Parameter name or path inside the body |
| `description` | text | What was done, in words |

### `findings[].interaction.testCase.sequence`

| Key | Value | Meaning |
|---|---|---|
| `shape` | text | The kind of series, such as `readAfterDelete`: [the table of them](campaign-format.md#series-of-requests-around-a-thing-the-run-created) |
| `step` | number | Step number, starting at 1 for creation |
| `follows` | list of text | The `id`s of the exchanges before it in the series |
| `description` | text | What this step asks, in words |

### `findings[].interaction.request`

| Key | Value | Meaning |
|---|---|---|
| `method` | text | `GET`, `POST` and so on |
| `url` | text | The whole address, query included |
| `headers` | list | Every header, in the order sent |
| `body` | object | Only when the request had a body |

### `findings[].interaction.outcome`

What came back, in one of three shapes, told apart by `kind`.

| Key | Value | Meaning |
|---|---|---|
| `kind` | text | `answered` for a complete reply, `malformed` for an unreadable or incomplete reply, `failed` for a transport failure |
| `status` | number | For `answered`, and for `malformed` when a status line arrived: the status code |
| `statusText` | text | The words after the status code, when the API sent any |
| `protocol` | text | The version of HTTP the reply came in, when known |
| `headers` | list | For `answered` and `malformed`: every header of the reply |
| `body` | object | For `answered` and `malformed`, only when the reply had a body |
| `reason` | text | For `malformed` and `failed`: what went wrong |
| `timedOutWaitingFor` | text | Only for timeouts. `connection` means connecting timed out. `reply` means an open connection timed out before headers arrived ([`F312`](faults.md#f312-no-reply-in-time)) |

### `findings[].interaction.request.headers[]`, `findings[].interaction.outcome.headers[]`

| Key | Value | Meaning |
|---|---|---|
| `name` | text | Header name |
| `value` | text | Its value. A key handed over with `--auth` appears as its mask |

### `findings[].interaction.request.body`, `findings[].interaction.outcome.body`

| Key | Value | Meaning |
|---|---|---|
| `mediaType` | text | The media type it came under |
| `text` | text | The body, when it is text |
| `base64` | text | The body in Base64, when it is not text |
| `wireLength` | number | Original byte length when `engine.maxRetainedResponseBytes` or `limits.mostBodyBytesKept` truncates a body |

### Reading it with `jq`

List counts by operation and kind.

```bash
jq -r '.faultsByOperation[] | "\(.count)\t\(.severity)\t\(.title)\t\(.operation)"' restest-out/report.json
```

Show only errors.

```bash
jq -r '.faultsByOperation[] | select(.severity == "error") | "\(.count)\t\(.title)\t\(.operation)"' restest-out/report.json
```

Print the first saved command.

```bash
jq -r '.findings[0].curl // empty' restest-out/report.json
```

List settings from sources other than the defaults.

```bash
jq '.settings[] | select(.source != "default")' restest-out/report.json
```

## `report.html`

Open [the page](manual/04-reading-what-a-run-says.md#the-page) in a browser with JavaScript enabled.
It embeds the JSON, works offline and needs no other files.

- Inspect operations, replies, faults and the timeline. Copy a `curl` command or a Markdown issue.
- The page shows the first saved example per operation and fault code. See `findings` for additional examples.
- Check JSON for waits, rejected dictionaries, interruption details and server error counts.
  The page derives its exit code from [`verdict`](#verdict), so it can miss an internal failure.
- Programs can read `report.json` or parse the JSON inside `<script type="application/json" id="report">`.
  The page escapes each `<` as `\u003c`. The rest of the layout can change in any release.
- Use `--set report.html=false` to skip HTML. RESTest removes an earlier page in the same output directory.

## `run.sqlite`

Use `--store` to inspect recorded exchanges with a SQLite client.
The `interaction` table includes exchanges without faults and transport failures.
It excludes requests RESTest lost or was still waiting for when it stopped listening.

Storage grows with the number and size of exchanges.
The database keeps replies up to `engine.maxRetainedResponseBytes`, even when the report quotes less.

| Column | What it holds |
|---|---|
| `id` | Exchange identifier |
| `test_case` | Test case identifier |
| `operation` | The operation |
| `method` | The method |
| `url` | The whole address |
| `status_code` | The status code, or nothing when none arrived |
| `outcome` | `answered`, `malformed` or `failed` |
| `sent_at` | UTC start time, or the time RESTest gave up on an unsent request |
| `sent_at_nanos` | Same instant in nanoseconds since the Unix epoch |
| `elapsed_nanos` | Attempt duration in nanoseconds |
| `document` | The whole exchange, as JSON, in the shape of [`findings[].interaction`](#findingsinteraction) |

Group attempts by operation and status.

```bash
sqlite3 restest-out/run.sqlite "SELECT operation, status_code, COUNT(*) FROM interaction GROUP BY operation, status_code ORDER BY operation, status_code"
```

Read the earliest recorded exchange with status `500`.

```bash
sqlite3 restest-out/run.sqlite "SELECT document FROM interaction WHERE status_code = 500 ORDER BY sent_at_nanos LIMIT 1" | jq .
```
