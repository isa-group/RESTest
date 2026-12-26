# RESTest — rules for contributors and coding agents

Read by people and by coding agents alike, whichever tool they work with. It holds the facts and
rules that stay true whoever works on RESTest and however they work. How a change is proposed and
reviewed is in [`CONTRIBUTING.md`](CONTRIBUTING.md).

This file is also the contract between RESTest and any tool used to develop it: such a tool may rely
on the commands and the files named here, and on nothing else. Changing them is a change to RESTest,
made in a pull request ([ADR-0030](docs/adr/0030-the-process-lives-outside-the-repository.md)).

## What this project is

RESTest is a black-box testing tool for REST APIs. Input: an OpenAPI specification. Output: generated
and executed test cases, plus a report of the failures found. From version 2.0 on, RESTest is a
complete rewrite that shares no code with RESTest 1.x. Architecture and rationale: `docs/DESIGN.md`.
Decisions: `docs/adr/`.

**Design target:** an unknown API, no human configuration, a fixed time budget. An OpenAPI document
is enough: RESTest must work with it as its only input, and that is the first requirement.

**Better with generated inputs.** A frequent way to use RESTest is to have an AI — often the coding
agent of the person testing their API — write inputs such as dictionaries before a run, and then run
RESTest with them. RESTest never needs AI to work, and holds none (see the hard rules), but it is
designed so that such inputs make its results much better, and so that an agent can produce them
easily: they are plain files in formats the documentation describes, handed over on the command line.

**Releases** are tagged `vX.Y.Z` on `master`. Semantic versioning: a fix is a patch, an addition a
minor version. It covers what "What frozen means" in `docs/command-line.md` lists and Java 21
bytecode, not the Java code of the modules, which a release also publishes on Maven Central and any
version may change (ADR-0044).

## Language

English only — code, comments, tests, commits, branches, issues, pull requests, documentation.
No exceptions.

## Code and comments

- Read [`docs/code-conventions.md`](docs/code-conventions.md) before you write or change code or a
  comment.
- Its rules bind people and coding agents alike, in code, tests and POM files.
- [ADR-0048](docs/adr/0048-comment-policy.md) gives the reason for each rule on comments, and
  representative examples.
- [ADR-0049](docs/adr/0049-coding-conventions-and-automated-checks.md) gives the reason for each
  rule on code, and the checks of the build.

## Branches and pull requests

- All work targets `master`. RESTest 1.x, before the rewrite, is on the `v1.x` branch and its tags;
  how the rewrite was first built is kept at the tag `history/2.0-development`.
- One change = one branch = one pull request, squash-merged into `master`.
- Every pull request uses `.github/PULL_REQUEST_TEMPLATE.md` and fills in every section;
  `CONTRIBUTING.md` says what the sections that matter most must contain, and how a pull request is
  reviewed.

## The ten design principles

1. Zero configuration to start; full configuration available.
2. Never crash on a bad specification — skip the offending operation and report it.
3. Interpret, don't generate. Test cases are data. Emitting JUnit, REST-Assured, curl or overlay
   documents is a *report*, never the execution path.
4. One event stream, many listeners.
5. Narrow interfaces, discovered implementations, enforced module boundaries.
6. No global mutable state. Two runs must coexist in one JVM.
7. The request loop is never blocked by computation; idle time is measured and reported.
8. Open formats in, open formats out.
9. The tool runs standalone. Evaluation harnesses live in a repository of their own, not in this one.
10. Apache-2.0, semantic versioning, published on every tag.

## Hard rules

- **No AI model inside RESTest.** RESTest integrates no AI model and depends on no model library.
  AI is used outside it: before a run, to generate inputs such as dictionaries; after a run, to
  analyse what it produced, such as the likely cause of a fault. It reaches RESTest only through the
  files RESTest reads and writes. See ADR-0008.
- **No evaluation platform in this repository.** RESTest is evaluated on a public benchmark
  platform. The harness that runs its campaigns and the official package that lets the platform build
  and run RESTest live in repositories of their own, named in ADR-0011. Nothing here builds against
  them, depends on them or names the platform — in a file's contents or in its name — outside the
  documents `SourceTreeRulesTest` lists; that list is the authority.
