# A first run

Start a local clinic, give RESTest the address of its OpenAPI document and check the results.

## A practice API

Use Spring PetClinic REST 4.0.2 for this exercise.
The clinic holds owners, pets, visits and vets in memory. You can discard the data after testing.

```bash
docker run -d --name petclinic -p 9966:9966 springcommunity/spring-petclinic-rest:4.0.2
```

Docker may warn about the `amd64` image on Apple silicon. Allow time for startup under emulation.

Check that the clinic can answer a request.

```bash
curl -s http://localhost:9966/petclinic/api/pettypes
```

```
[{"name":"bird","id":5},{"name":"cat","id":1},{"name":"dog","id":2},{"name":"hamster","id":6},{"name":"lizard","id":3},{"name":"snake","id":4}]
```

Wait for the list of pet types before continuing. Then check the beginning of the OpenAPI document.

```bash
curl -s http://localhost:9966/petclinic/v3/api-docs | head -c 300
```

Without Docker, use a test API you control. [Chapter 8](08-an-api-that-asks-for-a-key.md) uses a shared demonstration API.

## The first run

Give RESTest 30 seconds. It gets the API address from the document.

```bash
restest run http://localhost:9966/petclinic/v3/api-docs --budget 30s
```

If you run RESTest in Docker, follow [the address instructions in chapter 2](02-installing.md#with-docker).

### Check the target

Read the first lines before interpreting any findings.

```
RESTest testing REST Petclinic backend API documentation at http://localhost:9966/petclinic

43 of 43 operations can be tested, seed -8262865887456371519, budget 30s
  what it sends depends on the API's own replies, so the seed alone does not repeat this run; --store keeps what it sent
1 part(s) of the document could not be read:
  info: attribute info.license.extensions is unexpected

warning  Undeclared status code  (F920)
         redirectToSwagger - GET http://localhost:9966/petclinic/  ->  302
         the API answered 302, which the document does not declare for this operation; it declares 200
         curl -i -X GET 'http://localhost:9966/petclinic/' -H 'Accept: */*' -H 'User-Agent: RESTest/2.0'
```

1. Check the title and address. The clinic serves its operations under `/petclinic`.
2. Check eligibility. RESTest can try all 43 operations despite the issue with `info.license.extensions`.
3. For the seed line, see [chapter 5](05-plans.md).
4. Compare the first warning with the document. The clinic redirected the request with `302` where the document lists `200`.

### Find a failing request

Look for `error` in the output. Here the clinic answered `500` when RESTest supplied `true` as a visit identifier.

```
error    Internal server error  (F100)
         getVisit - GET http://localhost:9966/petclinic/api/visits/true  ->  500
         the API answered 500, so it fell over while handling this request
         curl -i -X GET 'http://localhost:9966/petclinic/api/visits/true' -H 'Accept: application/json' -H 'User-Agent: RESTest/2.0'
```

- Compare [errors and warnings](01-what-restest-is-for.md#what-it-finds) before deciding what to investigate.
- Use the `curl` command to try the request on the same test server.
- By default the console shows up to 50 findings, including at most 10 warnings.
  RESTest continues counting after it stops printing individual findings.

### Read the result

Check how many operations answered `500` and where RESTest wrote the reports.

```
... more faults are being found; every one of them is counted in the run's report and in the total below

7647 requests to 43 operations in 30.5s, 9% of it idle
  opening lap: 43 requests in 2.5s, 35 of 43 operations answered 2xx
  2734 2xx, 1029 3xx, 2748 4xx, 1136 5xx
  469 of them were pushing at the API with values nobody sensible would send, which accounts for some of the 2748 refusals above
  1196 of them changed one thing in a request the API had accepted
  357 of them were steps of 102 series about a thing the run created: readAfterDelete 91, safeGet 60, writeUnderDeleted 18, putTwice 99, deleteTwice 45, createTwice 44; 121 creation(s) meant to begin one were not accepted
  30 operation(s) answered 500, 30 answered some 5xx
1165 errors, on 30 operations:
  1136 x Internal server error  (F100)
        look in the API's log for what failed while it handled the request; the document is not what to fix
  29 x Invalid data accepted  (F206)
        make the API refuse what its document forbids; where the document forbids more than the API should, loosen the document instead
3052 warnings, on 37 operations, which do not fail the run (checks.failOnWarnings):
  2104 x Undeclared status code  (F920)
        declare the status code for the operation in the document, or stop the API answering it
  774 x Undeclared content type  (F921)
        declare the content type for that status code in the document, or have the API send the one declared
  174 x Reply off schema  (F200)
        the API and its document disagree about the reply's body: compare the places listed with the document, and fix whichever is wrong
report written to restest-out/report.json (1.5 MiB)
page written to restest-out/report.html (1.5 MiB)
the run itself was not kept; pass --store to keep every request and reply
```

- Here 30 operations answered `500`. Repeated failures on the same operation account for many of the 1,136 replies.
- The errors give this run [exit code `1`](09-exit-codes-and-ci.md).
- Open `restest-out/report.html` in a browser. Use `restest-out/report.json` for scripts.
- [Chapter 4](04-reading-what-a-run-says.md#the-summary) walks through the counts above.

## Running it again

**Give each run a separate directory** if you want to compare results.

```bash
restest run http://localhost:9966/petclinic/v3/api-docs --budget 30s --out runs/first
```

Reusing an output directory can remove the previous reports and stored run, even without `--store`.
See [the files RESTest replaces](../command-line.md#the-options-of-restest-run).

To restore the clinic data before another test, replace the container and wait for [the readiness check](#a-practice-api).

```bash
docker rm -f petclinic
docker run -d --name petclinic -p 9966:9966 springcommunity/spring-petclinic-rest:4.0.2
```

## Keeping exchanges

Add `--store` to inspect requests that produced no finding.

```bash
restest run http://localhost:9966/petclinic/v3/api-docs --budget 30s --store
```

- RESTest writes recorded exchanges to `restest-out/run.sqlite`.
- Lost requests and requests still pending at shutdown have no record.
- Disk use depends on the number and size of exchanges. Check the file size at the end of the run.

## Stopping a run early

Press **Ctrl-C** during testing. RESTest stops generating requests, allows time for outstanding replies and tries to write the reports.
Check the exit code immediately.

```bash
echo $?
```

```
130
```

A termination signal from `kill` or `docker stop` gives `143`.
See [Stopping a run](../command-line.md#stopping-a-run) for deadlines and incomplete files.

[Next — Reading what a run says](04-reading-what-a-run-says.md)
