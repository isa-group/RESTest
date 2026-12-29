# The command line

Run `restest run api.yaml` to test the first usable server in an OpenAPI document.
To test a local copy for up to 30 seconds, specify the address and budget.

```bash
restest run api.yaml --url http://localhost:8080/api/v3 --budget 30s
```

[Options](#the-options-of-restest-run) · [Time](#time-and-request-limits) · [Credentials](#handing-over-a-key-or-a-token) ·
[Environment](#the-environment) · [Argument files](#files-of-arguments) · [Stopping](#stopping-a-run) ·
[Exit codes](#exit-codes) · [Compatibility](#what-frozen-means)

## Commands

| Command | What it does |
|---|---|
| `restest run <specification> [options]` | Tests the API and writes a [report](report.md) |
| `restest version` | Prints the RESTest version, Java version and platform. Include both lines in bug reports |
| `restest help [<command>]` | Shows usage. Try `restest help run` or `restest run --help` |

- Use `-h` or `--help` for help. `restest --help` also points to the [guide for coding agents](for-coding-agents.md).
- Use `-V` or `--version` with `restest`, `run` or `version` to print the version.
- `restest` alone lists the commands and exits with `2`.

## The options of `restest run`

For a test run, supply `<specification>` as a file, URL or classpath resource.
You can omit it when printing the plan or settings.

| Option | Value | Default | What it does |
|---|---|---|---|
| `--url` | `<base>` | first usable top-level server | Sets the [base address](#base-address) for all operations |
| `--auth` | `<key>` | none | Supplies a [credential](#handing-over-a-key-or-a-token). Repeat for multiple credentials |
| `--budget` | `<duration>` | `60s` | Sets the testing budget, including time spent reading the document |
| `--seed` | `<number>` | RESTest picks and prints one | Fixes random choices. Replies and timing can still change the run. See [reproducible runs](switches.md#getting-the-seed-back) |
| `--out` | `<directory>` | `restest-out` | Sets the [output directory](report.md#where-the-files-go). RESTest removes only `report.json`, `report.html`, their `.partial` files, `run.sqlite`, `run.sqlite-wal` and `run.sqlite-shm`, even when you omit `--store` |
| `--dictionary` | `<file-or-directory>` | none | Loads [values to try](dictionary-format.md). Repeat for multiple files or directories |
| `--campaign` | `<file>` | built-in plan | Selects a [plan](campaign-format.md) for operations and sources of values |
| `--print-campaign` | — | — | Prints the built-in plan and exits. Incompatible with `--campaign` and `--print-settings` |
| `--settings` | `<file>` | none | Reads [settings](settings.md) from a file |
| `--set` | `<group.key=value>` | none | Overrides one setting. Repeat to set more |
| `--print-settings` | — | — | Prints the effective settings and the source of each value, then exits |
| `--store` | — | off | Saves recorded exchanges in [`run.sqlite`](report.md#runsqlite). Lost requests and requests still pending at shutdown have no record |

Use the [JSON Schemas](schemas.md) to check a dictionary or plan.

### Base address

RESTest uses one base address for the run. It ignores servers specific to a path or operation.
With a top-level server of `https://example.org/api/v3`, these values of `--url` give these base addresses.

| `--url` | Base address |
|---|---|
| Not given | `https://example.org/api/v3` |
| `http://localhost:8080/` | `http://localhost:8080/api/v3` |
| `http://localhost:8080/test` | `http://localhost:8080/test` |

A server entry such as `/v3` gives a path without a host. Supply the host with `--url`.
If `--url` gives only a scheme and host, RESTest takes the path from the top-level `servers` list.
A `--url` with only `/` after the host and port also takes the path from the servers.

RESTest replaces server variables with their defaults. An address is *resolved* when no braces remain.

1. RESTest uses the first server with the same scheme, host and port, even if its path is empty.
2. Otherwise, RESTest uses the first resolved entry that gives a usable address or a path alone.
3. Otherwise, RESTest uses the first readable directory. If none exists, it uses the root.

Without a usable address, RESTest exits with `3`. Never put a password in `--url`.
RESTest refuses a query or a user name there, but may print [malformed addresses](known-limitations.md#credentials).

### Time and request limits

For `--budget`, use `500ms`, `30s`, `5m`, `2h`, seconds alone or an ISO 8601 duration such as `PT1M30S`.
Allow extra time for outstanding requests and report writing.

To limit requests, set `schedule.stopAfterRequests=true` and `schedule.requestsBeforeStopping`.
At this limit, RESTest uses the results to determine the [verdict](report.md#verdict).

In the [opening lap](manual/11-glossary.md), RESTest tries each [eligible operation](report.md#before-the-first-request) once.
The setting `schedule.openingLap=false` or a plan [with only fuzzing strategies](campaign-format.md#the-first-round-of-a-run) turns the opening lap off.

After the opening lap, RESTest repeats **passes**. A pass gives each eligible operation one [turn](report.md#before-the-first-request).
Without an opening lap, the run starts with the first pass.

| Why RESTest stops sending early | Exit code |
|---|---|
| The API [refuses the opening lap](report.md#unauthorized) with `401` | `5` |
| RESTest fails to build a request on every turn of the first pass. A turn skipped during a pause prevents this stop | `3` if nothing answered. Otherwise, the replies decide |
| No complete reply has arrived and at least 32 [attempts](report.md#before-the-first-request) have ended without one (default threshold). RESTest checks this after the opening lap and after each pass | `3` |
| You [stop the run](#stopping-a-run) with Ctrl-C, `kill` or `docker stop` | `130` or `143` |

The threshold is `schedule.workAheadFactor` × `engine.maxConcurrency` (2 × 16 = 32 by default).

RESTest still waits for outstanding requests. A late reply can change the verdict.
If RESTest lost requests, it returns `4` instead unless you interrupted the run.

### Handing over a key or a token

Pass a credential with `--auth <value>`. Repeat the option for multiple credentials.
`RESTEST_AUTH` supplies one credential outside the command line.
The examples below show shell arguments. Omit the enclosing quotes from the variable value.

| Value for `--auth` | Where RESTest sends it |
|---|---|
| `special-key` | Operations that require the only API key in the document |
| `api_key=special-key` | Operations that require the named API key |
| `header:X-API-Key=special-key` | Every request, in a header |
| `query:apiKey=special-key` | Every request, in the query string |
| `'header:Authorization=Bearer eyJhbGciOi...'` | Every request, as a bearer token |
| `cookie:JSESSIONID=8F3A2C...` | Every request, as a session cookie |

RESTest shows where it will send credentials before testing. It masks recognised values in output,
including `curl` examples and stored exchanges. Examples include `REDACTED-AUTH.api_key` and
`REDACTED-AUTH.header.X-API-Key`.

If masking fails, RESTest drops the bodies and hides the address, parameter values and header values.
Header names remain visible. This failure can cause exit code `4`.
See [credential limits](known-limitations.md#credentials) and [the masking rules](adr/0029-the-key-an-api-asks-for.md).

## The environment

| Variable | Value |
|---|---|
| `RESTEST_AUTH` | One credential. An explicit `--auth` for the same place takes precedence. RESTest excludes credentials from printed settings |
| `RESTEST_<GROUP>_<KEY>` | One [setting](settings.md). For example, `RESTEST_ENGINE_MAX_CONCURRENCY=1` sets `engine.maxConcurrency` to 1 |

RESTest ignores empty variables. For settings, `--set` wins over environment variables,
then `--settings`, then built-in defaults.

## Files of arguments

In `restest run @petclinic.args`, RESTest replaces `@petclinic.args` with the arguments in that file.
A file can include other files.

- Within one `@file` argument, RESTest reads each absolute path once, even through nested files.
- With `@a.args @a.args`, RESTest reads the same file twice.
- In Bash, a pipe also works, as in `restest run api.yaml @<(./print-my-arguments)`.

Separate arguments with whitespace. Outside quotes, `#` starts a comment.

- Quote values containing spaces or `#`. Inside quotes, double literal backslashes to avoid escapes such as `\n`.
- In a file, `--auth='key'` becomes two arguments, `--auth=` and `key`. Write `--auth 'key'` instead.
- Write `@@` for a literal leading `@`.
- If the path is missing or lacks read permission, RESTest keeps the argument as written.
- A directory or an error while reading the file ends the command with `2`.

```text
--auth k3y\path
--auth 'k3y\\path#1'
--auth 'header:Authorization=Bearer eyJhbGciOi...'
```

## Stopping a run

Press **Ctrl-C** or send `kill` or `docker stop`. During testing, RESTest takes these steps.

1. RESTest stops generating requests. Queued requests can still go out.
2. RESTest waits up to `schedule.interruptGrace` (2 seconds by default) and counts outstanding requests as unanswered.
3. RESTest prints the summary and writes `"cutShort": true` to `report.json`.
   It writes HTML if enabled and closes the store if open.

```
$ restest run openapi.yaml --url http://localhost:9966/petclinic/api --budget 60s --store
...
^C
1107 requests to 35 operations in 12.7s, 6% of it idle, cut short
...
restest: the run was stopped from outside after 12.4s of its 60s budget; what is reported above, and in report.json, is what it found until then
report written to restest-out/report.json (1.2 MiB)
page written to restest-out/report.html (1.3 MiB)
run stored in restest-out/run.sqlite (3.1 MiB)
$ echo $?
130
```

The default deadline for waiting and writing is 7 seconds in total
(`schedule.interruptGrace` plus `schedule.interruptWritingGrace`). A second Ctrl-C does not shorten it.

| When you stop the run | What to expect |
|---|---|
| While RESTest reads the document | No new report. Old files can still be present |
| While RESTest writes results | If time runs out, RESTest lists missing files. It allows `schedule.interruptLookingGrace` (1 second by default) to inspect the directory |
| Before SQLite closes | Keep `run.sqlite` with its `-wal` and `-shm` files. You can lose exchanges that RESTest has yet to save |
| Forced termination, such as `kill -9` or `taskkill /F` | No opportunity to finish writing. This also applies if Docker forces a stop after its grace period |

## Exit codes

Use the process exit code in scripts. Each row starts with the text of `restest help run`.

| Code | Meaning |
|---|---|
| `0` | The run finished and found no error in the API; any warnings, and any replies it could not check, are counted in its summary and in its report. `--help`, `version` and the print options also return `0` on success. See [unchecked replies](report.md#notchecked) and [skipped operations](report.md#skippedoperations). |
| `1` | The run finished and found at least one error in the API, or a warning when checks.failOnWarnings asks. Set it with `--set checks.failOnWarnings=true`, a settings file or `RESTEST_CHECKS_FAIL_ON_WARNINGS`. |
| `2` | The command line was wrong, or a plan, a settings file or a key it named could not be used. Nothing was sent. |
| `3` | Nothing was tested: the document describes no operation that can be tried, there is no address to send requests to or nowhere to write the results, or not one request was answered - none could be built, the budget ran out before the first, or nothing at the address replied. The run says which. |
| `4` | RESTest itself went wrong - it lost requests on their way, had to keep exchanges without their details, or broke outright - so what it printed may be incomplete. The message and the stack trace are what to report. If RESTest loses requests, it returns `4` even when no request received a reply. |
| `5` | The API stopped the run before its time was up: it would not let the run test it. What the run found until then was printed and written, and the verdict in report.json says why - today always unauthorized: the API answered 401 to every request of the opening lap, so the run needs a key it does not have. `schedule.stopWhenTheOpeningLapIsRefused=false` lets the run continue. Other API stops would use a new verdict in `report.json` and keep code `5`. |
| `130` | The run was stopped with Ctrl-C. What it found until then was printed and written, and report.json says it was cut short - or the run says what it did not leave behind. |
| `143` | The run was stopped with kill or docker stop. What it found until then was printed and written, and report.json says it was cut short - or the run says what it did not leave behind. |

### Numbers RESTest does not choose

Check launcher messages before interpreting a number as a test result.

| Source | Code | Cause |
|---|---|---|
| Checkout script | `127` | Build the current version first |
| Release launcher | `127` | Check `PATH`, `JAVA_HOME`, Java 21 or later and JVM options |
| Docker | `125`, `126`, `127` | Docker could not start the container or command |
| jbang | `1`, `2`, `3`, `4` | Check `[jbang]` messages for dependency, Java, catalog or internal errors. Initial downloads can also return a curl code |
| Terminal | `129` | Closing the terminal can trigger shutdown and report writing |
| Operating system | `137` | Forced termination, including container memory limits |
| Java | `1` | Startup failure, such as a missing class or invalid option |
| Java | `3` | Out of memory with `-XX:+ExitOnOutOfMemoryError` |

## What frozen means

Within 2.x, RESTest keeps command, option and environment variable names and meanings.
It also preserves exit code meanings and the filenames `report.json`, `report.html` and `run.sqlite`.
Minor releases can add to this [contract](adr/0015-command-line-contract.md).

**Exception in 2.2.0.** RESTest began distinguishing errors from warnings.
A run with only `F200` now returns `0`. Set `checks.failOnWarnings=true` to restore `1`.
The new errors `F121`, `F206` and `F312` can also turn a previous `0` into `1`.
Each check has a [switch](switches.md#judging-what-came-back).

Console wording and Java APIs can change in any release. If you use the modules as libraries,
pin the exact [Maven Central version](adr/0044-maven-central.md).
