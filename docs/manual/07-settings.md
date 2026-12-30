# Settings

Use `--set` to change how RESTest runs without rebuilding it.
Use a [plan](05-plans.md) to choose operations and sources of values.

| To change | Use |
|---|---|
| Requests in flight, timeouts, checks | [Settings](../settings.md) |
| The mix of strategies or operations | [The plan file](../campaign-format.md) |
| Budget, output directory or credentials | [Command-line options](../command-line.md#the-options-of-restest-run) |

## Seeing the settings

Print the start of the settings file.

```bash
restest run --print-settings | head -22
```

```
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
```

- Read the comment above each setting for its purpose and the note beside it for its source.
- Save the full output with `restest run --print-settings > settings.yaml` to edit it.
- Leave a calculated setting commented out for RESTest to adjust it.
  For example, `callTimeout` normally doubles the longest connection, read or write timeout.

## Changing a setting

Try one request at a time against the [clinic](03-a-first-run.md#a-practice-api).
Choose one of these three ways. When several specify the same setting, the last method below takes precedence.

1. Save only the changes you need in `settings.yaml` and pass it with `--settings`.

   ```yaml
   engine:
     maxConcurrency: 1
   ```

   ```bash
   restest run http://localhost:9966/petclinic/v3/api-docs --budget 30s --settings settings.yaml
   ```

2. Set an environment variable for one command.
   Use `RESTEST_`, capital letters and underscores between words.

   ```bash
   RESTEST_ENGINE_MAX_CONCURRENCY=1 restest run http://localhost:9966/petclinic/v3/api-docs --budget 30s
   ```

   For a container, see [passing variables in chapter 2](02-installing.md#with-docker).

3. Use `--set` on the command line. Repeat it for other settings.

   ```bash
   restest run http://localhost:9966/petclinic/v3/api-docs --budget 30s --set engine.maxConcurrency=1
   ```

Check the startup lines for changes from the defaults.
To see the effective values and their sources, look at [`settings`](../report.md#settings) in `report.json`.

## Limiting concurrency and rate

**Concurrency** limits how many requests can be in flight together.
RESTest starts with four by default and can increase to 16.
Use `engine.maxConcurrency=1` if the API can handle only one at a time.

**Rate** limits how often RESTest sends requests, even when replies arrive immediately.
By default, [`engine.limitTheRate`](../settings.md#engine) is off.
Within the concurrency limit, the rate depends on how fast the machine sends requests and the API answers.

| Clinic run | Requests | Elapsed time | Approximate requests per second |
|---|---|---|---|
| [Chapter 3 summary](03-a-first-run.md#read-the-result) | 7,647 | 30.5 seconds | 250 |
| [Chapter 4 pictures](04-reading-what-a-run-says.md#the-page), a different clinic build tested by RESTest 2.4.0 ([report](images/clinic-run/report.json)) | 182,898 | 60.2 seconds | 3,000 |

To stay within an agreed quota, set the rate below it. Try 300 requests per minute on the clinic.

```bash
restest run http://localhost:9966/petclinic/v3/api-docs --budget 30s --set engine.mostRequestsPerMinute=300
```

- RESTest spaces dispatches by at least 0.2 seconds at this rate.
  Network delays can change the spacing at the server.
- Setting the rate enables `engine.limitTheRate` unless you explicitly turn it off.
- Check the summary for time spent holding requests back.

```
145 requests to 43 operations in 30.0s, 85% of it idle (81% keeping to the rate it was given)
```

Here the rate limit accounts for 81 percentage points of the 85% idle time.
See [traffic and waits](../known-limitations.md#traffic-and-waits) for requests outside this limit.

## Waiting for a reply and keeping its body

| What you see | What to try |
|---|---|
| A read takes longer than the default 30 seconds | Set `--set engine.readTimeout=2m`. Check any explicit `engine.callTimeout` too |
| The report lists `cutShort` under `notChecked` | Increase `engine.maxRetainedResponseBytes` if you need to check the whole body |

- Write durations as `500ms`, `30s`, `5m` or `2h`. A plain number means seconds.
- RESTest keeps up to 1,048,576 bytes per reply body by default.
  It skips the shape check if it cuts the body short.

## Switches

Use a true or false setting to turn one behavior on or off.
For example, skip the [opening lap](01-what-restest-is-for.md#how-a-run-works) with this command.

```bash
restest run http://localhost:9966/petclinic/v3/api-docs --budget 30s --set schedule.openingLap=false
```

- Turn off an individual check, mutation or kind of series to measure its effect.
- Turn on `checks.failOnWarnings` to [fail a build on warnings](09-exit-codes-and-ci.md).
- See [The switches](../switches.md) for comparisons and files that change related settings together.

Keep credentials out of settings files. The [next chapter](08-an-api-that-asks-for-a-key.md) shows where to supply them.
