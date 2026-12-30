# The settings

Use `--set` to change one setting or `--settings` to reuse a file across runs.
RESTest needs neither to start.

[Start the clinic](manual/03-a-first-run.md#a-practice-api) and run this command for one request at a time.

```bash
restest run http://localhost:9966/petclinic/v3/api-docs --budget 30s --set engine.maxConcurrency=1
```

- Choose operations and value sources in [the plan](campaign-format.md).
- Supply credentials with `--auth` or `RESTEST_AUTH`. [Credentials](adr/0029-the-key-an-api-asks-for.md) stay out of the settings list.
- To compare runs with and without one idea, use the [switch files](switches.md#switching-off-one-idea).

## The four places a setting can be given

RESTest uses the **first match** in this table.

| Priority | Source | How to set the limit to eight |
|---|---|---|
| 1 | Command line | `--set engine.maxConcurrency=8`. Repeat `--set` for other settings |
| 2 | Environment | `RESTEST_ENGINE_MAX_CONCURRENCY=8` |
| 3 | File | `maxConcurrency: 8` under `engine:` in the file you name with `--settings` |
| 4 | Default | Omit the setting to use the default of 16 |

For environment variables, prefix the group with `RESTEST_`, separate words with underscores and use capitals.
RESTest only reads a file you name.

## What a settings file looks like

Save this as `settings.yaml` to limit concurrency, allow longer reads and show ten faults on the console.

```yaml
engine:
  maxConcurrency: 1
  readTimeout: 2m
report:
  faultsShownOnTheConsole: 10
```

A single line such as `engine.maxConcurrency: 1` also works.
Omit settings you want RESTest to [work out](#five-things-worth-knowing).

## The lengths of time

Use `500ms`, `30s`, `5m`, `2h` or an ISO duration such as `PT1M30S`.
A bare number counts seconds, as for `--budget`.

## What is refused

Check a file without contacting the API.

```bash
restest run --settings settings.yaml --print-settings
```

RESTest prints the settings and exits with `0` on success.
It exits with `2` before sending requests for any of these problems.

- An unreadable file or unknown setting.
- A wrong type, a value outside its range or conflicting settings.
- An HTTP engine wait above 2,147,483,647 milliseconds (about 24 days).
- A duration finer than milliseconds or too large to count in milliseconds.
- A number outside the supported range or longer than 1,000 characters when printed.

For `--set checks.invalidDataAcepted=true` RESTest suggests the closest name.

```
restest: there is no setting called 'checks.invalidDataAcepted'. Did you mean 'checks.invalidDataAccepted'?
```

## Where a run says how it was configured

Compare the `settings` entries in `report.json` for the key, value and source of each setting.
The console counts changes from defaults. A source of `worked out` marks a value RESTest derived from another setting.

## Five things worth knowing

1. **Request duration.** RESTest sets `engine.callTimeout` to twice the longest connect, read or write timeout unless you specify it.
   A `2m` read timeout gives the whole request `4m`, including a streaming reply.
   RESTest shortens omitted waits to fit an explicit limit and rejects longer explicit waits.
2. **Concurrency.** RESTest keeps the default `initialConcurrency` inside the range from `minConcurrency` to `maxConcurrency`.
   An explicit starting value must fit.
3. **Rate.** Setting `engine.mostRequestsPerMinute` enables `limitTheRate` unless you explicitly disable it.
   In the printed file, change `limitTheRate` to `true` too.
   At 300 per minute, RESTest spaces sends at least 200 ms apart without catching up after pauses.
4. **Numbers.** With the defaults and only `minimum: -50`, RESTest draws integers from −50 to 1,000.
   With only `maximum: -50`, the range is −1,050 to −50. See [generation](#generation).
5. **Optional parameters.** With `optionalParametersBySize` on, `optionalParameterContinueChance` shapes the count.
   With it off, `optionalBodyChance` controls each parameter independently as well as optional bodies.
   At `optionalBodyChance=0.9`, the chance of omitting all `n` optional parameters in those independent draws is 0.1ⁿ.
   See [limitations](known-limitations.md#what-a-run-sends).

## Every setting

### `engine.*`

| Setting | Default | What it does |
|---|---|---|
| `connectTimeout` | `10s` | how long to wait for the API to accept a connection at all |
| `readTimeout` | `30s` | how long to wait for the API to answer once connected |
| `writeTimeout` | `10s` | how long to wait while sending a request body |
| `callTimeout` | `1m` | the longest one request may take, its whole reply included, however slowly that arrives |
| `minConcurrency` | `1` | the fewest requests kept in flight, however badly the API behaves |
| `initialConcurrency` | `4` | how many requests are in flight before anything is known about the API |
| `maxConcurrency` | `16` | the most requests ever in flight at once. 1 for a fragile API |
| `limitTheRate` | `false` | whether the run keeps to mostRequestsPerMinute as well; on by itself once that is named |
| `mostRequestsPerMinute` | `600` | the most requests a minute while the rate is limited, evenly spaced: 600 is one every tenth of a second |
| `slowdownFactor` | `2` | how much slower than a running average of the API's recent answers counts as the API struggling |
| `maxRetainedResponseBytes` | `1048576` | how much of a reply body is kept in memory |
| `followRedirects` | `false` | whether a redirection is followed instead of being reported |
| `userAgent` | `RESTest/2.0` | what the tool calls itself in the User-Agent header |

### `schedule.*`

With `waitWhenToldTo` on, RESTest skips turns for the operation that must wait.
If a second operation must wait while the first waits, RESTest pauses sends across the API.
Rate limits apply at dispatch. The summary counts time spent keeping the rate as idle time.

| Setting | Default | What it does |
|---|---|---|
| `workAheadFactor` | `2` | how many requests may await an answer, as a multiple of maxConcurrency |
| `announcementsAllowedToPileUp` | `1000` | how many announcements may await the reports before the run pauses |
| `stragglerGrace` | `10s` | how long past the engine's own timeout, once the time is up, to wait for answers already asked for |
| `interruptGrace` | `2s` | how long a run stopped from outside waits for answers already asked for |
| `openingLap` | `true` | whether a run starts by sending every operation once, the request likeliest to work |
| `openingLapPatience` | `2s` | how long each stage of that opening lap waits for the answers to the one before |
| `stopWhenTheOpeningLapIsRefused` | `true` | whether a run stops sending once the API has answered 401 to every request of its opening lap |
| `waitWhenToldTo` | `true` | whether an operation the API answers 429, or 503 with Retry-After, is left alone for as long as the API asks |
| `firstGuessedWait` | `1s` | how long it is left alone the first time the API does not say, doubled each time it is told again |
| `longestGuessedWait` | `1m` | the longest that doubling goes |
| `stopAfterRequests` | `false` | whether a run stops once it has sent a set number of requests, before its budget is spent |
| `requestsBeforeStopping` | `1000` | how many requests that is |
| `interruptWritingGrace` | `5s` | how long a run stopped from outside is then given to write what it found |
| `interruptLookingGrace` | `1s` | how long it then gives its directory to say what was written, when writing did not finish |

### `generation.*`

Implied formats include dates, email addresses, test card numbers, country codes, passwords, user names, names and genders.

| Setting | Default | What it does |
|---|---|---|
| `optionalNestingDepth` | `4` | below this depth, only what the description insists on is built |
| `hardNestingDepth` | `8` | where building stops, however insistent the description is |
| `usualLongestString` | `64` | the longest word invented when the description does not demand more |
| `longestString` | `10000` | beyond this, a demanded length is declined rather than built |
| `lowestNumber` | `0` | where an invented number starts, when the description states no bottom, unless its top is lower |
| `roomAboveIt` | `1000` | with no maximum, the distance above the greater of lowestNumber and the stated minimum, or with no minimum and a maximum below lowestNumber, the distance below that maximum |
| `decimalPlaces` | `2` | decimal places for a number allowed to have them |
| `usualMostItems` | `4` | the most items put in a list when the description does not demand more |
| `mostItems` | `100` | beyond this, a demanded number of items is declined rather than built |
| `optionalPropertyChance` | `0.8` | how often an optional property is included anyway, between 0 and 1 |
| `optionalBodyChance` | `0.9` | how often a request that merely accepts a body sends it anyway, between 0 and 1; a GET or a HEAD never does |
| `optionalParameterContinueChance` | `0.5` | how often one more optional parameter is added on top of the ones already chosen, between 0 and 1 |
| `optionalParametersBySize` | `true` | whether how many optional parameters go in is drawn first, favouring few; off, each is decided on its own at optionalBodyChance |
| `nullInOneIn` | `8` | one draw in this many yields null where the document allows null, except in paths (zero disables this draw) |
| `uniqueAttempts` | `8` | how many times a fresh element is attempted for a list of distinct items |
| `sendableAttempts` | `8` | how many times a value is invented again after an unsendable one |
| `writableBodyAttempts` | `8` | how many bodies are drawn while looking for one its media type can carry |
| `impliedFormats` | `true` | whether an invented word takes the kind its name or description implies, such as an e-mail address for email, where none is declared |
| `impliedFormatChance` | `0.5` | how often it does where a kind is implied, between 0 and 1; the rest are ordinary invented words |
| `omitHalProperties` | `true` | whether _links and _embedded, which HAL keeps for what a server writes, are taken out of every body before it is sent |
| `freshWhereMade` | `true` | whether, in the body of a POST, a property the API has shown values for is sometimes invented afresh, so that what is made is not a copy of something that exists; identifiers never are |
| `freshWhereMadeChance` | `0.3` | how often it happens, between 0 and 1, decided once for each body |
| `changedValueAttempts` | `4` | how many times a fresh value is asked for, to change one value in a thing the API returned |
| `usualRepetitions` | `8` | how many times an open-ended repetition runs in a word built to a pattern, unless the length demanded needs more |

### `mutation.*`

A [change to an accepted request](campaign-format.md#changing-one-thing-in-a-request-that-worked)
needs both `violations` and the switch for that change.
With `violations` off, RESTest builds ordinary requests from the same sources.

For `beyondItsWidth`, RESTest can also try a body number with `oversizedLength` digits, starting with 987654321 and repeating.
The default of 10,000 digits exceeds all four formats.
Shorter numbers can fit. For this repeating pattern, use the following thresholds.

| Format | Fewest digits that exceed the format |
|---|---|
| `int32` | 10 |
| `int64` | 19 |
| `float` | 39 |
| `double` | 309 |

| Setting | Default | What it does |
|---|---|---|
| `violations` | `true` | whether accepted requests are changed in ways the description forbids |
| `dropRequired` | `true` | leave out a parameter or body property the description says is required |
| `wrongLocation` | `true` | send a required parameter in the query, a header or a cookie other than its own |
| `wrongType` | `true` | send a value of another kind, such as a word where a number is declared |
| `outsideABound` | `true` | send a value one step past a limit the description states |
| `breakAnEnumeration` | `true` | send a value that is not on the closed list the description states |
| `breakAPattern` | `true` | send a word the stated pattern refuses |
| `breakAFormat` | `true` | send a word that looks like the stated format but is not, such as 2021-02-30 for a date |
| `sendNull` | `true` | send null for a body property that may not be null |
| `sendEmpty` | `true` | send an empty word, list or object where the description forbids one |
| `oversize` | `true` | send a word or list far longer than the longest the description allows |
| `wrongRoot` | `true` | send the whole body as another kind of thing, such as a list where an object is declared |
| `emptyBody` | `true` | send a body of no bytes at all where the description requires one |
| `notJson` | `true` | send a body that is not JSON: the accepted one cut off or broken, or plain words |
| `wrongContentType` | `true` | send the accepted body under a media type the description does not offer |
| `beyondItsWidth` | `true` | send a number past what its declared format holds, such as 2147483648 for int32 |
| `acceptedKept` | `16` | how many of each operation's accepted requests are kept to be changed, newest first |
| `oversizedLength` | `10000` | characters in an oversized string and digits in a body number meant to exceed its format (wrong-type strings for numeric or boolean parameters must have fewer than oversizedLength characters) |
| `oversizedItems` | `1000` | how many items an oversized list has |

### `sequences.*`

With all six switches off, the [series strategy](campaign-format.md#series-of-requests-around-a-thing-the-run-created)
builds ordinary requests from its sources.

| Setting | Default | What it does |
|---|---|---|
| `readAfterDelete` | `true` | create a thing, delete it, then read it and what hangs from it: is it gone? |
| `deleteTwice` | `true` | create a thing and delete it twice: is the second deletion answered calmly? |
| `writeUnderDeleted` | `true` | create a thing, delete it, then add or change something under it |
| `putTwice` | `true` | create a thing and send it the same PUT twice, reading it after each |
| `safeGet` | `true` | create a thing, read it, send other reads, then read it again: unchanged? |
| `createTwice` | `true` | send the same creation twice |

### `memory.*`

Resource lookup also covers plain lists of names when `namesByResource` is on.
A bare `{name}` can still match a resource name with that switch off.
RESTest checks string length before reuse.

| Setting | Default | What it does |
|---|---|---|
| `mostValuesUnderOneName` | `20` | how many values the run remembers under any one name, and things of any one kind. 0 remembers none |
| `mostNames` | `2000` | how many entries each list holds (names, shapes and resource kinds); a full list drops the entry seen longest ago to make room |
| `longestValueKept` | `10000` | how long one remembered word or number may be, written out |
| `longestReplyRead` | `524288` | the largest reply the run reads looking for values to remember |
| `asDeepAsAReplyIsRead` | `6` | how far into a reply, or an accepted request's body, that search goes |
| `identifiersByResource` | `true` | whether a gap such as {petId} in /pets/{petId} is filled from the ids of the pets the API returned; off, only a value named petId fills it |
| `identifiersByResourceFirst` | `true` | whether RESTest tries likely identifiers of the resource before values matching the parameter name; off, it tries the name first |
| `rememberAcceptedRequests` | `true` | whether the values a request carried are remembered too when the API accepted it, such as the password a registration was accepted with |
| `pluralIdentifiers` | `true` | whether a gap such as {ids} in /persons/{ids} is filled like {id}, with the id of one of the persons the API returned; only while identifiersByResource is on |
| `namesByResource` | `true` | whether a gap such as {productName} is filled with the name of one of the products the API returned, a plain list of words included; only while identifiersByResource is on |

### `document.*`

| Setting | Default | What it does |
|---|---|---|
| `fetchTimeout` | `10s` | how long to wait for a description fetched over the network |
| `mostBytesRead` | `67108864` | the largest description that is read at all |

### `checks.*`

See [errors and warnings](faults.md#errors-and-warnings) for exit codes and
[the effect of disabling a check](faults.md#switching-a-check-off) for reporting changes.

| Setting | Default | What it does |
|---|---|---|
| `internalServerError` | `true` | report a reply of 500, which says the API fell over while handling the request (F100) |
| `otherServerError` | `true` | report a reply of a server error other than 500 and 501, such as 503 (F121) |
| `replyOffSchema` | `true` | report a reply whose body is not the shape the document gives for its status code and media type (F200) |
| `notImplemented` | `true` | report a reply of 501, not implemented, to an operation the document declares (F205) |
| `invalidDataAccepted` | `true` | report a request broken on purpose, with one thing the document forbids, that the API accepted (F206) |
| `noReplyInTime` | `true` | report a request that got no reply, on a connection open to the API, before RESTest stopped waiting (F312) |
| `undeclaredStatusCode` | `true` | report a reply whose status code, below 500, the document does not declare for the operation (F920) |
| `undeclaredContentType` | `true` | report a reply with a body whose content type the document does not declare for its status code, below 500 (F921) |
| `failOnWarnings` | `false` | end the run with 1 when it found warnings, as it does for errors |

### `report.*`

| Setting | Default | What it does |
|---|---|---|
| `writeUpsPerOperationAndKind` | `5` | how many faults of one kind, on one operation, are written out whole |
| `writeUpsInTotal` | `1000` | and how many in the whole file |
| `mostBodyBytesKept` | `24576` | bytes the report keeps per request body, reply body or altered body text, without cutting the original body value or parameters |
| `faultsShownOnTheConsole` | `50` | how many faults are printed in full before the screen stops being the place |
| `warningsShownOnTheConsole` | `10` | and how many of those may be warnings, so that errors found later still have room |
| `skippedOperationsShownOnTheConsole` | `5` | how many operations that could not be tested are named on the screen |
| `detailsShownPerFault` | `10` | how many of a fault's particulars are printed under it on the screen |
| `commonestStatusCodesListed` | `10` | how many of the status codes answered most the report lists |
| `timelineIntervals` | `60` | how many equal intervals, up to 10000, the budget is cut into for the run over time in the report |
| `html` | `true` | write report.html beside report.json: the same run, as a page to open in a browser |

## The template, in full

Run `restest run --print-settings > settings.yaml` to save the effective values.
Keep only the lines you want to supply. A printed default becomes explicit when you read it back.

```yaml
# The settings this run uses, and where each of its values came from.
#
# Save this file, edit it and pass it with --settings <file>.
# --set engine.maxConcurrency=8 overrides RESTEST_ENGINE_MAX_CONCURRENCY=8
# in the environment. The environment overrides the file, which overrides defaults.
# Use --print-campaign for the plan of operations and value sources.
#
# Remove the # before a setting to fix its value. Otherwise RESTest works it out.
# If you lower callTimeout, remove connectTimeout, readTimeout and writeTimeout
# or set each to a duration no longer than callTimeout.

engine:
  # how long to wait for the API to accept a connection at all
  connectTimeout: "10s"       # default
  # how long to wait for the API to answer once connected
  readTimeout: "30s"          # default
  # how long to wait while sending a request body
  writeTimeout: "10s"         # default
  # the longest one request may take, its whole reply included, however slowly that arrives
  # callTimeout: "1m"         # default
  # the fewest requests kept in flight, however badly the API behaves
  minConcurrency: 1           # default
  # how many requests are in flight before anything is known about the API
  # initialConcurrency: 4     # default
  # the most requests ever in flight at once. 1 for a fragile API
  maxConcurrency: 16          # default
  # whether the run keeps to mostRequestsPerMinute as well; on by itself once that is named
  limitTheRate: false         # default
  # the most requests a minute while the rate is limited, evenly spaced: 600 is one every tenth of a second
  mostRequestsPerMinute: 600  # default
  # how much slower than a running average of the API's recent answers counts as the API struggling
  slowdownFactor: 2           # default
  # how much of a reply body is kept in memory
  maxRetainedResponseBytes: 1048576 # default
  # whether a redirection is followed instead of being reported
  followRedirects: false      # default
  # what the tool calls itself in the User-Agent header
  userAgent: "RESTest/2.0"    # default

schedule:
  # how many requests may await an answer, as a multiple of maxConcurrency
  workAheadFactor: 2          # default
  # how many announcements may await the reports before the run pauses
  announcementsAllowedToPileUp: 1000 # default
  # how long past the engine's own timeout, once the time is up, to wait for answers already asked for
  stragglerGrace: "10s"       # default
  # how long a run stopped from outside waits for answers already asked for
  interruptGrace: "2s"        # default
  # whether a run starts by sending every operation once, the request likeliest to work
  openingLap: true            # default
  # how long each stage of that opening lap waits for the answers to the one before
  openingLapPatience: "2s"    # default
  # whether a run stops sending once the API has answered 401 to every request of its opening lap
  stopWhenTheOpeningLapIsRefused: true # default
  # whether an operation the API answers 429, or 503 with Retry-After, is left alone for as long as the API asks
  waitWhenToldTo: true        # default
  # how long it is left alone the first time the API does not say, doubled each time it is told again
  firstGuessedWait: "1s"      # default
  # the longest that doubling goes
  longestGuessedWait: "1m"    # default
  # whether a run stops once it has sent a set number of requests, before its budget is spent
  stopAfterRequests: false    # default
  # how many requests that is
  requestsBeforeStopping: 1000 # default
  # how long a run stopped from outside is then given to write what it found
  interruptWritingGrace: "5s" # default
  # how long it then gives its directory to say what was written, when writing did not finish
  interruptLookingGrace: "1s" # default

generation:
  # below this depth, only what the description insists on is built
  optionalNestingDepth: 4     # default
  # where building stops, however insistent the description is
  hardNestingDepth: 8         # default
  # the longest word invented when the description does not demand more
  usualLongestString: 64      # default
  # beyond this, a demanded length is declined rather than built
  longestString: 10000        # default
  # where an invented number starts, when the description states no bottom, unless its top is lower
  lowestNumber: 0             # default
  # with no maximum, the distance above the greater of lowestNumber and the stated minimum, or with no minimum and a maximum below lowestNumber, the distance below that maximum
  roomAboveIt: 1000           # default
  # decimal places for a number allowed to have them
  decimalPlaces: 2            # default
  # the most items put in a list when the description does not demand more
  usualMostItems: 4           # default
  # beyond this, a demanded number of items is declined rather than built
  mostItems: 100              # default
  # how often an optional property is included anyway, between 0 and 1
  optionalPropertyChance: 0.8 # default
  # how often a request that merely accepts a body sends it anyway, between 0 and 1; a GET or a HEAD never does
  optionalBodyChance: 0.9     # default
  # how often one more optional parameter is added on top of the ones already chosen, between 0 and 1
  optionalParameterContinueChance: 0.5 # default
  # whether how many optional parameters go in is drawn first, favouring few; off, each is decided on its own at optionalBodyChance
  optionalParametersBySize: true # default
  # one draw in this many yields null where the document allows null, except in paths (zero disables this draw)
  nullInOneIn: 8              # default
  # how many times a fresh element is attempted for a list of distinct items
  uniqueAttempts: 8           # default
  # how many times a value is invented again after an unsendable one
  sendableAttempts: 8         # default
  # how many bodies are drawn while looking for one its media type can carry
  writableBodyAttempts: 8     # default
  # whether an invented word takes the kind its name or description implies, such as an e-mail address for email, where none is declared
  impliedFormats: true        # default
  # how often it does where a kind is implied, between 0 and 1; the rest are ordinary invented words
  impliedFormatChance: 0.5    # default
  # whether _links and _embedded, which HAL keeps for what a server writes, are taken out of every body before it is sent
  omitHalProperties: true     # default
  # whether, in the body of a POST, a property the API has shown values for is sometimes invented afresh, so that what is made is not a copy of something that exists; identifiers never are
  freshWhereMade: true        # default
  # how often it happens, between 0 and 1, decided once for each body
  freshWhereMadeChance: 0.3   # default
  # how many times a fresh value is asked for, to change one value in a thing the API returned
  changedValueAttempts: 4     # default
  # how many times an open-ended repetition runs in a word built to a pattern, unless the length demanded needs more
  usualRepetitions: 8         # default

mutation:
  # whether accepted requests are changed in ways the description forbids
  violations: true            # default
  # leave out a parameter or body property the description says is required
  dropRequired: true          # default
  # send a required parameter in the query, a header or a cookie other than its own
  wrongLocation: true         # default
  # send a value of another kind, such as a word where a number is declared
  wrongType: true             # default
  # send a value one step past a limit the description states
  outsideABound: true         # default
  # send a value that is not on the closed list the description states
  breakAnEnumeration: true    # default
  # send a word the stated pattern refuses
  breakAPattern: true         # default
  # send a word that looks like the stated format but is not, such as 2021-02-30 for a date
  breakAFormat: true          # default
  # send null for a body property that may not be null
  sendNull: true              # default
  # send an empty word, list or object where the description forbids one
  sendEmpty: true             # default
  # send a word or list far longer than the longest the description allows
  oversize: true              # default
  # send the whole body as another kind of thing, such as a list where an object is declared
  wrongRoot: true             # default
  # send a body of no bytes at all where the description requires one
  emptyBody: true             # default
  # send a body that is not JSON: the accepted one cut off or broken, or plain words
  notJson: true               # default
  # send the accepted body under a media type the description does not offer
  wrongContentType: true      # default
  # send a number past what its declared format holds, such as 2147483648 for int32
  beyondItsWidth: true        # default
  # how many of each operation's accepted requests are kept to be changed, newest first
  acceptedKept: 16            # default
  # characters in an oversized string and digits in a body number meant to exceed its format (wrong-type strings for numeric or boolean parameters must have fewer than oversizedLength characters)
  oversizedLength: 10000      # default
  # how many items an oversized list has
  oversizedItems: 1000        # default

sequences:
  # create a thing, delete it, then read it and what hangs from it: is it gone?
  readAfterDelete: true       # default
  # create a thing and delete it twice: is the second deletion answered calmly?
  deleteTwice: true           # default
  # create a thing, delete it, then add or change something under it
  writeUnderDeleted: true     # default
  # create a thing and send it the same PUT twice, reading it after each
  putTwice: true              # default
  # create a thing, read it, send other reads, then read it again: unchanged?
  safeGet: true               # default
  # send the same creation twice
  createTwice: true           # default

memory:
  # how many values the run remembers under any one name, and things of any one kind. 0 remembers none
  mostValuesUnderOneName: 20  # default
  # how many entries each list holds (names, shapes and resource kinds); a full list drops the entry seen longest ago to make room
  mostNames: 2000             # default
  # how long one remembered word or number may be, written out
  longestValueKept: 10000     # default
  # the largest reply the run reads looking for values to remember
  longestReplyRead: 524288    # default
  # how far into a reply, or an accepted request's body, that search goes
  asDeepAsAReplyIsRead: 6     # default
  # whether a gap such as {petId} in /pets/{petId} is filled from the ids of the pets the API returned; off, only a value named petId fills it
  identifiersByResource: true # default
  # whether RESTest tries likely identifiers of the resource before values matching the parameter name; off, it tries the name first
  identifiersByResourceFirst: true # default
  # whether the values a request carried are remembered too when the API accepted it, such as the password a registration was accepted with
  rememberAcceptedRequests: true # default
  # whether a gap such as {ids} in /persons/{ids} is filled like {id}, with the id of one of the persons the API returned; only while identifiersByResource is on
  pluralIdentifiers: true     # default
  # whether a gap such as {productName} is filled with the name of one of the products the API returned, a plain list of words included; only while identifiersByResource is on
  namesByResource: true       # default

document:
  # how long to wait for a description fetched over the network
  fetchTimeout: "10s"         # default
  # the largest description that is read at all
  mostBytesRead: 67108864     # default

checks:
  # report a reply of 500, which says the API fell over while handling the request (F100)
  internalServerError: true   # default
  # report a reply of a server error other than 500 and 501, such as 503 (F121)
  otherServerError: true      # default
  # report a reply whose body is not the shape the document gives for its status code and media type (F200)
  replyOffSchema: true        # default
  # report a reply of 501, not implemented, to an operation the document declares (F205)
  notImplemented: true        # default
  # report a request broken on purpose, with one thing the document forbids, that the API accepted (F206)
  invalidDataAccepted: true   # default
  # report a request that got no reply, on a connection open to the API, before RESTest stopped waiting (F312)
  noReplyInTime: true         # default
  # report a reply whose status code, below 500, the document does not declare for the operation (F920)
  undeclaredStatusCode: true  # default
  # report a reply with a body whose content type the document does not declare for its status code, below 500 (F921)
  undeclaredContentType: true # default
  # end the run with 1 when it found warnings, as it does for errors
  failOnWarnings: false       # default

report:
  # how many faults of one kind, on one operation, are written out whole
  writeUpsPerOperationAndKind: 5 # default
  # and how many in the whole file
  writeUpsInTotal: 1000       # default
  # bytes the report keeps per request body, reply body or altered body text, without cutting the original body value or parameters
  mostBodyBytesKept: 24576    # default
  # how many faults are printed in full before the screen stops being the place
  faultsShownOnTheConsole: 50 # default
  # and how many of those may be warnings, so that errors found later still have room
  warningsShownOnTheConsole: 10 # default
  # how many operations that could not be tested are named on the screen
  skippedOperationsShownOnTheConsole: 5 # default
  # how many of a fault's particulars are printed under it on the screen
  detailsShownPerFault: 10    # default
  # how many of the status codes answered most the report lists
  commonestStatusCodesListed: 10 # default
  # how many equal intervals, up to 10000, the budget is cut into for the run over time in the report
  timelineIntervals: 60       # default
  # write report.html beside report.json: the same run, as a page to open in a browser
  html: true                  # default
```

## What is not a setting

[ADR-0025](adr/0025-settings.md) explains how RESTest separates settings from fixed rules.
RESTest also limits pattern generation work and checks changed strings against patterns only up to 16 characters.
Batch sizes for storage, the final wait for reports and reference depth in reply checks have no setting.
