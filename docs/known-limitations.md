# Known limitations

**Check the target before you run RESTest.** A test can create, change or delete data.
Use an API you have permission to test.

[Server](#target-server) · [Traffic](#traffic-and-waits) · [Credentials](#credentials) ·
[Requests](#what-a-run-sends) · [Results](#what-a-run-says) · [Input files](#the-files-a-run-reads)

## Target server

RESTest sends all operations to **one base address**. It ignores `servers` on individual paths
and operations, even when they point to a different host.

1. Check the top-level `servers` list. RESTest uses the first usable address by default.
2. To select a different server, pass [`--url`](command-line.md#base-address).
   Include the path to override a declared prefix such as `/api/v3`.
3. Check `RESTest testing <title> at <address>` on the console or `api.baseUrl` in [the report](report.md#api).

If different operations need different servers, run separate [plans](campaign-format.md)
with the relevant operations and address for each.

## Traffic and waits

RESTest limits concurrency to 16 by default. A fast API can still receive many requests per second.
Set `engine.mostRequestsPerMinute` below the API quota and try a short `--budget` first.

| Situation | What RESTest does |
|---|---|
| A rate limit in your settings | Spaces test requests across the whole API. Fetching the document and following redirects do not count against the rate |
| A `429`, or a `503` with a readable `Retry-After` | Pauses that operation. Another operation that asks for a wait during the pause can [pause the whole API](report.md#toldtowait) |
| The wait exceeds the remaining budget | Waits until the budget expires. There is no separate exit code for a wait |
| The API [refuses the opening lap](report.md#unauthorized) | Stops with `5` by default |
| An expired key later in the run, mixed replies, `403` or a sign-in redirect | Continues testing. These cases do not trigger the opening lap rule |
| The API stops answering after an initial success | Can reduce concurrency to one and keep trying. Check [timeouts](faults.md#f312-no-reply-in-time) and the request rate |

- RESTest reads `Retry-After`. It ignores `RateLimit`, `RateLimit-Policy` and `X-RateLimit-*` headers.
- See [`toldToWait`](report.md#toldtowait) for queued requests, skipped turns and what happens after a pause.
- Network delays can change the spacing between arrivals.
- RESTest follows redirects only with `engine.followRedirects=true`.

## Credentials

Supply an existing key, token or cookie through [`--auth` or `RESTEST_AUTH`](command-line.md#handing-over-a-key-or-a-token).
RESTest uses one set of credentials per run. It cannot sign in, complete OAuth flows or refresh expired tokens.

**Keep passwords out of URLs.** RESTest may expose passwords or keys when it prints the document URL, a declared server URL or a malformed address.
For Basic authentication, use `--auth 'header:Authorization=Basic <base64-credentials>'`.
An explicit header goes to every operation.

## What a run sends

`engine.userAgent` identifies RESTest unless the document supplies its own `User-Agent` parameter.

| Limit | Example or workaround |
|---|---|
| RESTest does not read rules for dependencies between parameters, such as IDL rules | RESTest may send `from` without `to` even when the API requires both |
| Optional parameters can share a setting with optional bodies | With `generation.optionalParametersBySize=false`, `generation.optionalBodyChance` controls both. Keep the default size strategy to adjust bodies alone |
| Reused values can return to their original operation | A successful login can teach RESTest an email it already used for registration. Registering it again may fail |

## What a run says

### Gaps in checks

A successful exit does not guarantee that RESTest checked every reply.
Review [`notChecked`](report.md#notchecked) and the [enabled checks](faults.md#switching-a-check-off).
Even `checks.failOnWarnings=true` leaves unchecked replies out of the failure count.

| Situation | Effect |
|---|---|
| You disable a check | It stops for all operations |
| A status or content type has no matching declaration | RESTest cannot select a schema. Disabling `F920` or `F921` can hide the mismatch without a `notChecked` entry |
| The document declares `*/*` and the reply omits `Content-Type` | The type check accepts it. The schema check skips the body without recording a reason |
| The document describes a reply only in words | With a body but no declared types, RESTest records the reply under [`notChecked`](report.md#notchecked). Swagger 2.0 without types can instead become `*/*` |
| The parser discards a malformed declaration such as `"404": "not found"` | A `404` can trigger `F920`. If RESTest detects an unreadable response reference, it can record `readInPart` under [`notChecked`](report.md#notchecked) instead |
| A reply starts with `500` but the connection breaks during the body | The status can count under `serverErrors` without an `F100` finding |

### Interpreting findings

Each section below says why a finding may not mean what it seems.

- [Undeclared status codes (`F920`)](faults.md#f920-undeclared-status-code)
- [Similar media types (`F921`)](faults.md#f921-undeclared-content-type)
- [Invalid input accepted (`F206`)](faults.md#f206-invalid-data-accepted)
- [Timeouts and reused connections (`F312`)](faults.md#f312-no-reply-in-time)

Two cases can make a finding harder to reproduce.

- **HTTP/1.0 over HTTPS.** A server that closes the connection after each reply can lose every other request.
- **Redirects.** If enabled, RESTest attributes the final reply or timeout to the original operation.
  A login page can trigger `F921`. The printed `curl` command stops at the redirect.

### Missing results

**Check the [process exit code](command-line.md#exit-codes).** After an internal failure (`4`),
JSON and HTML can still show an ordinary verdict.

| Symptom | Possible cause |
|---|---|
| `3` even though the API responds to other clients | RESTest could not attach a credential and recorded a transport failure |
| Network error | The HTTP engine can classify an internal recording failure as a network error |
| A reply counted but missing from a report | Processing failed before RESTest passed the exchange to the report |
| A warning appears only in the totals | By default the console prints up to 50 findings, including at most 10 warnings ([console limit](report.md#while-it-runs)) |
| Only one example in HTML | Open `report.json` for more examples. HTML needs JavaScript and embeds the JSON, so large reports produce large pages |

## The files a run reads

- **Settings** have a 1,048,576-byte limit. Run `restest run --print-settings` to see the effective settings.
  RESTest validates the file itself.
- **Dictionaries and plans** have [JSON Schemas](schemas.md). The YAML reader allows
  3,145,728 Unicode code points and 50 levels of nesting. It rejects recursive aliases.
- A rejected dictionary can appear in [`dictionaries.refused`](report.md#dictionaries)
  while testing continues. A bad plan or settings file stops the command with `2`.
