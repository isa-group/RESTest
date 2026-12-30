# Glossary

Use these terms to read the console and reports.
For terms specific to the code, see the [design glossary](../DESIGN.md#glossary).

**[Ablation](../switches.md).** A comparison of two runs that differ by one feature, to measure its effect.
For example, compare runs with and without the opening lap.

**Accepted request.** A request the API answered with a success status (`2xx`).
RESTest can change one part of an accepted request and try it again.

**[Attempt](../report.md#before-the-first-request).** A request RESTest tried to send, even if it never left the machine.

**Black-box testing.** Testing an API from its description and replies without access to its implementation.

**Budget.** Time RESTest allows for testing, including reading the document. The default is one minute.

- If every opening lap request gets `401`, RESTest normally [stops with code `5`](../report.md#unauthorized).
- With `schedule.stopAfterRequests=true`, RESTest can stop at a [request limit](../command-line.md#time-and-request-limits).

**Catalogue.** The [Web Fuzzing Commons list of fault codes](../faults.md#the-catalogue).
RESTest uses six codes from the catalogue and adds `F920` and `F921` in the range for individual tools.

**Check.** A rule RESTest applies to an exchange, such as comparing a reply body with its schema.
Each [check](../faults.md#switching-a-check-off) has its own switch.

**Clinic.** Spring PetClinic REST, the veterinary [practice API](03-a-first-run.md#a-practice-api) in the examples.

**Cut short.** The report uses `cutShort` in three ways, depending on where it appears.

- [Run](../report.md#reportjson) — An external interruption such as Ctrl-C stopped testing.
- [Opening lap](../report.md#phases) — The phase ended before RESTest finished its planned requests.
- [Reply body](../report.md#notcheckedreason) — The body exceeded `engine.maxRetainedResponseBytes`, so RESTest skipped the shape check.

**Dictionary.** A [file of values](06-dictionaries.md) for specific operations and places in a request.
Supply it with `--dictionary`.

**Draw.** One random choice of a strategy for a request or a value from the available sources.

**Error.** A fault indicating a server failure, a timeout on an open connection or acceptance of invalid input.
See [how findings affect the exit code](01-what-restest-is-for.md#what-it-finds).

**[Exchange](../faults.md).** A request and its reply. A timeout on an open connection before the reply headers arrive also counts (`F312`).

**Exit code.** The [number the command returns](09-exit-codes-and-ci.md#the-numbers) to the shell.
Use it to decide whether a build passes.

**Fault.** A problem a check finds in an exchange. RESTest classifies each fault as an [error or warning](01-what-restest-is-for.md#what-it-finds).

**Idle.** Time during which RESTest has no request in flight.
The summary gives it as a percentage of elapsed time.

**Key.** A credential the API expects with a request.
[Chapter 8](08-an-api-that-asks-for-a-key.md) shows how to supply one.

**Memory.** Values RESTest keeps from earlier replies and accepted inputs for use in later requests.
The source `observed` draws on [this memory](../campaign-format.md#what-observed-can-reuse).

**Not checked.** A reply a check could not judge, for example because the document gives no body schema.
See [`notChecked`](../report.md#notchecked) for reasons and affected operations.

**OpenAPI document.** A JSON or YAML description of the API, its operations, their inputs and possible replies.

**Opening lap.** The part of a run that tries each eligible operation once before random draws, within the budget.
It proceeds in [stages](01-what-restest-is-for.md#how-a-run-works). Disable it with `schedule.openingLap=false`.

**Operation.** An HTTP method and path, such as `GET /api/owners/{ownerId}`.
The document can also give it an `operationId` such as `getOwner`.

**Plan.** Instructions for choosing operations, building requests and drawing values.
RESTest supplies a built-in plan. See [The plan file](../campaign-format.md) to write your own.

**Pushing.** Trying unusual values such as an empty string or a number beyond the declared range.
The `fuzzing` strategy uses a built-in list for this.

**Reply.** What the API sends back, including a status code, headers and sometimes a body.

**Report.** RESTest writes `report.json` for programs and, by default, `report.html` beside it for browsers.
See [Reading a run report](../report.md).

**Sample.** A value the document gives to illustrate an input.
The source `example` uses these values.

**Seed.** The number that fixes the random choices of a run.
RESTest prints it beside the budget. See [Repeating a run](05-plans.md#repeating-a-run).

**Series.** Related requests about a resource the run creates.
For example, RESTest can create a resource, delete it and try to read it again.

**Setting.** A value that controls tool behavior, such as a timeout or concurrency limit.
See [chapter 7](07-settings.md).

**Share.** The chance in 100 of choosing a strategy on a new draw.
The shares in a [plan](05-plans.md) must total 100.

**[Skipped operation](../report.md#skippedoperations).** An operation RESTest could not read or support.
The list excludes operations the plan filters out. Check [operation states](../report.md#operationsstate) for eligible operations RESTest never reached.

**Source.** A place a strategy looks for a value, such as a dictionary or a sample in the document.

**Stage.** A group of operations in the opening lap.
Each stage waits up to `schedule.openingLapPatience` for replies from the previous stage.

**Status code.** The three-digit HTTP number in a reply.
Common classes include success (`2xx`), redirection (`3xx`), client error (`4xx`) and server error (`5xx`).

**Stored run.** The [SQLite database](../report.md#runsqlite) of exchanges RESTest records with `--store`.
It excludes lost requests and requests still pending at shutdown.

**Strategy.** One way to build requests.
The [four kinds](../campaign-format.md#strategies) are `nominal`, `mutation`, `sequences` and `fuzzing`.

**Switch.** A setting with the value `true` or `false`.
For example, `checks.failOnWarnings` controls whether warnings alone make the run exit with `1`.

**Title.** The name RESTest prints before a fault code, such as `Internal server error` for `F100`.

**[Turn](../report.md#before-the-first-request).** A chance for one operation to send one request.
RESTest can skip a turn while the operation waits.

**[Verdict](../report.md#verdict).** The result RESTest derives from recorded exchanges and the reason testing stopped.
An internal failure can change the process exit code without changing the report verdict.

**Warning.** A fault indicating a mismatch between the API and its document.
Either may need correction. See [errors and warnings](../faults.md#errors-and-warnings).

**[Weight](../campaign-format.md#choosing-instead-of-ordering).** The number a plan assigns to a source in a `weighted` group.
RESTest draws among the sources that answer, in proportion to their weights.

The built-in plan gives dictionaries a weight of 40 out of 100.
When all five sources answer, dictionaries have a 40% chance on each draw.

[Back to the manual](README.md)
