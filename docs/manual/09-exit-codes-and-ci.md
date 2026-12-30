# Exit codes and continuous integration

Use the process exit code to decide whether a build passes.
Read it immediately after the command, before another command changes `$?`.

```bash
restest run http://localhost:9966/petclinic/v3/api-docs --budget 30s
echo $?
```

## The numbers

| Code | What to do |
|---|---|
| `0` | The run passed. Check which operations and replies RESTest could test |
| `1` | Inspect the [errors or warnings](01-what-restest-is-for.md#what-it-finds) that failed the run |
| `2` | Fix the command, plan, settings or credential before retrying |
| `3` | Nothing was tested. Check the [possible causes](../command-line.md#exit-codes) |
| `4` | Investigate a RESTest failure. Results may be incomplete |
| `5` | Check credentials after an [API refusal](10-troubleshooting.md#the-api-stopped-the-run-exit-code-5) |
| `130` | Someone pressed Ctrl-C. Check for partial results |
| `143` | A termination signal interrupted the run, for example from `kill` or `docker stop` |

- **Check the exit code even if a report exists.** An internal failure can leave an ordinary [verdict](../report.md#verdict).
- For `0`, inspect [`notChecked`](../report.md#notchecked) and [operation states](../report.md#operationsstate).
  A missing schema can prevent a body check without failing the build.
- If RESTest never started, check the [launcher messages](../command-line.md#numbers-restest-does-not-choose) first.

## In a script

Wait for the [clinic readiness check](03-a-first-run.md#a-practice-api) before running RESTest.
If the clinic cannot serve its document yet, RESTest can exit with `3`.

Capture the code even in a shell that stops on failure.

```bash
code=0
restest run http://localhost:9966/petclinic/v3/api-docs --budget 30s || code=$?
case $code in
  0) echo "RESTest passed" ;;
  1) echo "Check the findings in restest-out/report.html" ;;
  *) echo "Check the run (exit code $code)" ;;
esac
exit "$code"
```

This script preserves the distinction between an API finding, an interruption and a failed test setup.
Use [chapter 10](10-troubleshooting.md) to investigate unexpected codes.

## In GitHub Actions

Start a fresh clinic for each job and keep the reports even when the test step fails.
Replace the image, readiness URL and document address to test your own API.
Pass the service address with `--url` or RESTest may use a [production server from the document](../command-line.md#base-address).

```yaml
name: API tests

on: [push, pull_request]

jobs:
  restest:
    runs-on: ubuntu-latest
    services:
      api:
        image: springcommunity/spring-petclinic-rest:4.0.2
        ports:
          - 9966:9966
    steps:
      - uses: actions/setup-java@de7274f081f381c8f8158605e0321c36c376e2e6 # v6.0.1
        with:
          distribution: temurin
          java-version: '21'

      - name: Get RESTest
        run: curl -fsSL https://github.com/isa-group/RESTest/releases/download/v2.5.0/restest-2.5.0.tgz | tar -xz

      - name: Wait for the API
        run: |
          for attempt in $(seq 60); do
            curl -sf http://localhost:9966/petclinic/api/pettypes > /dev/null && exit 0
            sleep 2
          done
          exit 1

      - name: Test the API
        run: restest-2.5.0/bin/restest run http://localhost:9966/petclinic/v3/api-docs --budget 2m

      - name: Keep the report
        if: always()
        uses: actions/upload-artifact@043fb46d1a93c77aae656e7c1c64a875d1fc6a0a # v7.0.1
        with:
          name: restest-report
          path: |
            restest-out/report.json
            restest-out/report.html
```

1. The service container gives the job its own data. RESTest can change or delete that data.
2. The job installs Java 21 and downloads the RESTest archive.
3. The readiness loop tries the pet types endpoint up to 60 times.
4. The test step gives RESTest two minutes. A nonzero exit code fails the step.
5. The upload step uses `if: always()` to collect any reports even after a failure.
   Download `restest-report` from the workflow run. Open the HTML page or read the JSON in a script.

The workflow pins each action to a commit. Tags can move.
When updating an action, check the tag against the commit and update the version comment too.

## Choosing what fails a build

- **Fail on warnings too.** Add `--set checks.failOnWarnings=true` to the test step.

  ```bash
  restest-2.5.0/bin/restest run http://localhost:9966/petclinic/v3/api-docs --budget 2m --set checks.failOnWarnings=true
  ```

  The command above can report errors too. To see warnings alone, try this separate exercise on a fresh clinic.

  ```bash
  restest run http://localhost:9966/petclinic/v3/api-docs --budget 30s \
      --set checks.internalServerError=false --set checks.otherServerError=false \
      --set checks.invalidDataAccepted=false --set checks.noReplyInTime=false \
      --set checks.failOnWarnings=true
  ```

  This example disables all four error checks. The warnings alone give exit code `1`.
  These counts come from one 30-second run and vary from run to run.

  ```
  604 warnings, on 35 operations, which fail the run, as checks.failOnWarnings asks:
    440 x Undeclared status code  (F920)
          declare the status code for the operation in the document, or stop the API answering it
    157 x Undeclared content type  (F921)
          declare the content type for that status code in the document, or have the API send the one declared
    7 x Reply off schema  (F200)
          the API and its document disagree about the reply's body: compare the places listed with the document, and fix whichever is wrong
  ```

- **Allow findings temporarily.** If the build must accept `1`, test for that code explicitly.

  ```bash
  restest-2.5.0/bin/restest run http://localhost:9966/petclinic/v3/api-docs --budget 2m || [ $? -eq 1 ]
  ```

  This also accepts new errors and any warnings that would fail the run.
  Other nonzero codes still fail the step.

[Next — Troubleshooting](10-troubleshooting.md)
