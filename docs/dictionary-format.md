# The dictionary format

Pass `--dictionary` to supply values for specific places in a request.
Save this file as `clinic.yaml` in a built checkout for the [clinic](manual/03-a-first-run.md).

```yaml
version: 1
name: clinic
keyedBy: operationAndParameter
values:
  listOwners:
    lastName: [Franklin, Davis]
  "GET /owners/{ownerId}":
    ownerId: [1, 2, 3]
  addOwner:
    body.city: [Madison, Seville]
    body.telephone: ["6085551023"]
```

```bash
spec=restest-spec/src/test/resources/specifications/restleague-2027/pet-clinic/openapi.yaml
./restest run "$spec" --url http://localhost:9966/petclinic/api --dictionary clinic.yaml
```

Repeat `--dictionary` for more files or directories.
RESTest reads `.yaml`, `.yml` and `.json` files in each directory in name order.

## The file

Write one dictionary per file in YAML or JSON.
RESTest rejects unknown members, duplicate keys and unsupported versions.

| Field | What to write |
|---|---|
| `version` | `1` for this format |
| `name` | The name the plan uses and the report shows. RESTest reserves `fuzzing` |
| `description` | Optional text for readers |
| `keyedBy` | `operationAndParameter` |
| `values` | Operations, each with a list per place in the request |

## Where a value goes

Nest each list under its operation and the place it fills.
To share surnames, write `lastName: &surnames [Franklin, Davis]` under `listOwners` and `body.lastName: *surnames` under `addOwner`.

### Naming an operation

Use the declared `operationId` such as `getOwner`, or the method and path such as `GET /owners/{ownerId}`.
Write the method in capitals, one space and the exact path including braces.
Quotes around this YAML key are optional.

| Empty entry | Meaning |
|---|---|
| `values:` or an operation with only a comment | No places to fill |
| `ownerId: []` | No values |
| `ownerId: [null]` | One null value |
| `ownerId:` | RESTest refuses the file because the list is missing |

### Naming a place in the request

| Key | Place |
|---|---|
| `ownerId` | A parameter in the path, query, headers or cookies |
| `tags[]` | Each element of a list parameter |
| `filter.city` | A property of an object parameter |
| `body` | The entire body |
| `body.city` | A top-level property |
| `body.owner.email` | A nested property |
| `body.tags[].label` | The label of each list element |
| `body[]` | Each element when the body itself is a list |

RESTest draws for each element independently.
If two parameters share a name, the same list applies to both. Supply values that suit both or omit the entry.

## The values

Use any JSON value, including objects and lists.
RESTest chooses randomly among usable values. It skips empty path values and header values with line breaks.

- In YAML, RESTest recognises JSON numbers, `true`, `false` and `null`. It preserves numeric precision.
- Words such as `NO`, `off` and dates remain text.
- Quote numeric strings such as telephone numbers. See [YAML differences](schemas.md#when-a-validator-reads-yaml-differently) for validators.

### A body piece by piece, or a body whole

Prefer individual properties so RESTest can vary the rest of the body.
Use a whole body for dependent fields, a known payload or a non-object body.
Save this alternative as `bodies.yaml`.

```yaml
version: 1
name: bodies
keyedBy: operationAndParameter
values:
  addOwner:
    body:
      - firstName: George
        lastName: Franklin
        address: 110 W. Liberty St.
        city: Madison
        telephone: "6085551023"
```

**A whole body takes precedence.** RESTest sends it intact when it draws it.
A whole body in a dictionary or a whole sample in the document can leave property entries unused.

## Which lists get used for what

The [plan](campaign-format.md#sources) decides which lists each strategy asks.
A dictionary supplies values without predicting whether the API will accept the request.

| Goal | Choice in the plan |
|---|---|
| Use all files | `source: dictionaries` tries them in command-line order |
| Choose one file | `dictionary: clinic` selects by name. Several strategies can name it |
| Prefer your values | Place `source: dictionaries` after `enum` and before the weighted group |
| Use replies or test unusual inputs | See [observed values](campaign-format.md#what-observed-can-reuse) and [strategy kinds](campaign-format.md#strategies) |

In the default nominal group, dictionaries together weigh 40 out of 100 when all five sources answer.
[Weights](campaign-format.md#choosing-instead-of-ordering) apply only among answers.
A usable `enum` takes precedence. RESTest ignores an enumeration with no sendable value, such as only empty strings in a path.

## What a run says about your file

Check startup messages before comparing runs. RESTest groups unused entries by reason for each file.

| Reason | What to check |
|---|---|
| Unknown operation | Check the spelling and current `operationId` |
| Unreadable operation | Look for it among operations RESTest cannot test |
| Unknown parameter or property | Check the path and the `body.` prefix |
| Closed list | Remove the entry for an `enum` |
| `readOnly` property | Omit fields only the API sends |
| Whole body in a dictionary | Choose either the body or its pieces |
| Whole sample in the document | Check whether the document supplies the complete body |
| Body on `GET` or `HEAD` | RESTest omits optional bodies and skips operations requiring one |

RESTest also reports empty dictionaries and unknown operations with no entries.
If you name an operation both ways in one file, RESTest warns and keeps the `operationId` entries.

An unreadable file, missing path or directory without dictionaries leaves the run without those values.
RESTest reports the problem at startup, at the end of the summary and in `report.json`.
Check `dictionaries.read` and `dictionaries.refused`. Reading a file alone does not guarantee a strategy drew from it.

## Writing one of these from a specification

1. Copy the method and path unless you know the `operationId`.
2. Prefix body properties with `body.` and use `[]` for list elements.
3. Skip closed lists and `readOnly` properties.
4. Choose individual places or a whole body for each operation.
5. Repeat shared lists under each operation that needs them.
6. [Validate the shape](schemas.md#with-a-validator), then run briefly against a test server you control to check names and places.
