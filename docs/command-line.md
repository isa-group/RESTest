# The command line

Run `restest run api.yaml` to test the first usable server in an OpenAPI document.
To test a local copy for up to 30 seconds, specify the address and budget.

```bash
restest run api.yaml --url http://localhost:8080/api/v3 --budget 30s
```

[Options](#the-options-of-restest-run) · [Credentials](#handing-over-a-key-or-a-token) ·
[Environment](#the-environment) · [Exit codes](#exit-codes) · [Compatibility](#what-frozen-means)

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
You can omit it when printing the campaign or settings.

| Option | Value | Default | What it does |
|---|---|---|---|
| `--url` | `<base>` | first usable top-level server | Sets the [base address](#base-address) for all operations |
| `--auth` | `<key>` | none | Supplies a [credential](#handing-over-a-key-or-a-token). Repeat for multiple credentials |
| `--budget` | `<duration>` | `60s` | Sets the testing budget, including time spent reading the document |
| `--seed` | `<number>` | RESTest picks and prints one | Fixes random choices. Replies and timing can still change the run. See [reproducible runs](switches.md#getting-the-seed-back) |
| `--out` | `<directory>` | `restest-out` | Sets the [output directory](report.md#where-the-files-go). A new run can replace previous results |
| `--dictionary` | `<file-or-directory>` | none | Loads [values to try](dictionary-format.md). Repeat for multiple files or directories |
| `--campaign` | `<file>` | built-in plan | Selects a [plan](campaign-format.md) for operations and sources of values |
| `--print-campaign` | — | — | Prints the built-in plan and exits. Incompatible with `--campaign` and `--print-settings` |
| `--settings` | `<file>` | none | Reads [settings](settings.md) from a file |
| `--set` | `<group.key=value>` | none | Overrides one setting. Repeat to set more |
| `--print-settings` | — | — | Prints the effective settings and the source of each value, then exits |
| `--store` | — | off | Saves recorded exchanges in [`run.sqlite`](report.md#runsqlite). Lost requests and requests still pending at shutdown have no record |

Use the [JSON Schemas](schemas.md) to check a dictionary or campaign.

### Base address

RESTest uses one base address for the run. It ignores servers specific to a path or operation.
With a top-level server of `https://example.org/api/v3`, these commands target different copies of the API.

| Option | Base address |
|---|---|
| Omit `--url` | `https://example.org/api/v3` |
| `--url http://localhost:8080/` | `http://localhost:8080/api/v3` |
| `--url http://localhost:8080/test` | `http://localhost:8080/test` |

A path such as `/v3` alone needs a host. If `--url` supplies only a host and scheme,
RESTest looks for a path in this order.

1. Use the first server with the same scheme, host and port, even if its path is empty.
2. Otherwise use the first resolved, usable address or resolved path in document order.
3. Otherwise use the first readable directory, or the root if none exists.

An unusable address or a missing host with no usable server gives exit code `3`.
Keep queries and credentials out of `--url`. RESTest rejects them and may print [malformed addresses](known-limitations.md#credentials).

### Time and request limits

Use `500ms`, `30s`, `5m`, `2h`, seconds alone or an ISO 8601 duration such as `PT1M30S`.
Allow extra time for outstanding requests and report writing.

- For a request limit, set `schedule.stopAfterRequests=true` and `schedule.requestsBeforeStopping`.
- By default, RESTest stops early if every request in the opening round receives a `401`.
  See [`unauthorized`](report.md#unauthorized).
- RESTest can stop if it cannot build requests in the first ordinary round or if nothing answers.
  It checks for unanswered attempts at round boundaries. The threshold is `schedule.workAheadFactor`
  times `engine.maxConcurrency` (32 by default), with no replies so far.
- You can also [stop a run](#stopping-a-run) yourself.

### Handing over a key or a token

Use `RESTEST_AUTH` to supply one credential outside the command line.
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
**Header names remain visible.** This failure can cause exit code `4`.
See [credential limits](known-limitations.md#credentials) and [the masking rules](adr/0029-the-key-an-api-asks-for.md).

## The environment

| Variable | Value |
|---|---|
| `RESTEST_AUTH` | One credential. An explicit `--auth` for the same place takes precedence. RESTest excludes credentials from printed settings |
| `RESTEST_<GROUP>_<KEY>` | One [setting](settings.md). For example, `RESTEST_ENGINE_MAX_CONCURRENCY=1` sets `engine.maxConcurrency` to 1 |

RESTest ignores empty variables. For settings, `--set` wins over environment variables,
then `--settings`, then built-in defaults.

## Files of arguments

`restest run @petclinic.args` inserts arguments from a file. Files can refer to other files.
RESTest reads `@a.args @a.args` twice. Within one argument, it reads each absolute path once,
even if nested files repeat it. A single reference can also read a pipe,
as in `restest run api.yaml @<(./print-my-arguments)` in Bash.

- Separate arguments with whitespace. Outside quotes, `#` starts a comment.
- Quote a value containing spaces or `#`. Inside quotes, double literal backslashes to avoid escapes such as `\n`.
- Separate `--auth` and a quoted value with whitespace. In a file, `--auth='key'` splits into two arguments.
- Use `@@` on the command line for a literal leading `@`. If the path is missing or lacks read permission, RESTest keeps the argument as written.
  A directory or an error while reading the file gives exit code `2`.

```text
--auth k3y\path
--auth 'k3y\\path#1'
--auth 'header:Authorization=Bearer eyJhbGciOi...'
```

## Stopping a run

Press **Ctrl-C** or send `kill` or `docker stop`. During testing, RESTest takes these steps.

1. Stop generating requests. Queued requests can still go out.
2. Wait up to `schedule.interruptGrace` (2 seconds by default). Count outstanding requests as unanswered.
3. Print the summary, mark `report.json` with `"cutShort": true`, write HTML if enabled and close any store.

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
| Before SQLite closes | Keep `run.sqlite` with its `-wal` and `-shm` files. Unsaved exchanges can be lost |
| Forced termination, such as `kill -9` or `taskkill /F` | No opportunity to finish writing. This also applies if Docker forces a stop after its grace period |

## Exit codes

Use the process exit code in scripts. These descriptions match `restest help run`.

| Code | Meaning |
|---|---|
| `0` | The run finished and found no error in the API; any warnings, and any replies it could not check, are counted in its summary and in its report. |
| `1` | The run finished and found at least one error in the API, or a warning when checks.failOnWarnings asks. |
| `2` | The command line was wrong, or a plan, a settings file or a key it named could not be used. Nothing was sent. |
| `3` | Nothing was tested: the document describes no operation that can be tried, there is no address to send requests to or nowhere to write the results, or not one request was answered - none could be built, the budget ran out before the first, or nothing at the address replied. The run says which. |
| `4` | RESTest itself went wrong - it lost requests on their way, had to keep exchanges without their details, or broke outright - so what it printed may be incomplete. The message and the stack trace are what to report. |
| `5` | The API stopped the run before its time was up: it would not let the run test it. What the run found until then was printed and written, and the verdict in report.json says why - today always unauthorized: the API answered 401 to every request of the opening lap, so the run needs a key it does not have. |
| `130` | The run was stopped with Ctrl-C. What it found until then was printed and written, and report.json says it was cut short - or the run says what it did not leave behind. |
| `143` | The run was stopped with kill or docker stop. What it found until then was printed and written, and report.json says it was cut short - or the run says what it did not leave behind. |

- **`0`** also covers successful help, version and print commands. A completed test covers only enabled checks and replies they could judge.
  Review [unchecked replies](report.md#notchecked) and skipped operations.
- **`1`** includes [warnings](faults.md#errors-and-warnings) only with `--set checks.failOnWarnings=true`.
- **`4`** takes precedence over missing replies. Include `restest version` when reporting a failure.
- **`5`** means you should check credentials. To continue after the initial refusals, set `schedule.stopWhenTheOpeningLapIsRefused=false`.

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

Console wording and Java APIs can change in any release. If you use the modules as libraries,
pin the exact [Maven Central version](adr/0044-maven-central.md).
