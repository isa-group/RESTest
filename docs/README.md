# RESTest documentation

One page per subject. The [README](../README.md) at the root of the repository installs the tool and
makes a first run, and [the manual](manual/README.md) is read from beginning to end. These pages are
what to look things up in afterwards.

## Reference

| Page | What it covers |
|---|---|
| [The command line](command-line.md) | Every command, every option of a run, the environment variables, how to stop a run, and the number a run ends with |
| [What a run leaves behind](report.md) | Every line a run prints, every key of `report.json`, the page `report.html`, and the stored run `--store` keeps |
| [The faults RESTest reports](faults.md) | The kinds of fault a run reports, which are errors and which warnings, what each means, and how they are counted |
| [The plan file](campaign-format.md) | Strategies, value sources and operation filters for `--campaign` |
| [The dictionary format](dictionary-format.md) | Values for parameters and bodies with `--dictionary` |
| [The JSON Schemas](schemas.md) | How to validate a dictionary or plan and what RESTest checks separately |
| [The settings](settings.md) | Every setting, its default and the four places a value can be given, in priority order |
| [The switches](switches.md) | How to compare runs with and without an idea, with files for each comparison |
| [RESTest and coding agents](for-coding-agents.md) | What to tell a coding agent so that it tests an API with RESTest, what it then does, and the skill that teaches it |
| [Known limitations](known-limitations.md) | What RESTest does not do yet, or does in a way that may surprise you, and what to do about it |

## Building RESTest

| Page | What it covers |
|---|---|
| [The rules](../AGENTS.md) | The design principles, the hard rules, the commands and where everything is; read by people and coding agents alike |
| [Coding conventions](code-conventions.md) | Rules for code and comments: names, sizes and simple mistakes of the code, and when to write a comment, where, in what form and how long |
| [Design](DESIGN.md) | What the tool is, how it is put together, the rules the build enforces, and a glossary |
| [Continuous integration](ci.md) | What every pull request is checked for, how to run the same checks locally, and how a release is made |
| [Decision records](adr/README.md) | Why the tool is shaped the way it is, one decision per file |
| [Contributing](../CONTRIBUTING.md) | How a change is proposed, built and reviewed |
