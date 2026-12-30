# Dictionaries

Give RESTest a dictionary when requests need values you already know.
For example, a search can accept any surname but find owners only for names the clinic holds.

## When to supply values

1. Check for repeated `4xx` replies or successful searches with empty results.
2. Inspect a [stored exchange](04-reading-what-a-run-says.md#asking-the-stored-run) to see which value RESTest sent.
3. Choose values you can verify against your test data, such as existing identifiers, surnames or product codes.

RESTest can invent a number within a range or reuse an identifier from a reply.
Neither guarantees a match for the data you want to test.

## A dictionary for the clinic

Save this file as `clinic.yaml`. Use surnames for searches. Add telephone numbers for requests that create or update an owner.

```yaml
version: 1
name: clinic
description: Owners the clinic knows, and telephone numbers it accepts.
keyedBy: operationAndParameter
values:
  listOwners:
    lastName: [Franklin, Davis, Rodriquez, McTavish, Coleman]
  addOwner:
    body.lastName: [Franklin, Davis, Rodriquez, McTavish, Coleman]
    body.telephone: ["6085551023", "6085551749", "6085553198"]
  updateOwner:
    body.lastName: [Franklin, Davis, Rodriquez, McTavish, Coleman]
    body.telephone: ["6085551023", "6085551749", "6085553198"]
```

Run against a [fresh clinic](03-a-first-run.md#running-it-again).

```bash
restest run http://localhost:9966/petclinic/v3/api-docs --budget 30s --dictionary clinic.yaml
```

Repeat `--dictionary` for more files or directories.
For a directory, RESTest reads `.yaml`, `.yml` and `.json` files in name order.

## The parts of the file

| Field | What to put there |
|---|---|
| `version` | `1` for this format |
| `name` | The dictionary name the report shows. The plan can select it with `dictionary: clinic` |
| `description` | An optional note for readers |
| `keyedBy` | `operationAndParameter` |
| `values` | One entry per operation, with lists for each place in the request |

Follow one surname through the file.

- `listOwners` takes `lastName` in the query.
- `addOwner` and `updateOwner` take `body.lastName` in the request body.
- Each entry applies only to its own operation and place. Repeat the list under all three.
- Quote the telephone numbers to keep them as strings of digits.

See [where a value goes](../dictionary-format.md#where-a-value-goes) for nested properties, lists and whole bodies.

## How often RESTest uses the list

A dictionary adds a choice. The plan decides when RESTest uses it.

- The built-in nominal strategy tries a usable `enum` first.
- When all five sources in the weighted group answer, dictionaries together have weight 40 in 100.
  If fewer sources answer, RESTest draws among those answers.
- To prefer your lists, put `source: dictionaries` after `enum` and before the weighted group.
  To choose one list by name, use `dictionary: clinic`.

See [which lists get used](../dictionary-format.md#which-lists-get-used-for-what) before changing the plan.

## Checking that it was read

Check the first lines of the run and then ask the report.

```bash
jq '.dictionaries' restest-out/report.json
```

```
{
  "read": [
    {
      "name": "fuzzing",
      "from": "the list of values to push with that is built into RESTest"
    },
    {
      "name": "clinic",
      "from": "clinic.yaml"
    }
  ],
  "refused": []
}
```

| What you see | What to check |
|---|---|
| `clinic` under `read` | RESTest loaded the file. Check the strategy and value origins to see what it used |
| A file under `refused` | RESTest continued without it. Check the path, format and summary |
| A warning about unused entries | Check spelling, operation names, property paths and closed lists |

## Writing one from the document

1. Follow the [steps for using a specification](../dictionary-format.md#writing-one-of-these-from-a-specification) to choose entries.
2. Check the structure with the [JSON Schema](../schemas.md). You can also use it to constrain a language model writing the file.
3. Run a short test to catch names or places the schema cannot check against the API.

[Next — Settings](07-settings.md)
