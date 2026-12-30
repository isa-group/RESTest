# Reading what a run says

Start with one finding, then use the summary to see how often it happened.
Open `report.html` to explore the run or query `report.json` from a script.

## A fault, line by line

Read this clinic finding from top to bottom.

```
error    Internal server error  (F100)
         getVisit - GET http://localhost:9966/petclinic/api/visits/-2147483649  ->  500
         the API answered 500, so it fell over while handling this request
         curl -i -X GET 'http://localhost:9966/petclinic/api/visits/-2147483649' -H 'Accept: application/json' -H 'User-Agent: RESTest/2.0'
```

| Line | What to check |
|---|---|
| 1 | [Severity](01-what-restest-is-for.md#what-it-finds), title and [fault code](../faults.md#the-catalogue) |
| 2 | Operation, method, address and the status after the arrow |
| 3 | Why RESTest flagged this exchange |
| 4 | A `curl` command to try the request again |

Here `getVisit` received `-2147483649`, one below the minimum signed 32-bit integer.
Check the clinic log for the cause of the `500`.
The [check for this fault](../faults.md#f100-internal-server-error) has its own switch, `checks.internalServerError`.

### When a successful reply has the wrong shape

Look for `F200` even when the API answers `200`.
To see these findings before the console reaches its warning limit, this run disabled two other checks.

```bash
restest run http://localhost:9966/petclinic/v3/api-docs --budget 30s \
    --set checks.undeclaredStatusCode=false --set checks.undeclaredContentType=false
```

```
warning  Reply off schema  (F200)
         listPets - GET http://localhost:9966/petclinic/api/pets  ->  200
         the body does not match the shape the specification declares for it, answering 200 as application/json
           /2/type: null found, object expected
           /3/type: null found, object expected
         curl -i -X GET 'http://localhost:9966/petclinic/api/pets' -H 'Accept: application/json' -H 'User-Agent: RESTest/2.0'
```

- Read each indented path from the root of the reply. List positions start at zero.
- Here `/2/type` and `/3/type` point to the third and fourth pets.
  Both have `null` where the schema requires an object.
- Compare the schema with the intended behavior before changing either the document or the API.
  See [Reply off schema](../faults.md#f200-reply-off-schema).

## The summary

Use the [summary in chapter 3](03-a-first-run.md#read-the-result) for these questions.

| Question | What the clinic run tells you |
|---|---|
| How much did RESTest send? | 7,647 requests to 43 operations in 30.5 seconds. For 9% of that time it had no request in flight |
| How did the [opening lap](01-what-restest-is-for.md#how-a-run-works) go? | 35 of 43 operations answered `2xx` in 2.5 seconds |
| How did the API answer overall? | 2,734 successes, 1,029 redirects, 2,748 client errors and 1,136 server errors |
| How many requests tried unusual values? | 469 pushed the API. Another 1,196 changed one thing in an accepted request |
| How many requests belonged to a series? | 357 steps in 102 series. The API refused 121 attempts to start one |
| How widespread were server errors? | 30 operations answered `500`. Repeated replies from one operation count once here |
| What failed the run? | 1,165 errors across 30 operations. The 3,052 warnings did not affect the exit code |

Use these counts to decide where to look next.

- For `3xx` replies, check the target. RESTest does not follow redirects by default.
- For `4xx` replies, allow for deliberate changes to requests. Inspect the refusals before adding a [dictionary](06-dictionaries.md).
- Read the advice under each kind of fault. One operation can appear under several kinds.
- Even with `no faults found`, check [unchecked replies](../report.md#notchecked) and [skipped operations](../report.md#skippedoperations).

## The page

Open `report.html` in a browser with JavaScript enabled. The file contains the report and works offline.

The pictures show a different build of the clinic, tested by RESTest 2.4.0 for one minute.
The [Web Fuzzing Dataset](https://github.com/WebFuzzing/Dataset) supplies this image.
To try that build, start the container and wait for the clinic before running the second command.

```bash
docker run -d --name clinic -p 9967:8080 webfuzzing/wfd-petclinic-rest:FINAL@sha256:88331a1fdf244ae7bbbf5a7f3f434d17b9b8c0b3f839d193007851d213e90a88
restest run http://localhost:9967/petclinic/v3/api-docs
```

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="images/clinic-run/summary-dark.png">
  <img src="images/clinic-run/summary-light.png" alt="The top of report.html for a one-minute run of the clinic: under the header and the menu, four cards counting the replies by class of status code, the errors and the warnings by kind, and the operations by what was found on them, then the timeline of the run">
</picture>

- **Summary** — Read the four cards for replies, errors, warnings and operations.
  Use the timeline to see when the replies changed.
- **Operations** — Filter by result or search for an operation.
  Open one to see its replies and the first example of each kind of fault.
  - Choose **Copy curl** to try a request again.
  - Choose **Copy as issue** for a Markdown title, request, reply and command.

  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="images/clinic-run/fault-dark.png">
    <img src="images/clinic-run/fault-light.png" alt="An operation opened in report.html: how its replies divided by class of status code, a button for each kind of fault found on it, and the first fault of the first kind written out whole, the request beside the reply, with Copy curl and Copy as issue above them">
  </picture>

- **What was found** — Find a fault by title. Point at its code or focus it with the keyboard for the meaning.
  Compare status classes, counts and affected operations.

  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="images/clinic-run/found-dark.png">
    <img src="images/clinic-run/found-light.png" alt="What was found in report.html for the same run: each kind of fault, errors first, with its number in the catalogue, what to look at, the classes of status code it came back in, how many times and on how many operations">
  </picture>

- **What could not be tested or read** — Look for skipped operations, unchecked replies, document issues and missing keys.
- **How it was run** — Check the [exit code](09-exit-codes-and-ci.md), plan, settings, budget and storage choice.

Without JavaScript, read `report.json` directly.
For a run that needs only JSON, pass [`--set report.html=false`](../settings.md#report).

## Asking the report

Run these [`jq`](https://jqlang.org/) commands against your latest report.
For the answers below, substitute the [pictured report](images/clinic-run/report.json) for `restest-out/report.json`.

### Which operations had the most errors?

```bash
jq -r '.faultsByOperation[] | select(.severity == "error") | "\(.count)\t\(.title)\t\(.operation)"' restest-out/report.json | sort -rn | head -8
```

```
1455	Internal server error	getVisit
1455	Internal server error	getOwner
1436	Internal server error	getSpecialty
1411	Internal server error	getPetType
1399	Internal server error	getVet
1369	Internal server error	getPet
1299	Internal server error	getOwnersPet
1146	Internal server error	addUser
```

Each row counts one kind of error on one operation. Remove `select(.severity == "error") |` to include warnings.

### How do I reproduce the first finding?

```bash
jq -r '.findings[0].curl' restest-out/report.json
```

By default RESTest writes up to five examples per kind and operation, with a limit of 1,000 overall.
Use [`faultsByOperation`](../report.md#faultsbyoperation) for counts beyond those examples.

### Did the run test everything?

```bash
jq '.skippedOperations' restest-out/report.json
```

The pictured report returns `[]`. RESTest found no unsupported or unreadable operations.
Also check [operation states](../report.md#operationsstate) for `notReached` and `leftAloneByThePlan`.

### What did the API answer most?

```bash
jq '.replies' restest-out/report.json
```

Look at `commonest`. In the pictured report, `404` leads with 53,005 replies.

### How do two runs compare?

Start both runs with the same API data. Save each in [its own directory](03-a-first-run.md#running-it-again).

```bash
jq -c '.totals' runs/first/report.json runs/second/report.json
```

Compare the number of requests and operations alongside the fault counts.

## Asking the stored run

Use `--store` for exchanges beyond the examples in the report.
Lost requests and requests still pending at shutdown have no record.

```bash
restest run http://localhost:9966/petclinic/v3/api-docs --budget 30s --store
```

### How often did each operation return each status?

This answer comes from a separate 30-second run of Spring PetClinic REST 4.0.2 with `--store`.

```bash
sqlite3 restest-out/run.sqlite "SELECT operation, status_code, COUNT(*) FROM interaction GROUP BY operation, status_code ORDER BY operation, status_code" | head -12
```

```
addOwner|201|18
addOwner|400|10
addOwner|500|7
addPetToOwner|201|10
addPetToOwner|400|8
addPetToOwner|404|13
addPetToOwner|500|5
addPetType|201|28
addPetType|400|4
addPetType|500|7
addSpecialty|201|25
addSpecialty|400|7
```

Read each row as operation, status and count. For example, `addOwner` returned `201` 18 times.

### Which request led to the first `500` by send time?

```bash
sqlite3 restest-out/run.sqlite "SELECT document FROM interaction WHERE status_code = 500 ORDER BY sent_at_nanos LIMIT 1" | jq .
```

Inspect the `document` column for the intended test case, value sources, request and outcome.
Its JSON follows the same structure as `interaction` in a finding.
See [the SQLite columns](../report.md#runsqlite) for other queries.

[Next — Plans](05-plans.md)
