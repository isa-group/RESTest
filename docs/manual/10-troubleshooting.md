# Troubleshooting

Find the first line beginning with `restest:` and check the [exit code](09-exit-codes-and-ci.md#the-numbers).
If testing started, compare the address after `RESTest testing` with the server you meant to test.

## RESTest does not start

| What you see | Likely cause | What to do |
|---|---|---|
| Archive launcher, `127` and a message about Java | `JAVA_HOME` or `PATH` points to missing or old Java | Check [Java 21 or later](02-installing.md#with-java) or use [Homebrew](02-installing.md#with-homebrew) |
| `[jbang]` messages and no new report | jbang failed before RESTest started | Match the message and code to [all four jbang failures](02-installing.md#with-jbang) |
| `RESTest has not been built in this checkout yet`, `127` | The checkout lacks a build of the current version | Run [the source build](02-installing.md#from-the-source) again, especially after updating |
| `Unrecognized option: --enable-native-access=ALL-UNNAMED` or `UnsupportedClassVersionError` | The checkout script found an older Java on `PATH` | Check `java -version` in the same terminal. Put Java 21 or later first |
| Windows cannot run `./restest` | The checkout script needs a shell | Use Git Bash or the archive command `bin\restest.cmd` |
| Docker cannot reach the local API | The address depends on the network the container uses | Follow [chapter 2](02-installing.md#with-docker), including the loopback case on Linux |
| Docker cannot find a file or you cannot find the report | The container lacks access to the folder | Check the [working directory and mount](02-installing.md#with-docker) |

## The run refuses to begin: exit code `2`

Fix the option or input RESTest names. It sends no test requests with a rejected plan or settings file.

| What you see | Likely cause | What to do |
|---|---|---|
| Unknown option or invalid value | A spelling or format error | Check `restest help run` |
| RESTest rejects a plan | Unknown field or invalid shares | Check [the plan](05-plans.md#changing-a-plan) and the totals |
| RESTest rejects settings | Unknown name, invalid type or conflicting limits | Use `restest run --settings settings.yaml --print-settings` |
| RESTest cannot place a key from `--auth` | The scheme name or location does not match | Choose the right [form of `--auth`](08-an-api-that-asks-for-a-key.md#handing-it-over) |

If RESTest cannot place a key from `RESTEST_AUTH`, it warns and continues without that key.
A build can still pass. Check the [startup lines](08-an-api-that-asks-for-a-key.md#what-a-run-says-before-it-starts).

A [dictionary problem](06-dictionaries.md#checking-that-it-was-read) can leave a run testing without the values you intended.

## Nothing was tested: exit code `3`

Start with the document. For example, a stopped clinic cannot serve its own OpenAPI document.

```
restest: the document describes no operation that could be tested
1 part(s) of the document could not be read:
  location: nothing could be read from 'http://localhost:9966/petclinic/v3/api-docs'
```

| What you see | Likely cause | What to do |
|---|---|---|
| `nothing could be read from` | Wrong path or server still starting | Check the file or try the URL with `curl`. Wait for [clinic readiness](03-a-first-run.md#a-practice-api) |
| No testable operation after reading the document | RESTest cannot build the required requests | Read the reasons under the message. Check for unsupported inputs such as a required file upload |
| No usable server address | The document gives only a path such as `/api/v3` | Supply `--url http://localhost:8080` to keep that path |
| RESTest refuses `--url` | The URL includes a query or credentials | Remove them and supply credentials with [`--auth`](08-an-api-that-asks-for-a-key.md) |
| `nothing can be written to` | RESTest cannot write to the output directory | Choose a writable directory with `--out` |
| The budget ran out before the first request | Reading the document took too much time | Increase `--budget` |
| No request got an answer | Wrong address or unavailable service | Check the printed target, port and protocol |
| An open connection never got a reply | A service may be waiting for a dependency | Look for [`F312`](../faults.md#f312-no-reply-in-time). Check server logs and [timeouts](07-settings.md#waiting-for-a-reply-and-keeping-its-body) |

For example, RESTest omits credentials in this diagnostic.

```
restest: the address given with --url carries a user name or a password before its host, which is not repeated here. Give the address without them, such as http://localhost:8080/api/v3, and a key the API asks for with --auth
```

**Keep passwords out of URLs.** RESTest may expose passwords or keys when it prints the document URL, a declared server URL or a [malformed address](../known-limitations.md#credentials).

## The API stopped the run: exit code `5`

Check the final diagnostic for missing or refused credentials.
Here a local stand-in answers `401` throughout the [opening lap](01-what-restest-is-for.md#how-a-run-works).

```
19 requests to 19 operations in 1.2s, 98% of it idle, stopped: the API answered 401 to every request of the opening lap
  opening lap: 19 requests in 53ms, 0 of 19 operations answered 2xx
  19 4xx
no faults found
restest: the API answered 401 to each of the 19 requests of the opening lap, so the run stopped sending after 1.2s of its 30s budget (schedule.stopWhenTheOpeningLapIsRefused). It was handed no key, and the document asks for a token for petstore_auth (oauth2): --auth 'header:Authorization=Bearer <token>' gives one you already have; and an API key (api_key, in the header api_key): --auth <key> gives it. RESTest does not yet sign in by itself to get a token.
```

1. If RESTest had no key, use the [credential instructions](08-an-api-that-asks-for-a-key.md) in the diagnostic.
2. If RESTest sent a key, check its location, value and expiry.
   Inspect `verdict` and [`unauthorized.keysHeld`](../report.md#unauthorized) in `report.json`.
3. If testing continued, check for a different status such as `403` or an unanswered request.
   Either can prevent this stop.

If access becomes available only after a delay, you can disable the stop.

```bash
restest run openapi.yaml --set schedule.stopWhenTheOpeningLapIsRefused=false
```

### Trying the refusal locally

Save the following as `Refuse.java`. Start it with `java Refuse.java` in a separate terminal using a JDK 21 or later.

```java
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;

/** Answers 401 to every request, as an API does to a caller with no key it will take. */
public class Refuse {
    public static void main(String[] args) throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress(8401), 0);
        server.createContext("/", exchange -> {
            exchange.sendResponseHeaders(401, -1);
            exchange.close();
        });
        server.start();
        System.out.println("answering 401 to every request at http://localhost:8401");
    }
}
```

Use the pet store document with the local server. Stop the stand-in with Ctrl-C when you finish.

```bash
restest run https://petstore3.swagger.io/api/v3/openapi.json --url http://localhost:8401 --budget 30s
```

## The API refuses requests or slows down

Compare the status counts with the requests in the report.
The [summary](04-reading-what-a-run-says.md#the-summary) counts deliberate changes and unusual values separately.

| What you see | Possible cause | What to do |
|---|---|---|
| Many `401` or `403` replies | Missing key or insufficient permissions | Check the credential locations at startup and the access each operation requires |
| Many `404` replies | Wrong base path or missing resources | Compare a printed `curl` address with a working request. Check [`--url`](../command-line.md#base-address) |
| Many `400` replies | Invalid input | Inspect refusal bodies below. Supply [known values](06-dictionaries.md) |
| `F920` on refusals | The document leaves out a status such as `400` | Declare the status or an appropriate `default`. Check [status matching](../faults.md#f920-undeclared-status-code) |
| `F921` | The API sends `application/problem+json` where the document lists `application/json` | Compare the content type with the [declaration](../faults.md#f921-undeclared-content-type) |
| `503`, timeouts or connection errors under load | Too many requests or a slow dependency | Check logs and reduce [concurrency or rate](07-settings.md#limiting-concurrency-and-rate) |
| Data changed after a run | The plan allowed writes | Restore the test data and [restrict methods](05-plans.md#changing-nothing-on-the-api) |
| The same command gives different results | The data or earlier replies changed | See [Repeating a run](05-plans.md#repeating-a-run) |

For repeated `404` replies, check the base path. For example, `--url http://localhost:9966` keeps the clinic path `/petclinic`.
Adding `/other` after the port replaces that path.

### Reading refusals

A documented `400` can leave no finding. Use [`--store`](03-a-first-run.md#keeping-exchanges) to inspect recorded exchanges.

```bash
sqlite3 restest-out/run.sqlite "SELECT operation, json_extract(document, '$.outcome.body.text') FROM interaction WHERE status_code = 400 LIMIT 5"
```

Read the first five matching bodies for missing or invalid values.
Before [disabling a check](../faults.md#switching-a-check-off), remember that the switch applies to every operation.

## The API asks the run to wait

Look for `waiting as the API asked` and `told to wait` in the summary.
A `429` or a `503` with a readable `Retry-After` can trigger a pause.

### Trying a wait locally

Save this program as `Limit.java` and start it with `java Limit.java` in a separate terminal.
It allows up to 20 requests per clock second. On excess traffic it asks for one second of quiet.

```java
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.util.concurrent.Executors;

/** Lets 20 requests a second through and asks for a second's quiet after that. */
public class Limit {
    private static long second, inThisSecond, quietUntil;

    public static void main(String[] args) throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress(8429), 0);
        server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        server.createContext("/", exchange -> {
            long now = System.currentTimeMillis();
            boolean let;
            synchronized (Limit.class) {
                if (now / 1000 != second) {
                    second = now / 1000;
                    inThisSecond = 0;
                }
                let = now >= quietUntil && ++inThisSecond <= 20;
                if (!let && now >= quietUntil) {
                    quietUntil = now + 1000;
                }
            }
            if (let) {
                byte[] body = "[]".getBytes();
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, body.length);
                exchange.getResponseBody().write(body);
            } else {
                exchange.getResponseHeaders().add("Retry-After", "1");
                exchange.sendResponseHeaders(429, -1);
            }
            exchange.close();
        });
        server.start();
        System.out.println("letting 20 requests a second through at http://localhost:8429");
    }
}
```

Run against the stand-in, then stop it with Ctrl-C.

```bash
restest run https://petstore3.swagger.io/api/v3/openapi.json --url http://localhost:8429 --budget 20s
```

```
541 requests to 19 operations in 20.0s, 99% of it idle (91% waiting as the API asked)
  opening lap: 19 requests in 181ms, 19 of 19 operations answered 2xx
  381 2xx, 148 4xx, 12 no reply
  46 of them were pushing at the API with values nobody sensible would send, which accounts for some of the 148 refusals above
  86 of them changed one thing in a request the API had accepted
  38 of them were steps of 23 series about a thing the run created: createTwice 30, putTwice 2, deleteTwice 3, readAfterDelete 2, safeGet 1; 8 creation(s) meant to begin one were not accepted
  told to wait: the whole API 19 times, 18.1s in all; addPet 8 times, 7.1s in all, 0 turns skipped; findPetsByStatus 7 times, 6.1s in all, 0 turns skipped; findPetsByTags 7 times, 7.0s in all, 0 turns skipped; and 16 more; the run's report names every one
```

- Here RESTest spent 91% of the elapsed time idle at the request of the API.
- `no reply` can include queued requests that never went out before time ran out.
- Check [`toldToWait`](../report.md#toldtowait) for each operation and pauses across the API.
  The [`schedule.*` settings](../settings.md#schedule) control waits when the API gives no usable duration.
- The [fault checks](../faults.md) still apply. An undeclared `429` can produce `F920` and a `503` can produce `F121`.

To compare behavior without pauses on a test server you control, disable waiting.

```bash
restest run openapi.yaml --set schedule.waitWhenToldTo=false
```

## RESTest itself went wrong: exit code `4`

Treat the results as incomplete. RESTest may have lost requests, omitted exchange details or failed internally.

Include these items when reporting the problem.

- Lines beginning with `restest:` and the stack trace
- Both lines from `restest version`
- The command with credentials removed

## No report was written

| What you see | Possible cause | What to do |
|---|---|---|
| No new files | Startup failed or testing stopped while RESTest read the document | Check the diagnostic and file dates before using an older report |
| JSON without HTML | `report.html` was off or writing failed | Check settings and the final lines |
| `130` or `143` | An interruption limited writing time | Check [Stopping a run](../command-line.md#stopping-a-run) for missing files and SQLite side files |
| `137` | Forced termination, possibly a container memory limit | Check system logs. RESTest may have had no time to finish writing |

[Next — Glossary](11-glossary.md)
