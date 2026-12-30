# What RESTest is for

RESTest tests a running REST API against its OpenAPI document.
It builds requests, sends them over HTTP and reports where the API fails or contradicts the document.

**Use a disposable copy of the API.** RESTest can create, change and delete real data.
To restrict the methods it uses, see [chapter 5](05-plans.md#changing-nothing-on-the-api).

## Testing from the outside

Give RESTest an OpenAPI 2.0, 3.0 or 3.1 document as a file or URL.
If the document gives no usable server address, supply one with [`--url`](../command-line.md#base-address).

- RESTest uses **black-box testing**. It needs no access to the code, database or logs.
- It can spot a missing order total if the document requires one.
- It cannot tell whether the API added the prices correctly from the shape of the total alone.

## What it finds

Start with the severity of a [fault](../faults.md).
Each code identifies a kind of fault. RESTest uses [catalogue codes](../faults.md#the-catalogue) such as `F100` and adds `F920` and `F921`.

- An **error** indicates a failure while handling a request.
  Look for server errors (`F100`, `F121`), invalid input accepted (`F206`) or a timeout on an open connection (`F312`).
- A **warning** indicates a mismatch between the API and its document.
  Check the body shape (`F200`), an unimplemented operation (`F205`), the status code (`F920`) or the content type (`F921`).

A run that finishes with at least one error exits with `1`.
Warnings alone give `0` by default or `1` with `--set checks.failOnWarnings=true`.
See [chapter 9](09-exit-codes-and-ci.md) for other outcomes.

To investigate a fault, start with the request that triggered it.

1. Find an example in the report. Compare the request and reply with the document.
2. Check the API logs for a server error. A database outage can also cause a `500`.
3. For a mismatch, decide whether to correct the API or update the document.
4. Use the `curl` command to check a fix. Restore any credentials and data the request needs.

## How a run works

The **budget** allows one minute by default, including time to read the document.
Set `--budget 30s` for a 30-second test. Allow extra time for outstanding requests and reports.

1. RESTest reads the document and sets aside operations it cannot test.
   Check the reasons in [`skippedOperations`](../report.md#skippedoperations).
2. In the **opening lap**, RESTest tries each eligible operation once, as time allows.
   It lists resources, creates them, reads individual resources, changes them and finally deletes them.
   Between stages it waits for replies so it can reuse identifiers.

   See [the first round of a run](../campaign-format.md#the-first-round-of-a-run).
3. RESTest then chooses a strategy for each new draw. It checks replies throughout the run.

The [built-in plan](05-plans.md#the-plan-restest-carries) sets the chances below for each draw.
The examples use the [practice clinic](03-a-first-run.md#a-practice-api).

| Chances in 100 | What RESTest tries | Clinic example |
|---|---|---|
| 45 | Build a request the API can accept | Look up an owner using an identifier from a reply |
| 30 | Change one thing in an accepted request | Remove a required field |
| 15 | Start a series around a creation | Create a pet, delete it and try to read it |
| 10 | Push the API with unusual values | Send a number beyond the range of a 32-bit integer |

The counts in the summary can differ from these shares.

- Without a suitable request to change, RESTest builds an ordinary request.
- A series needs a suitable creation. Later steps take priority over new draws.
- For the seed and how to repeat choices, see [chapter 5](05-plans.md).

## When testing stops early

- If every opening lap request gets `401`, RESTest normally stops with exit code `5`.
  A different status before the decision prevents this stop.
  See [`schedule.stopWhenTheOpeningLapIsRefused`](10-troubleshooting.md#the-api-stopped-the-run-exit-code-5).
- To stop at a request count, set `schedule.stopAfterRequests=true` and `schedule.requestsBeforeStopping`.
- See [time and request limits](../command-line.md#time-and-request-limits) for other reasons RESTest stops sending early.

To inspect recorded exchanges, add [`--store`](03-a-first-run.md#keeping-exchanges).

## When to use it

- During development, give a failing request to the developer or [coding agent](../for-coding-agents.md) working on the API.
- Before a release, try inputs outside the usual range.
- In [continuous integration](09-exit-codes-and-ci.md), use the exit code to catch regressions.
- For an unfamiliar API, compare its replies with the promises in its document.

## Before you start

1. Choose an [installation method](02-installing.md). RESTest needs no account or configuration file.
2. Use Docker for the [practice clinic](03-a-first-run.md#a-practice-api), or choose a test API you control.
3. Open a shell such as Bash or Zsh. The examples use `restest` for the installed command.

```bash
restest run http://localhost:9966/petclinic/v3/api-docs --budget 30s
```

Use `curl` to check an address, [`jq`](https://jqlang.org/) to query JSON and
[`sqlite3`](https://sqlite.org/cli.html) to inspect a stored run.
The examples show output from individual runs. Expect different counts on your machine.

[Next — Installing RESTest](02-installing.md)
