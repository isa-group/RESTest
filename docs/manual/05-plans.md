# Plans

Use a plan to choose operations and decide how RESTest builds requests.
Start with the built-in plan and edit only what you need.
[The plan file](../campaign-format.md) describes the format.

The options `--campaign` and `--print-campaign` keep the [older name for a plan](../adr/0052-one-word-for-each-concept.md).
The filename `campaign-format.md` does too.

## The plan RESTest carries

Print the whole file, including the comments.

```bash
restest run --print-campaign
```

To see just the strategy names and shares, filter the output.

```bash
restest run --print-campaign | grep -E 'name:|share:'
```

```
  - name: nominal
    share: 45
  - name: sequences
    share: 15
  - name: mutation
    share: 30
  - name: fuzzing
    share: 10
```

| Field | How to read it |
|---|---|
| `name` | A unique label for the report. The built-in plan names each strategy after its kind |
| `kind` | How RESTest builds a request |
| `share` | The chance in 100 of choosing this strategy on a new draw |
| `sources` | Where to look for each value |

Compare the four kinds with the [examples in chapter 1](01-what-restest-is-for.md#how-a-run-works).
A `mutation` needs an accepted request to change. A `sequences` draw needs a suitable creation to start a series.

### Where a value comes from

Read the sources from top to bottom. RESTest takes the first answer.

1. The built-in `nominal`, `sequences` and `mutation` strategies start with `enum`.
   If the document lists permitted values, RESTest tries that list first.
2. Next comes a `weighted` group. RESTest asks each member and draws among the answers in proportion to their weights.
3. For `fuzzing`, RESTest tries its built-in list of unusual values before asking `random` to fill gaps.

| Source in the built-in group | What it offers |
|---|---|
| `example` | A sample from the document |
| `random` | A value RESTest invents to fit the declared shape |
| `observed` | A value from earlier replies or accepted inputs |
| `dictionaries` | Values from the files you supply |
| `default` | The default in the document |

For instance, an owner identifier from a reply can help RESTest read that owner later.
See [what RESTest can reuse](../campaign-format.md#what-observed-can-reuse).

## Changing a plan

Save the plan as `plan.yaml`. Edit the file between these two commands.

```bash
restest run --print-campaign > plan.yaml
restest run http://localhost:9966/petclinic/v3/api-docs --budget 30s --campaign plan.yaml
```

- Check the file in your editor with the [JSON Schema](../schemas.md#in-an-editor).
- Read the startup messages for unknown operations or missing dictionaries.
- If RESTest rejects the plan, fix the reported problem before testing.
  RESTest stops to avoid dropping restrictions on operations.

### Changing nothing on the API

To try only methods HTTP defines as safe, add this block at the end of the file.

```yaml
operations:
  methods: [GET, HEAD, OPTIONS, TRACE]
```

- This excludes searches that use `POST`.
- **Keep using a disposable API.** The filter cannot prevent a server from changing data on `GET`.

### Only some operations

Use `only` to select by `operationId` or by method and exact path.

```yaml
operations:
  only: [listOwners, getOwner, "GET /api/pettypes"]
```

To combine filters, put `methods` and `only` in the same `operations` block.
Each operation must match both [filters](../campaign-format.md#which-operations-a-run-may-touch).

### Pushing harder, or not at all

- To double the chance of a `fuzzing` draw, raise its share to 20 and reduce `nominal` to 35.
- To remove `fuzzing` draws, delete that strategy and raise `nominal` to 55 in the original plan.
- Keep the shares at 100 in total. Mutations can still use individual values from the `fuzzing` list.

## Repeating a run

The **seed** is the number RESTest uses for random choices.
Copy it from the start of the run and pass it back with `--seed`.

1. Restore the API to the same starting state. For the clinic, [replace the container](03-a-first-run.md#running-it-again).
2. Keep the document, plan, settings, dictionaries and budget the same.
3. Give each run its own `--out` directory. Use `--store` to inspect [recorded exchanges](04-reading-what-a-run-says.md#asking-the-stored-run).

The same seed alone cannot reproduce choices that depend on replies.

| Dependency | How a reply can change the next request |
|---|---|
| `observed` | Supplies an identifier |
| Mutations | RESTest needs a request the API accepted |
| Series | A failed creation can prevent later steps |
| `schedule.waitWhenToldTo` | A pause can skip a turn |

To repeat random choices, use the [plan and settings that remove all four dependencies](../switches.md#getting-the-seed-back).
A time limit can still change how many requests RESTest sends.

Use [settings](07-settings.md) for tool limits such as concurrency and timeouts.

[Next — Dictionaries](06-dictionaries.md)
