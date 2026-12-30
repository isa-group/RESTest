# The JSON Schemas of a dictionary and a plan

Use a draft-07 validator to check a [dictionary](dictionary-format.md) or [plan](campaign-format.md) before running RESTest.
The schemas describe allowed fields, types and values. RESTest checks files itself even without a schema.

[Settings](settings.md) have no schema. RESTest checks both how you write a value and how it relates to other settings.

- You can write a numeric setting as a number or as text.
- You can write the same duration as `2m` or `PT2M`.
- RESTest checks that each connection, read or write timeout fits within `callTimeout`.

Run `restest run --settings settings.yaml --print-settings` to check the file.
RESTest exits with `0` on success or `2` on error.

## Where they are

Use the schemas for your version. Releases include them from 2.2.0 onwards.
Replace `<version>` with the release number.

| Where | Dictionary | Plan |
|---|---|---|
| On the web, for the version you run | `https://raw.githubusercontent.com/isa-group/RESTest/v<version>/schemas/dictionary.schema.json` | `https://raw.githubusercontent.com/isa-group/RESTest/v<version>/schemas/campaign.schema.json` |
| In a checkout of the repository | `schemas/dictionary.schema.json` | `schemas/campaign.schema.json` |
| Release archive | `restest-<version>/schemas/dictionary.schema.json` | `restest-<version>/schemas/campaign.schema.json` |
| In the container image | `/opt/restest/schemas/dictionary.schema.json` | `/opt/restest/schemas/campaign.schema.json` |
| Installed with Homebrew | `$(brew --prefix restest)/libexec/schemas/dictionary.schema.json` | `$(brew --prefix restest)/libexec/schemas/campaign.schema.json` |
| Run with jbang | Use the web address | Use the web address |

To extract the dictionary schema from the container image, run

```bash
docker run --rm --entrypoint cat ghcr.io/isa-group/restest:<version> /opt/restest/schemas/dictionary.schema.json > dictionary.schema.json
```

## In an editor

Save this shorter [clinic dictionary](manual/06-dictionaries.md#a-dictionary-for-the-clinic) as `clinic-small.yaml`.
The YAML language server uses the first comment for checks and completion.
RESTest ignores that comment.

```yaml
# yaml-language-server: $schema=https://raw.githubusercontent.com/isa-group/RESTest/v<version>/schemas/dictionary.schema.json
version: 1
name: clinic
keyedBy: operationAndParameter
values:
  listOwners:
    lastName: [Franklin, Davis]
```

[Start the clinic](manual/03-a-first-run.md#a-practice-api) to try the dictionary.

```bash
restest run http://localhost:9966/petclinic/v3/api-docs --budget 30s --dictionary clinic-small.yaml
```

For JSON, associate the schema in the editor settings. RESTest rejects a `$schema` field inside the file.

## With a validator

Save the two schemas in a `schemas` directory using the [file names above](#where-they-are).
Run [check-jsonschema](https://github.com/python-jsonschema/check-jsonschema).
These commands produced the output below with version **0.40.0**.

```bash
uvx check-jsonschema --schemafile schemas/dictionary.schema.json clinic-small.yaml
```

```
ok -- validation done
```

Replace the list with `lastName: Franklin` and repeat the command.

```
Schema validation errors were encountered.
  clinic-small.yaml::$.values.listOwners.lastName: 'Franklin' is not of type 'array'
```

Print and validate the default plan. It gives the same success message.

```bash
restest run --print-campaign > printed-plan.yaml
uvx check-jsonschema --schemafile schemas/campaign.schema.json printed-plan.yaml
```

In the `fuzzing` strategy, replace `- source: random` with `- source: exmaple` and repeat the validation.

```
Schema validation errors were encountered.
  printed-plan.yaml::$.strategies[3].sources[0]: {'source': 'exmaple'} is not valid under any of the given schemas
  Underlying errors caused this.

  Best Match:
    $.strategies[3].sources[0]: Additional properties are not allowed ('source' was unexpected)
  Best Deep Match:
    $.strategies[3].sources[0].source: 'exmaple' is not one of ['example', 'random', 'observed', 'dictionaries', 'default', 'enum']

  3 other errors were produced. Use '--verbose' to see all errors.
```

Read **Best Deep Match** for the misspelt source.
The validator also tries the other two forms of an entry, `dictionary` and `weighted`.

## For a language model

- Outlines is a library that guides model output with a schema.
  It can accept numbers outside the bounds, such as a share of 0 or a weight of 101.
- Strict modes of hosted model services refuse both schemas because operation and dictionary names vary.
  Supply the schema as instructions and validate the file separately.

See [ADR-0035](adr/0035-json-schemas-of-the-dictionary-and-the-plan.md) for the checks and versions.

## What a schema cannot say

| Case | What RESTest does |
|---|---|
| Strategy shares or weights within one group do not total 100 | Rejects the plan |
| A weighted group has fewer than two sources, including an empty group | Rejects the plan |
| Duplicate strategy names, blank names or an empty dictionary name in a group | Rejects the file |
| A dictionary uses the reserved name `fuzzing` or a plan requests that dictionary | Rejects the file |
| A key occurs twice in one mapping | Rejects the duplicate while reading the file. A schema cannot detect duplicate keys |
| Unknown operation in a dictionary or under `only` | Warns and continues |
| Named dictionary missing from the run | Warns and continues |
| A mixed-case method under `methods`, such as `Get` | Accepts it. The schema requires all capitals or all lower case |

The schema catches unknown fields, missing required fields, unsupported versions and unknown source words.
For operation and parameter names, check [dictionary warnings](dictionary-format.md#what-a-run-says-about-your-file).

## When a validator reads YAML differently

RESTest recognises [JSON scalar values](dictionary-format.md#the-values).
A YAML 1.2 core reader can interpret the following text differently.

| Text in RESTest | YAML core interpretation |
|---|---|
| `~`, `Null`, `NULL` | Null |
| `True`, `TRUE`, `False`, `FALSE` | Boolean |
| `0x1`, `0o7` | Integer |
| `.inf`, `.nan` | Numbers outside JSON |

Such a validator can accept `version: 0x1` and reject `name: True`.
RESTest does the reverse. Write `version: 1` and quote text like `"True"` for agreement.
