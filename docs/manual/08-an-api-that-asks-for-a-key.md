# An API that asks for a key

Supply an existing key or token with `--auth`.
Check the startup lines to see which operations will receive it.
RESTest cannot sign in, complete an OAuth flow or renew a token.

## What a run says before it starts

The clinic needs no key. The Swagger Petstore demonstration API declares one.

- Use only demonstration values on this shared server.
- Limit each run to 10 seconds.

```bash
restest run https://petstore3.swagger.io/api/v3/openapi.json \
    --url https://petstore3.swagger.io --budget 10s
```

```
RESTest testing Swagger Petstore - OpenAPI 3.0 at https://petstore3.swagger.io/api/v3

19 of 19 operations can be tested, seed -2597290240742393242, budget 10s
  2 of them ask for an API key that was not given (api_key, in the header api_key): --auth <key> gives it
  what it sends depends on the API's own replies, so the seed alone does not repeat this run; --store keeps what it sent
```

- Check the target. RESTest takes `/api/v3` from the document when `--url` supplies only the host and scheme.
- Find `api_key` in the startup message. Here the scheme and header have the same name.
- Two operations ask for that scheme, `getPetById` and `getInventory`.

## Handing it over

Try the demonstration key and compare the startup lines.

```bash
restest run https://petstore3.swagger.io/api/v3/openapi.json \
    --url https://petstore3.swagger.io --budget 10s --auth special-key
```

```
RESTest testing Swagger Petstore - OpenAPI 3.0 at https://petstore3.swagger.io/api/v3

19 of 19 operations can be tested, seed 5938395244660637024, budget 10s
  the key given with --auth goes with 3 of them, in the header api_key; what the run writes says REDACTED-AUTH in its place
  what it sends depends on the API's own replies, so the seed alone does not repeat this run; --store keeps what it sent
```

**Why three operations?** The document also gives `deletePet` a header parameter named `api_key`.
RESTest fills that matching input too.

Choose the form of [`--auth`](../command-line.md#handing-over-a-key-or-a-token) that fits your document.

| Situation | Option | Where the key goes |
|---|---|---|
| One API key scheme | `--auth special-key` | RESTest uses the scheme in the document |
| Several schemes | `--auth api_key=special-key` | RESTest uses the named scheme |
| Explicit header | `--auth header:X-API-Key=special-key` | Every request |
| Explicit query parameter | `--auth query:apiKey=special-key` | Every request |
| Session cookie | `--auth cookie:JSESSIONID=8F3A2C` | Every request |

Repeat `--auth` for several credentials.
For a bearer token, quote the entire argument to keep the space after `Bearer`.
This clinic example uses a placeholder.

```bash
restest run http://localhost:9966/petclinic/v3/api-docs --budget 30s \
    --auth 'header:Authorization=Bearer eyJhbGciOi...'
```

## When the API refuses the key

- For `401` replies during the [opening lap](01-what-restest-is-for.md#how-a-run-works), check the key, its location and its expiry.
- For exit code `5`, follow [the refusal example in chapter 10](10-troubleshooting.md#the-api-stopped-the-run-exit-code-5).
- For `403` or mixed replies, check permissions for each affected operation.
  These replies do not trigger the same stop.

## Keeping a key out of shell history

Use `RESTEST_AUTH` for one credential. Here is the syntax with a public demonstration value.

```bash
RESTEST_AUTH=special-key restest run https://petstore3.swagger.io/api/v3/openapi.json \
    --url https://petstore3.swagger.io --budget 10s
```

- For a real credential, have your secret manager supply the variable.
  Typing a literal assignment can still put the value in shell history.
- Limit the variable to the command that needs it. Later runs could send an exported key to another API.
- An explicit `--auth` takes precedence for the same place. RESTest ignores an empty variable.

## Reading output with a key

RESTest masks recognized credentials in console findings, reports, `curl` commands and stored exchanges.

1. Look for `REDACTED-AUTH` or a more specific label such as `REDACTED-AUTH.api_key`.
2. Check for values the API echoed in replies before sharing a report.
3. To retry a request, restore the credential in place of its label.

**Keep passwords out of URLs.** RESTest may expose passwords or keys when it prints the document URL, a declared server URL or a malformed address.
See [credential limits](../known-limitations.md#credentials) and [masking rules](../adr/0029-the-key-an-api-asks-for.md).

[Next — Exit codes and continuous integration](09-exit-codes-and-ci.md)
