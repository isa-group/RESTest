# The faults RESTest reports

A **fault** is a problem a check finds in an exchange. An exchange is a request and its reply,
or a request that got no reply in time on a connection open to the API (`F312`).

Jump to a check · [F100](#f100-internal-server-error) · [F121](#f121-other-server-error) · [F200](#f200-reply-off-schema) · [F205](#f205-not-implemented) · [F206](#f206-invalid-data-accepted) · [F312](#f312-no-reply-in-time) · [F920](#f920-undeclared-status-code) · [F921](#f921-undeclared-content-type)

## Errors and warnings

| Severity | Title | Code | What to look at |
|---|---|---|---|
| error | Internal server error | `F100` | look in the API's log for what failed while it handled the request; the document is not what to fix |
| error | Other server error | `F121` | look at what the API sits behind or calls - a gateway, a database, another service - as well as at its code; the document is not what to fix |
| error | Invalid data accepted | `F206` | make the API refuse what its document forbids; where the document forbids more than the API should, loosen the document instead |
| error | No reply in time | `F312` | look at what the operation waits on - a database, another service, a lock; an API known to be slow gets longer with engine.readTimeout |
| warning | Reply off schema | `F200` | the API and its document disagree about the reply's body: compare the places listed with the document, and fix whichever is wrong |
| warning | Not implemented | `F205` | implement the operation, or take it out of the document |
| warning | Undeclared status code | `F920` | declare the status code for the operation in the document, or stop the API answering it |
| warning | Undeclared content type | `F921` | declare the content type for that status code in the document, or have the API send the one declared |

For a completed run with replies, an **error** gives exit code `1`.
A **warning** flags a disagreement between the API and its document.
Warnings fail the run only when `checks.failOnWarnings` is `true`, for example with `--set checks.failOnWarnings=true`.

A check that [cannot judge a reply](report.md#notchecked) reports no fault for that reply.

## The kinds this version reports

| Code | Its name | Title | Severity | What it means |
|---|---|---|---|---|
| `F100` | HTTP Status 500 | Internal server error | error | The API replied with `500`. |
| `F121` | HTTP Status 5xx Other Than 500 And 501 | Other server error | error | The API returned a status from `502` to `599`. |
| `F200` | Schema Violation: Received A Response From API With A Structure/Data That Is Not Matching Its Schema | Reply off schema | warning | The reply body violates its schema. |
| `F205` | Schema Violation: no-501-if-implemented | Not implemented | warning | The API returned `501` for a documented operation. |
| `F206` | Received Success Response When Sending Wrong Data | Invalid data accepted | error | The API returned `2xx` for a mutation it should reject. |
| `F312` | Call Timeout | No reply in time | error | RESTest timed out on an open connection before it received the reply headers. |
| `F920` | A Status Code The Document Does Not Declare | Undeclared status code | warning | The document does not cover the status code. |
| `F921` | A Content Type The Document Does Not Declare | Undeclared content type | warning | The reply has an unexpected or missing media type. |

The name comes from [the catalogue](#the-catalogue) or RESTest. The title appears on screen.
Status and body checks require a complete reply. If only the status arrived before a failure,
RESTest can still include it in the [status counts](report.md#replies).

### `F100`, internal server error

[Switch](#switching-a-check-off) · `checks.internalServerError`

RESTest reports every `500`, even for deliberately invalid input or a documented `500`.
Check the API logs for the request. A dependency such as a database may have failed.

### `F121`, other server error

[Switch](#switching-a-check-off) · `checks.otherServerError`

RESTest reports `502` through `599` even when the document lists the status.

- For `502` or `504`, check the gateway and the service behind it.
- For `503`, check capacity and dependencies. A `Retry-After` header can also
  [pause requests](report.md#toldtowait).

### `F200`, reply off schema

[Switch](#switching-a-check-off) · `checks.replyOffSchema`

RESTest checks a nonempty JSON body against the schema for the operation, status and media type.

- **Mismatch.** A missing required property, a wrong type or invalid JSON can trigger `F200`.
  Read the detail lines for the affected fields.
- **Exceptions.** RESTest allows missing `writeOnly` properties and does not enforce `format` on replies.
  It discounts violations that masking a credential could explain.
- **No match.** Without a matching status or media type, RESTest skips schema validation.
  Check `F920` and `F921`.
- **Unable to check.** See [`notChecked[].reason`](report.md#notcheckedreason) for missing or unusable schemas,
  non-JSON media types, truncated bodies, unsupported encodings and masking that prevents parsing.

### `F205`, not implemented

[Switch](#switching-a-check-off) · `checks.notImplemented`

A `501` for a documented operation triggers this warning even if the document lists `501`.
Check whether the deployment implements the operation or uses `501` to indicate missing data.

### `F206`, invalid data accepted

[Switch](#switching-a-check-off) · `checks.invalidDataAccepted`

RESTest changes one part of an accepted request and marks the [mutation](switches.md#breaking-things-in-more-ways)
as one the API should reject. A `2xx` reply triggers `F206`.

```
error    Invalid data accepted  (F206)
         createRoleUsingPOST - POST http://127.0.0.1:59780/users/rbac/roles  ->  201
         the API accepted a request it should have refused: sent the words 'this is not JSON' as the body, which is not JSON
         curl -i -X POST 'http://127.0.0.1:59780/users/rbac/roles' -H 'Accept: */*' -H 'User-Agent: RESTest/2.0' -H 'Content-Type: application/json' --data-binary 'this is not JSON'
```

Check what the API actually stored or used.

- **Conversion.** A framework may convert numbers to strings, trim spaces or ignore an empty optional value.
- **Format.** A change to `format` alone can trigger `F206`, such as sending an impossible date.
- **Scope.** `F206` needs a mutation. A read that succeeds after a deletion does not trigger it, even when the series expected a refusal.

### `F312`, no reply in time

[Switch](#switching-a-check-off) · `checks.noReplyInTime`

RESTest timed out on an open connection before it received the status line and headers.
The timeout can also occur while sending the request.

```
error    No reply in time  (F312)
         GET /clusters/{cluster_id}/brokers/{broker_id}/configs - GET http://127.0.0.1:60613/v3/clusters/5L6g3nShT-eMCtK--X86sw/brokers/327/configs  ->  no reply
         no reply within 30.0s: a connection to the API was open, and RESTest stopped waiting before a reply's status line and headers came back
         curl -i -X GET 'http://127.0.0.1:60613/v3/clusters/5L6g3nShT-eMCtK--X86sw/brokers/327/configs' -H 'Accept: application/json' -H 'User-Agent: RESTest/2.0'
```

Look for `"timedOutWaitingFor": "reply"` in the [outcome](report.md#findingsinteractionoutcome).

| What happened | Does it trigger `F312`? |
|---|---|
| Connection timed out or the server refused it | No |
| Connection closed with an immediate failure | No |
| The connection opened but RESTest timed out waiting for headers | Yes |
| Headers arrived but the body stalled | No |

Check the API logs, downstream services and [request rate](known-limitations.md#traffic-and-waits).
An intermediary may have dropped a reused connection before the request reached the API.

By default, `engine.readTimeout` allows 30 seconds per read and `engine.callTimeout` allows
one minute for the whole call. Adjust the [timeouts](settings.md#engine) for slow operations.
Add `--max-time 35` to give a manual `curl` call five seconds more than the default read timeout.

### `F920`, undeclared status code

[Switch](#switching-a-check-off) · `checks.undeclaredStatusCode`

RESTest compares a status from `100` to `499` with the declarations for that operation.
An exact code, a range such as `4XX` or a `default` response can cover it.

```
warning  Undeclared status code  (F920)
         getKafkaConsumerGroup - GET http://127.0.0.1:60613/v3/clusters/5L6g3nShT-eMCtK--X86sw/consumer-groups/consumer-group-1  ->  404
         the API answered 404, which the document does not declare for this operation; it declares 200, 400, 401, 403, 429, 5XX
         curl -i -X GET 'http://127.0.0.1:60613/v3/clusters/5L6g3nShT-eMCtK--X86sw/consumer-groups/consumer-group-1' -H 'Accept: application/json' -H 'User-Agent: RESTest/2.0'
```

An expected refusal can still use an undocumented status. A `429` can trigger both a warning and a wait.

- If RESTest could read only some response declarations, it records `readInPart` in [`notChecked`](report.md#notchecked) for an unmatched status.
- If the operation declares no replies, RESTest records `noReplyDeclared` in [`notChecked`](report.md#notchecked).
- Neither `F920` nor `F921` applies when the request body uses a media type the operation does not accept.
- A parser can discard a malformed response declaration before RESTest sees it. See [known limitations](known-limitations.md#what-a-run-says).

### `F921`, undeclared content type

[Switch](#switching-a-check-off) · `checks.undeclaredContentType`

For a declared status from `100` to `499`, RESTest checks the media type of a nonempty reply.
A missing or unexpected `Content-Type` can trigger `F921`.

```
warning  Undeclared content type  (F921)
         addUser - POST http://127.0.0.1:53333/petclinic/api/users  ->  404
         the API answered 404 as application/problem+json, which the document does not declare for that status; it declares application/json
         curl -i -X POST 'http://127.0.0.1:53333/petclinic/api/users' -H 'Accept: application/json' -H 'User-Agent: RESTest/2.0' -H 'Content-Type: application/json' --data-binary '{"username":"john.doe","password":"1234abc","roles":[{"name":"C9dvPc"}]}'
```

| Declaration | Reply | Result |
|---|---|---|
| `application/json` | `Application/JSON; charset=utf-8` | Matches. Case and parameters do not matter |
| `application/json` | `application/problem+json` | `F921` |
| `application/*` | `application/problem+json` | Matches the range |
| `*/*` | No type | Passes the type check |
| No types listed | Body present | `noContentTypeDeclared` |

If RESTest read only some response declarations, an unmatched type gives `readInPart` in [`notChecked`](report.md#notchecked).
RESTest quotes up to 100 characters of the type and replaces unsafe display characters with `?`.

## Switching a check off

All eight [checks](switches.md#judging-what-came-back) run by default.
To disable schema validation for every operation in a run, use this command.

```bash
restest run api.yaml --url http://localhost:9966 --set checks.replyOffSchema=false
```

- A disabled check contributes no faults. Other checks and raw status counts still apply.
- Checks do not select requests. Their processing time can affect how many requests fit in the budget.
- Review `settings` in `report.json` to see which [settings](settings.md#checks) applied.

## How a fault looks on the screen

```
error    Internal server error  (F100)
         getVisit - GET http://localhost:9966/petclinic/api/visits/-2147483649  ->  500
         the API answered 500, so it fell over while handling this request
         curl -i -X GET 'http://localhost:9966/petclinic/api/visits/-2147483649' -H 'Accept: application/json' -H 'User-Agent: RESTest/2.0'
```

1. Read the severity, title and code.
2. Find the operation, method, URL and outcome.
3. Read the explanation and any details. `report.detailsShownPerFault` defaults to 10.
4. For a series, recreate earlier steps first. The command covers only the step shown.
5. Check the `curl` command before replaying it. Replace each complete `REDACTED-AUTH` placeholder with the corresponding credential.

[Console limits](report.md#while-it-runs) affect how many examples you see. RESTest still counts every finding.

## How faults are counted

RESTest counts each finding once. With both checks enabled, a `500` whose body violates its schema
can trigger `F100` and `F200`. RESTest counts the findings of a repeated request as new findings.

| In [`report.json`](report.md#reportjson) | What to look for |
|---|---|
| `totals` | Errors, warnings and affected operations |
| `faultsByCategory` | Occurrences of each kind |
| `faultsByStatus` | Faults by kind and status class, including successes |
| `faultsByOperation` | Which operations produced each kind |
| `serverErrors` | Operations that returned `500` or any `5xx`, even with those checks off |

## What a fault does to the exit code

A completed run with replies normally returns `1` for errors and `0` otherwise.
Warnings also trigger `1` when `checks.failOnWarnings` is on.

**No replies at all** can mean `3` even with `F312` findings.
Interruptions, internal failures and a refused opening lap have their own [exit codes](command-line.md#exit-codes).

## The catalogue

RESTest uses the [Web Fuzzing Commons](https://github.com/WebFuzzing/Commons) catalogue,
**version 0.9.0**. Check `faultCatalogue` before comparing reports.

- Within a version, compare codes. Across versions that include keys, compare keys such as `HTTP_STATUS_500`.
- RESTest 2.0 and 2.1 used catalogue 0.8.0 without keys. `F100` and `F200` kept their numbers in 0.9.0.
- `F920` and `F921` belong to RESTest. Their keys start with `RESTEST_`.
  Other tools may group those disagreements differently.