- **No one's private development tooling in this repository.** The maintainers' plan of what comes
  next, their own way of working beyond what `CONTRIBUTING.md` asks of every contributor, and the
  agents, skills, hooks and reviews of the work they use belong outside RESTest, and nothing here
  names them, their repositories or a path on somebody's machine. What stays is what every
  contributor shares: the conventions in `CONTRIBUTING.md`, the evidence about the product that ADRs
  and pull requests carry, and two files that any user of one coding agent reads — `CLAUDE.md`, which
  only imports this file, and `.claude/settings.json`, which only forbids a few dangerous commands.
  The skill in `skills/restest/` is not tooling of that kind but part of the product: it ships with
  every release, for anyone's coding agent to use RESTest with, and no agent working on this
  repository reads it from there (ADR-0046). The decision records, and the links in them to where an
  old plan is kept, are history: they may say what was used then. The rule covers pull-request
  descriptions too, since a merge can carry them into `master`'s history. See ADR-0030.
- **Tuning numbers live in the settings, never in the campaign file, and every behaviour lever
  lands with a switch** (ADR-0025), so an experiment can turn it off without a code change. A
  constant that is a decision rather than a fact does not stay a constant when the code around it is
  touched.
- **Never weaken an architecture test, a coverage threshold or a mutation threshold to make a build
  pass.** If a rule is wrong, say so and propose changing it deliberately.
- **No code from RESTest 1.x is copied.** Ideas, the IDL grammar and the test corpus, yes. Source
  files, no. See ADR-0002.

## Technical baseline

- Every module compiles with `--release 21`, the CLI included. The build toolchain is JDK 25. CI
  tests 21, 25 and 26 on Linux, macOS and Windows.
- No preview features in any published API — in particular no Structured Concurrency and no Lazy
  Constants.
- Maven with the wrapper (`./mvnw`). Every production module has a `module-info.java`.
- OpenAPI scope: 2.0 (by conversion), 3.0.x and 3.1.x, via a single swagger-parser backend. Not 3.2
  (too recent, adopted by almost nothing yet) and not 4.x, which has no specification text.
- Stack: swagger-parser (behind our own interface), networknt json-schema-validator (confined to
  `restest-oracles` in production code), rgxgen (confined to `restest-gen`), picocli, OkHttp,
  virtual threads, SQLite, JUnit 6, AssertJ, Testcontainers, WireMock, ArchUnit, PIT, JaCoCo.

## Module boundaries

```
restest-core      domain model + interfaces. No network, no OpenAPI parser, no heavy dependencies:
                  the two third-party libraries it carries are the streaming JSON reader and writer
                  and the YAML reader, both behind `io.restest.core.json`.
restest-spec      the only module allowed to reference io.swagger.
restest-gen       generation phases, value providers, scheduler.
restest-exec      HTTP engine.
restest-store     interaction store.
restest-oracles   oracles and fault classification.
restest-report    event listeners producing output.
restest-cli       command line. The only module allowed to terminate the process.
```

Dependencies point inwards, towards `restest-core`. Architecture tests enforce this. A module for the
language of dependencies between parameters, IDL, joins them with the first code that reads it; the
architecture rules already have a place for it.

A ninth module, `restest-arch-tests`, holds those tests. It has no `src/main`, depends on all eight
at test scope and is never published — ArchUnit reads bytecode, so the rules can only run somewhere
that sees every module at once. See `docs/ci.md`.

## Commands

```bash
./mvnw verify                      # build and test everything
./mvnw -q verify -pl restest-core -am   # one module, built with the modules it needs
                                   # without -am, Maven tests it against old snapshots in ~/.m2
./mvnw -q verify -pl restest-arch-tests -am -Dtest='io.restest.arch.**' -Dsurefire.failIfNoSpecifiedTests=false -Djacoco.skip=true
                                   # the architecture and documentation rules alone, with no
                                   # coverage check, which would read the data an earlier build left
./mvnw validate                    # the checks of the coding conventions alone, with their warnings
./mvnw verify -Pit                 # everything, container tests included (needs Docker)
./mvnw verify -Psmoke              # just the smoke run against two containerised APIs (needs Docker)
./restest run <spec> --url <base> --budget 30s   # the tool itself, from this checkout
./restest version                  # which RESTest and which Java
./mvnw -Pmutation verify --fail-at-end   # the mutation score of every gated module, against its threshold
./mvnw install -DskipTests -pl <module> -am \
    -Dmaven.repo.local=target/mutation-repository -Dmaven.repo.local.tail="$HOME/.m2/repository" \
  && ./mvnw -Pmutation verify -pl <module> -DskipPitest=false \
    -Dmaven.repo.local=target/mutation-repository -Dmaven.repo.local.tail="$HOME/.m2/repository"
                                   # the score of one module, excluded ones included, in a repository
                                   # of its own; ./mvnw clean removes it, and the second step alone
                                   # would then score against the snapshots in ~/.m2 (docs/ci.md)
dist/assemble.sh target/dist --archives          # a release's archives, from a built checkout
./mvnw -q --batch-mode package -Pcentral -DskipTests -pl restest-cli -am && dist/central.sh target/central
                                   # what a release uploads to Maven Central, and its check
docker build --tag restest . && docker run --rm restest version   # the container image (needs Docker)
```

## Where things are

| What | Where |
|---|---|
| What the tool does, installing it, a first run | `README.md` |
| The manual, read from beginning to end | `docs/manual/` |
| One page per subject: command line, report, faults, plan, dictionaries, settings, switches | `docs/README.md` and the pages it lists |
| The command line and its exit codes, which a build checks against the tool | `docs/command-line.md` |
| What the tool does not do yet | `docs/known-limitations.md` |
| The JSON Schemas of a dictionary and a plan, which a test holds to RESTest's reader | `schemas/`, `docs/schemas.md` |
| The skill that teaches a coding agent to use RESTest, which a test holds to the tool, and the page for coding agents that ends with it | `skills/restest/SKILL.md`, `docs/for-coding-agents.md` |
| Architecture, glossary, quality gates, extension points | `docs/DESIGN.md` |
| The rules for code, and for comments in code, tests and POM files, each with a number such as C4 | `docs/code-conventions.md` |
| The configuration of Checkstyle and of CPD, which hold some of those rules in the build, and the temporary exceptions of tests, which only shrink | `config/checkstyle/`, `config/cpd/`, the root `pom.xml` |
| Why the tool is shaped as it is, one decision per file | `docs/adr/` |
| Continuous integration and how to reproduce it | `docs/ci.md` |
| How a release is made and what it carries: the image, the archives and their launchers, the Homebrew formula, the modules on Maven Central, and the jbang catalog | `docs/ci.md`, `docs/adr/0032-how-a-release-is-published.md`, `docs/adr/0040-homebrew.md`, `docs/adr/0044-maven-central.md`, `docs/adr/0045-jbang.md`, `Dockerfile`, `dist/` |
| The documentation as a website, for the latest release, and the shape of `docs/` it reads, which a test holds | `isa-group/restest-site`, `docs/adr/0047-the-documentation-site.md`, `.github/workflows/documentation-site.yml`, `DocumentationSiteTest` in `restest-arch-tests`; the run its first page shows, `docs/manual/images/clinic-run/`, held by `DocumentedRunTest` |
| How a change is proposed and reviewed | `CONTRIBUTING.md` and `.github/PULL_REQUEST_TEMPLATE.md` |
| The documents the evaluation platform may be named in | `BENCHMARK_MAY_BE_NAMED_IN` in `restest-arch-tests/src/test/java/io/restest/arch/SourceTreeRulesTest.java` |

## Working style

- Prefer the smallest change that makes a change demonstrable end to end.
- Write the test first when the behaviour is specified; write it alongside when exploring.
- When a design question has more than one defensible answer, write an ADR rather than deciding
  silently in the code.
- Say what a change must do as numbered acceptance criteria, one line each: what a person can see,
  then the test that checks it. They go in the pull request's "Evidence".
- A choice that could have gone the other way gets one sentence with its reason, in the pull
  request's "What changed in the code".
- If a change turns out to be bigger than it looked, split it and say so — do not deliver half of it
  silently.
