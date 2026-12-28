# Continuous integration

What runs, how to reproduce it locally, how to add a rule, and how a release is made. The decisions
behind it are in ADR-0003 (Java versions), ADR-0004 (module boundaries), ADR-0032 (releases),
ADR-0040 (Homebrew), ADR-0044 (Maven Central), ADR-0045 (jbang), ADR-0047 (the documentation
site) and ADR-0050 (thresholds of coverage and mutation).

Five workflows. `ci.yml` builds and tests every change; `release.yml` makes a release from a version
tag, uploading RESTest's modules to Maven Central with it, and rehearses it on a pull request that
touches how RESTest is packaged ([Releases](#releases)); `homebrew.yml` writes the Homebrew formula
into its tap once a release is published ([Homebrew](#homebrew)), `jbang.yml` the release's version
into RESTest's jbang catalog ([jbang](#jbang)), and `documentation-site.yml` the release's tag into
the documentation site ([The documentation site](#the-documentation-site)). `ci.yml`'s triggers are
pull requests against `master`, pushes to it, and manual dispatch. A push to a `feat/*` branch with
no open pull request runs nothing, which is deliberate: a branch under active development would
otherwise spend nine runners per commit.

## The matrix

`.github/workflows/ci.yml` has four jobs; the fourth gives the [mutation score](#mutation-score).
The first builds nine rows: `ubuntu-latest`,
`macos-latest` and `windows-latest` × Java 21, 25 and 26. Every row runs the same command over the
whole reactor:

```bash
./mvnw --batch-mode --no-transfer-progress verify
```

Each row then reads the log of that command, and fails a module with production code that JaCoCo
did not check ([Coverage](#coverage)). On a pull request, the `ubuntu-latest` / Java 25 row first
checks that the temporary exceptions of tests only shrink
([Temporary exceptions of tests](#temporary-exceptions-of-tests)).

Three operating systems because path handling, line endings and file locking differ, and RESTest
reads and writes files on all of them. Three Java versions because 21 is the bytecode target we
promise library consumers, 25 is the long-term-support release the build toolchain uses, and 26 is
the current release — the one that tells us about a breakage before a user hits it.

`fail-fast` is off: one red row must not hide the state of the other eight.

The workflow sets `shell: bash` for every step. Windows runners default to PowerShell, which cannot
execute `mvnw` at all — it is a POSIX shell script with no extension, so `CreateProcess` rejects it.
Git Bash is on every runner image, so one default makes the same command work everywhere.
`.gitattributes` keeps `mvnw` checked out with LF endings, because a CRLF copy fails later and less
legibly, with `bad interpreter: /bin/sh^M`.

Every module targets Java 21, the CLI included, so every row builds and tests everything. There is
no toolchain configuration and no row that builds a different subset from the others. ADR-0003's
amendment explains why that beats the alternatives.

### The smoke job

The second job runs the tool itself — `restest run` — against two open-source APIs
in containers, runs it inside a plain Java 21 runtime — once as it is, and once with an API
key in its environment — and then checks that the launcher of the checkout starts and answers with
RESTest's own exit codes:

```bash
./mvnw --batch-mode --no-transfer-progress verify -Psmoke
.github/scripts/check-restest.sh "$(dist/version.sh)" --checkout ./restest
```

`check-restest.sh` is the one check every way of starting RESTest passes: the checkout's launcher
here, the image in the job below, a release's archives and image in [`release.yml`](#releases). Its
header lists what it checks.

It is its own job rather than a tenth row of the matrix, for two reasons. It needs a Linux container
runtime, which only the `ubuntu-latest` runners have — the macOS images ship no container runtime at
all and the Windows ones run Windows containers — so nine rows would mean six permanent skips, and a
build full of routine skips is a build nobody reads. And whether the tool still works end to end is a
different question from whether it compiles everywhere, so the two get separate answers on the pull
request rather than sharing one green tick.

Asking for `-Psmoke` is asking for the containers: the profile sets `restest.smoke.required`, and
with that property set a machine with no container runtime **fails** rather than skipping. A gate
that reports success because it never ran is worse than no gate, because it looks like one.

The two images are pinned by content rather than by name (`webfuzzing/wfd-swagger-petstore` and
`webfuzzing/wfd-scout-api`, each by digest). Both are published for two kinds of processor, which
matters because continuous integration is `linux/amd64` and the maintainer's laptop is
`linux/arm64`; the other names those images are published under are built for one of the two only.
Pinning by digest also means the API under test is the same one next month, so a change in the
numbers is a change in RESTest.

Neither API is asked about a description kept in this repository. Each is asked for its own, over
HTTP, as it runs — so the description and the software can never drift apart, and the run exercises
reading a document from a web address, which nothing else does.

### The image job

The third job builds the container image from the checkout, as a release builds it, and checks it as
a release checks it:

```bash
docker build --provenance=false --tag restest:check .
.github/scripts/check-restest.sh "$(dist/version.sh)" --image restest:check
```

A job of its own beside the smoke job, rather than a step after it: the image compiles RESTest
itself, in its first stage, and needs nothing the smoke run built, so the two run at the same time.

## Gates

| Gate | Where it lives | What it fails on |
|---|---|---|
| Compilation and unit tests | every module, main and test code | code that does not compile, a test that fails, any warning javac gives, such as a raw type, a redundant cast or a public signature in an exported package showing a type of a module not required `transitive`; not a `requires` of a library whose jar holds no `module-info` |
| Coding conventions | Checkstyle with `config/checkstyle/checkstyle.xml`, on `src/main/java` of every module in the `validate` phase | a broken rule of the [coding conventions](code-conventions.md) that has a check: a name in the wrong form; a method over 80 counted lines or 7 parameters, or with a cyclomatic complexity over 15; a file over 1,000 lines; a line over 120 columns, `package` and `import` lines aside; a simple mistake such as an unused import, a missing brace or trailing whitespace; a type without Javadoc, or a Javadoc on a private declaration or out of place; a `TODO`. Not one of the two exceptions [ADR-0049](adr/0049-coding-conventions-and-automated-checks.md) keeps. A name of more than four words only warns |
| Coding conventions in tests | Checkstyle with `config/checkstyle/checkstyle-tests.xml`, on `src/test/java` of every module in the `validate` phase | the same as in production code, except the rules of Javadoc, and also: a test method not in `snake_case`, or with a cyclomatic complexity over 5; a `/* */` comment; a `@DisplayName`. A test method carries `@Test`, `@ParameterizedTest`, `@RepeatedTest`, `@TestFactory` or `@TestTemplate`; only a `@ParameterizedTest` has no limit of parameters, and the name of a test method never warns. Not a finding that a temporary exception of its module names ([C15](code-conventions.md#c15-where-the-checks-run-and-exceptions)) |
| Copies of code | CPD, configured in the root `pom.xml`, in the `validate` phase of every module, on `src/main/java` and `src/test/java` together | a copy of 100 tokens or more, naming its places, between files that no line of `config/cpd/copies-in-tests.txt` names. Not a second copy between files a line names: `TemporaryExceptionsTest` catches it |
| The checks of tests themselves | `TestCheckRulesTest` | the checks of tests missing a planted finding, reporting it on another line or with another rule, or reporting a planted look-alike; a check of `checkstyle.xml` that `checkstyle-tests.xml` keeps with other settings |
| Temporary exceptions of tests | `TemporaryExceptionsTest` | a list that differs from the findings and copies of today, counted with repeats: a second finding or copy that a line already names, a line whose finding or copy is gone, a list with no line, or a list for no module. Not a line added with its finding |
| Temporary exceptions only shrink | `check-exceptions-only-shrink.sh`, on each pull request, on the `ubuntu-latest` / Java 25 row before the build, against the first parent of the merge commit | a line of a list that the base of the pull request does not have as many times: a temporary exception added, or put in place of another. Not a change to the configuration of the checks: review holds it |
| Java 21 bytecode | `PublishedBytecodeTest` | a class file compiled for a later release; a published jar that does not say which version of RESTest it is |
| Module boundaries | `ProductionArchitectureTest` | a dependency pointing outwards; a class in no module; a cycle between packages, in any module; `io.swagger` outside `restest-spec`; the HTTP client outside `restest-exec`; the schema validator outside `restest-oracles`; the JSON library outside `restest-core`; the YAML reader outside `restest-core` and `restest-spec`; the regular-expression builder outside `restest-gen`; the command-line framework outside `restest-cli`; the database driver outside `restest-store`; process termination outside `restest-cli` (`System.exit`, `Runtime.exit`/`halt`, this JVM's `ProcessHandle.destroy`, whether called or referenced); the environment or the system properties read outside `restest-cli`; a random generator asked for by name; a reassignable static field; a network dependency in `restest-core` |
| The published JSON Schemas | `PublishedSchemasTest` | a schema and RESTest's reader disagreeing about a file: a whole example in `README.md` or `docs/`, the plan RESTest carries, or a file with one thing broken; a member or a word one allows and the other does not; a keyword the engines that hold a language model to a schema do not all accept; an `$id` that does not name the version being prepared |
| The rules themselves | `ArchitectureRulesSelfTest`, and for the rules that read files the self-tests in `SourceTreeRulesTest` and `ThresholdRulesTest` | a rule that no longer reports the violation it exists to report, or that reports something it should permit |
| The harness's reach | `HarnessCoverageTest` | a module whose compiled classes the rules cannot see, so no rule constrains them |
| Source-tree invariants | `SourceTreeRulesTest` | a module without `module-info.java`; a benchmark-platform reference in any file of this repository, or in the name of one, outside the documents the rule names; one of those no longer needing to be named there; an action pinned to a tag, a SHA with no version comment, or no pins found at all |
| Threshold policy | `ThresholdRulesTest`, under [ADR-0050](adr/0050-coverage-and-mutation-thresholds.md) | a `pitest-maven` or `jacoco-maven-plugin` block in a module POM; a `mutation.threshold`, `coverage.line.threshold` or `coverage.branch.threshold` in a module POM that is not a whole number from 1 up to the parent POM's, that one excluded, such as `0.88`; one of the three missing from the parent POM, or not a whole number from 1 to 100 there; a property whose name starts with `jacoco.` in a module POM, such as `jacoco.skip`; a module with production code setting `skipPitest` outside the modules excluded for cost, or one of those no longer setting it; `skipPitest` written otherwise than exactly `<skipPitest>true</skipPitest>`, the one form the mutation job matches; `skipPitest` or a threshold set in a profile. Not a property PIT reads by its own name, such as `excludedClasses` or `mutators`, in a module POM: review holds it |
| Coverage | JaCoCo, configured in the root `pom.xml` | a module with production code covering less than its threshold of lines or of branches: 90% and 85%, or the exception its POM sets, as [Coverage](#coverage) lists |
| Coverage checked | `check-coverage-checked.sh`, after the build on every row of the `build` job; its cases in `CoverageCheckedTest` | a module with production code without `All coverage checks have been met.` in the log of `verify`, whatever the cause: tests that left no execution data, as after a surefire `argLine` without `@{argLine}`, `skipTests` or a surefire `<skip>` in its POM, or `-Dmaven.test.skip.exec=true`; `jacoco.skip`; a check told not to fail the build; or no check at all. Not `restest-arch-tests`, which has no production code |
| Mutation score | PIT, in the required job "Mutation score" | `restest-core`, `restest-spec`, `restest-store`, `restest-report` or `restest-oracles` scoring below its threshold, in CI and whenever it is run with `-Pmutation`; a gated module PIT wrote no report for |
| What Maven Central gets | `dist/central.sh`, on the `ubuntu-latest` / Java 25 row and in `release.yml`; its refusal of control characters, in `CentralLayoutTest` | a module's Javadoc or sources that do not build, a broken `{@link}` or bad HTML in a Javadoc comment among them, though a missing comment is not reported; a file Central asks for missing, or a POM without a name; a list of the libraries Maven resolved for a module holding a control character, such as the colour codes Maven writes into it when it runs in a terminal without `--batch-mode`; a module whose POM would name a library at another version than `restest-cli` runs with; a program depending on `restest-cli` getting any jar but those the release archive carries |
| End-to-end smoke run | `SmokeRunTest`, in the `smoke` job | the command failing against two real containerised APIs, or answering 2, 3 or 4 rather than "ran, and here is what I found". Runs only where a container runtime exists, and fails rather than skips when it was asked for |
| How RESTest starts | `check-restest.sh`, in the `smoke` and `image` jobs, in `release.yml` and, through `check-homebrew.sh`, in `homebrew.yml` | the image, a launcher or Homebrew's command failing to start, saying the wrong version, or answering with a number other than RESTest's own: `2` for a wrong option, `3` when nothing answers, `127` from a launcher or the image when there is no Java it can use — and anything but `0` from Homebrew's command, which brings its Java — and `143` when `docker stop` ends a run in the image; the image, or a release's folder, without the JSON Schemas of a dictionary and a plan, without the skill for coding agents, or without `THIRD-PARTY.txt`; Homebrew's formula failing `brew style` or, once a release is published, `brew audit --strict --online`, failing to install or its own test, or installing anything but the archive as it is |
| Documentation held to the tool | `DocumentedCommandLineTest`, `DocumentedSettingsTest`, `DocumentedSwitchesTest`, `DocumentedReportTest`, `DocumentedSkillTest`, `DocumentedLinksTest`, `DocumentationSiteTest`, `DocumentedRunTest` | a reference page that disagrees with the tool: the command line, its options and exit codes against the help; the settings template against `--print-settings`; a switch, a file of settings or a plan on the switches page the tool does not have or does not accept; a key of `report.json`, a kind of fault, its title, severity or advice, or a reason a reply was not checked, against what a run writes and the code; the skill for coding agents giving a command, an option, a setting, an exit code or a key of `report.json` RESTest does not have, or finding a run's summary by a line a run does not print, with a heading agents cannot read, a link into the repository, or a copy at the end of `docs/for-coding-agents.md` that differs from it; a README that asks a coding agent in other words than that page; a relative link that leads nowhere, or to a page's own title; a page the documentation's website could not build: the manual's index without its numbered list of chapters, a chapter missing from it or one not starting with its link, a section of `docs/README.md` without a table of pages, a page that is no entry of either index, a page with no title, or with front matter; the run the manual pictures, and the website's first page shows, made by a snapshot build, cut short, given another time than the default minute, given a plan, settings or values, without one of its six pictures, or by a version chapter 4 does not name |
| Runs on a plain runtime | `StockJreRunTest`, in the `smoke` job | the tool reaching for a part of Java that a runtime carrying only the compulsory modules does not have, which stops it before its first request; a seed meaning a different run there than it does here; and a key left in `RESTEST_AUTH` failing to reach an API that refuses every request without it, or being written into any file the run leaves behind — the one place the variable is read from a real environment rather than handed to the command by a test. Pinned to Java 21, the oldest release supported and one of the two where the generators RESTest once named are optional; the gate refuses to run on an image where they are not |

### Temporary exceptions of tests

The checks of tests and CPD found errors and copies in the tests of 26 December 2026. A temporary
exception names each, one line in a list, so the build passes with them; they only shrink.
[C15](code-conventions.md#c15-where-the-checks-run-and-exceptions) gives the rule, and
[ADR-0049](adr/0049-coding-conventions-and-automated-checks.md) the reasons and what counts as the
same exception.

| Place | Catches | Misses |
|---|---|---|
| `./mvnw validate`, in every module | a finding whose identity the list of its module does not name; a copy between files no line names | a second finding of an identity already named; a second copy between the same files |
| `./mvnw verify`, `TemporaryExceptionsTest` | lists that differ from the findings and copies of today, counted with repeats | a line added with its finding |
| CI, on each pull request | a line the base of the pull request does not have as many times | nothing in the lists; a change to the configuration of the checks |

None catches a new finding with the identity of one fixed in the same pull request, such as a line
of 188 columns fixed and another of 188 added in the same file, nor a finding or copy with a
temporary exception that gets worse and keeps its identity, such as a longer file or method, a
higher complexity or a longer copy. Reviewers check for both.

### Compiler warnings

`javac` compiles the main and test code of every module with `-Xlint:all,-requires-automatic` and
`-Werror`, set once in the configuration of `maven-compiler-plugin` in the root `pom.xml`. The one
category left out warns about requiring a library whose jar holds no `module-info`, which only the
library can change. Each row of the matrix compiles with its own `javac`, so a warning that only a
newer one gives fails only the rows of that Java version.

A warning that cannot be fixed is silenced on the narrowest declaration, by a `@SuppressWarnings`
that names its category, with a comment above it that gives the reason
([C10](code-conventions.md#c10-form-limitations-and-what-is-not-allowed)).

### Coverage

JaCoCo's agent is attached to every module's test run, and `report` runs at `verify`. A module only
produces `target/site/jacoco/` once it has tests: with no tests there is no execution data, so the
report goal skips and says so. `restest-core` has both, so an HTML report is written
under its `target/site/jacoco/` on every build.

The ubuntu / 25 row uploads whatever exists as the `jacoco-report` artifact, with
`if-no-files-found: warn`. Warn rather than ignore on purpose: a silent green upload of nothing
would hide both an empty build and a real break later.

**Every module with production code is held** to a share of its lines and of its branches covered.
The `check` goal of JaCoCo does it at `verify`, configured once in the root `pom.xml`. The
thresholds follow the policy of [ADR-0050](adr/0050-coverage-and-mutation-thresholds.md), which
gives the measures behind each:

| Module | Lines | Branches |
|---|---|---|
| `restest-spec` | 88 | 77 |
| `restest-store` | 84 | 85, the global |
| the other six | 90, the global | 85, the global |

- **The globals** are two properties of the root `pom.xml`, in percent: `coverage.line.threshold`,
  90, and `coverage.branch.threshold`, 85.
- **A module under a global plus two points** sets the same property in its POM: its exact measure
  minus two, rounded down. Spec measured 90.61% of lines and 79.67% of branches, store 86.81% of
  lines.
- **The two points** absorb a difference of a few lines or branches between rows of the matrix.
  They do not rule out a failure. No threshold is lowered to make a build pass.
- **JaCoCo compares** the exact covered ratio with its minimum. Its message names the module and the
  counter that failed.
- **JaCoCo skips** a module with no classes, such as `restest-arch-tests`, and a module whose tests
  left no execution data. It says so in the log, and the build passes.
- `ThresholdRulesTest` holds the POMs to this layout, as the gates table says.

**CI fails a module JaCoCo did not check.** After `verify`, every row of the `build` job runs
`.github/scripts/check-coverage-checked.sh` on the log of the build:

- **A module passes** when its check of JaCoCo wrote `All coverage checks have been met.`
- **Otherwise the step fails**, with one line per module that says what JaCoCo did instead. It
  quotes the line of JaCoCo when JaCoCo wrote one:

  ```
  restest-store: production code, and JaCoCo did not check its coverage. JaCoCo said: Skipping JaCoCo execution due to missing execution data file:.../restest-store/target/jacoco.exec
  ```

- **It reads what JaCoCo did**, not the settings, so it also catches a cause nobody listed. Four
  causes, each reproduced on `restest-store`, leave a module without execution data:
  - a surefire `argLine` without `@{argLine}`, where JaCoCo puts its agent;
  - `skipTests` in the properties of a module POM;
  - `<skip>true</skip>` in the surefire block of a module POM;
  - `-Dmaven.test.skip.exec=true` on the command line, which activates neither the profile of
    `-DskipTests` nor that of `-Dmaven.test.skip`.

  It also reports `jacoco.skip`, a check told not to fail the build, and a module with no check at
  all.
- **The modules** are found as the mutation job finds them: each `<module>` of the root `pom.xml`,
  comments left out, with `src/main/java`. The log names each by its `artifactId`. The step fails
  when it finds none.
- **The log must come from a build on one thread**, as CI builds. With `-T`, the sections of two
  modules interleave, and a line is read under the wrong module.
- `CoverageCheckedTest` runs the script on lines of real builds, on Linux and macOS.

The gate is off when tests are: `-DskipTests` and `-Dmaven.test.skip` each activate a profile that
turns coverage off, because "nothing was covered" is not news when nothing was run. Continuous
integration never skips tests. The check of the log is a step of CI, not of the build, so these
builds still pass.

A `verify` that runs only some tests, with `-Dtest`, can fail the check: JaCoCo measures each
module by those tests alone, or by the data an earlier build left. For such a run, use
`./mvnw test -Dtest=...`, or add `-Djacoco.haltOnFailure=false`.

### Mutation score

Coverage counts the lines and branches the tests execute. Mutation testing counts how many small
changes to the code make a test fail: PIT changes a module's code one mutant at a time - a
comparison flipped, a call removed - and runs the tests that cover it. The score is the share of
mutants killed. A line can be covered by tests that would pass with it changed; its mutant survives.

Five modules are gated, each against its own threshold, under the policy of
[ADR-0050](adr/0050-coverage-and-mutation-thresholds.md), which gives the measures behind each:

| Module | Threshold |
|---|---|
| `restest-core` | 82 |
| `restest-spec` | 77 |
| `restest-store` | 69 |
| `restest-report` | 85, the global |
| `restest-oracles` | 85, the global |

The global, 85, is `mutation.threshold` in the root `pom.xml`, which configures PIT once; a module
POM overrides the property, and declares no `pitest-maven` block.
`restest-gen`, `restest-exec` and `restest-cli` set `skipPitest` for the cost of their run, each
with its reason and the condition that brings it in; `restest-arch-tests` has no production code,
and PIT leaves it out by itself. `ThresholdRulesTest` holds the POMs to this layout, as the gates
table says. Review holds each number to the two-point rule, checks that none goes down, and checks
any property PIT reads by its own name in a module POM, such as `excludedClasses` or `mutators`,
and that the POM of each module excluded for cost gives its reason and the condition that ends the
exclusion.

PIT computes `killed × 100 / total`, rounds it half up to two decimals, `thresholdPrecision`, and
passes when the result is at least the threshold. JaCoCo compares the exact ratio with its minimum.

**In CI**, one job of `ci.yml`, "Mutation score", beside the build rows, runs the profile over the
reactor:

```bash
./mvnw --batch-mode --no-transfer-progress -Pmutation verify --fail-at-end
```

Each gated module is scored once. `--fail-at-end` goes on with every module a failure does not
affect; a failure in core skips the modules built on it within the run, and the run after the fix
scores them.

The job then checks that every gated module left its `target/pit-reports/index.html`, which catches
a module PIT skipped through a property of its own, such as `skipTests`. It reads the gated modules
as `ThresholdRulesTest` does: every module the root `pom.xml` declares, comments left out, that has
`src/main/java` and whose POM, comments left out, does not hold `<skipPitest>true</skipPitest>`. It
fails when it finds none. `ThresholdRulesTest` refuses `skipPitest` written any other way: Maven
also reads ` true `, `TRUE`, a value split over lines or a CDATA section as a skip, which this match
would miss. The job uploads the reports as `pit-reports`, also when a score fails.

The job keeps a Maven cache of its own, apart from the build rows', keyed on the POMs and the
wrapper's properties, with the latest earlier cache restored when the key is new. It holds what the
job resolved, PIT and the plugins included, and no RESTest artifact, since the job installs nothing.
The job saves its cache only when it passes and the key was not already there. So the first run on
`master` after a change of the POMs fills it, and a failure there on a download from Maven Central
is fixed by running the job again.

"Mutation score" is the required check of `master`. A pull request whose CI ran before it became
required needs a new push or an update of its branch; a revert of this gate needs the check removed
from the protection first.

The job takes at most 15 minutes, with 10 as the target. It took 11 min 39 s with its cache missing,
and 12 min 58 s and 13 min 8 s with it present: within the limit, over the target.
Its `timeout-minutes` of 20 is a separate number: it frees a run that hangs, and lets a run slightly
over the limit end, so that it can be measured. The job gives PIT 4 threads, the 4 vCPU of a
runner, which sit on 2 physical cores.

**On a laptop**, the `mutation` profile of the root `pom.xml` binds PIT to `verify` in every gated
module; `./mvnw verify` alone runs no PIT. The profile switches off JaCoCo, and surefire's own run
of the tests, since PIT runs them. PIT reads `skipTests`, so `-DskipTests` would score nothing:

```bash
./mvnw -Pmutation verify --fail-at-end              # every gated module
./mvnw -Pmutation verify --fail-at-end -Dpit.threads=12   # with more threads than a runner has
```

One module, excluded ones included, in one command against a local repository of its own, so that
nothing is written to `~/.m2/repository`:

```bash
./mvnw install -DskipTests -pl <module> -am \
    -Dmaven.repo.local=target/mutation-repository -Dmaven.repo.local.tail="$HOME/.m2/repository" \
  && ./mvnw -Pmutation verify -pl <module> -DskipPitest=false \
    -Dmaven.repo.local=target/mutation-repository -Dmaven.repo.local.tail="$HOME/.m2/repository"
```

- `-DskipPitest=false` scores a module excluded for cost. Gen is held to its 81; exec and cli to the
  global 85, which exec fails today, at 194 of 241, 80.50%, with its score in the log and in its
  report.
- `./mvnw clean` at the root removes `target/mutation-repository`. The second step alone would then
  use whatever RESTest of that version `~/.m2/repository` holds, so the two always run as one
  command.
- `./mvnw -Pmutation verify -pl <module> -am -DskipPitest=false` is shorter, but scores every module
  upstream too, gated or excluded. For cli that includes exec, where the build stops today.

The reports are in each module's `target/pit-reports/index.html`.

Of the mutants of oracles, seven survive. Four are equivalent: each replaces with `null` a value
returned inside `Optional.map`, in the rules for a status code and a content type the document does
not declare, and `Optional` turns that `null` into the same empty result. The other three are named
here rather than called equivalent, which they are not quite. All three are a `<` moved to a `<=`
inside the schema oracle: how many pointers it will follow before deciding a document points at
itself, where a character stops being one it can write into a web address unchanged, and whether a
media type carries a semicolon at all. Both sides of each behave the same way for every document
anyone would write, and separating them would mean a test built around the exact number, which
would assert the number rather than the behaviour.

### What Maven Central would get

The `ubuntu-latest` / Java 25 row runs, after the build, what a release uploads to Maven Central
([ADR-0044](adr/0044-maven-central.md)), short of signing and uploading it:

```bash
./mvnw --batch-mode --no-transfer-progress -Dmaven.test.skip=true -Pcentral package -pl restest-cli -am
dist/central.sh target/central
```

The `central` profile, in the root `pom.xml`, adds each module's sources and Javadoc, its POM
flattened, and the list of libraries Maven resolved for it; `dist/central.sh` lays them out as
Central takes them and checks them, as the Gates table says. It takes about fifteen seconds. On
every pull request, rather than in `release.yml`'s rehearsal alone, because a Javadoc an ordinary
change breaks, or a library that moves to another version in the tree, would otherwise first be met
at a tag, which never moves. When it refuses for a library, the fix is a version pinned in the root
POM's `dependencyManagement`, as Guava, commons-codec and JetBrains annotations are, so that every
module and the archive agree again.

### Why the rules are tested

A rule with no subjects passes whether it is correct or broken, which is the failure mode ADR-0004
was written to prevent. While the production modules held nothing but `module-info.java`, that was
the state of every rule here, and three things guard against it.

First, no check reports a pass over an empty set. `ProductionArchitectureTest`, the bytecode scan
and the harness-coverage comparison each skipped, **with the reason recorded against the skipped
test** in the surefire XML rather than only in a source comment, so the emptiness was on the face of
the build rather than hidden behind it. Since the domain model arrived those three read real
classes, the skips are gone, and what stood in their place is now an assertion: an empty scan means
the reactor was not built, and says so. `./mvnw verify` says:

```
[INFO] Tests run: 15, Failures: 0, Errors: 0, Skipped: 0
```

Second, `ArchitectureRulesSelfTest` proves the rules independently of whether production code
exists. Every rule is pointed at `io.restest.arch.fixtures.mirror`, a miniature of the modules'
layout whose classes break the rules on purpose, and asserted to fail *and name the offender*. Where
a rule permits something — `restest-cli` may call `System.exit`, and reaping a child process is not
terminating our own — that is asserted too, so each rule stays a boundary rather than becoming a
blanket ban.

Third, `HarnessCoverageTest` checks that the rules can see what they claim to govern. They read the
module jars off the test classpath, and nothing else verified that list was complete: trim classes
out of a jar and that module leaves every rule silently and permanently, with the build still green.
The test compares how many classes each module compiled into `target/classes` against how many the
rules actually imported. Counts, not presence — "at least one class arrived" would pass a module
that compiled five hundred and shipped one.

`allowEmptyShould(true)` remains on the individual production checks, for a reason that
outlasts the first weeks: the modules fill in at different times, so a rule scoped to one of them — the parser
confinement rule, while `restest-core` held classes and `restest-spec` did not yet —
legitimately had an empty subject set for a while. What it must not excuse is every rule being empty
at once, and that cannot happen quietly: the inward-dependency and no-network rules both
have subjects, and `HarnessCoverageTest` fails if a module ever leaves the import.

### One rule narrowed, on evidence

`noStaticMutableState` ignores *synthetic* fields. A `switch` over an enum declared in
another class file makes the compiler generate a lookup table nobody wrote, and the two compilers
this repository meets disagree about it. Both were checked on the same source:

| Compiler | What it emits | Final? |
|---|---|---|
| `javac 25 --release 21` | `static final int[] $SwitchMap$…` on a synthetic nested class | yes |
| Eclipse (JDT) | `private static volatile int[] $SWITCH_TABLE$…` on the enclosing class | **no** |

The build of record is Maven with `javac`, and it is green either way. The Eclipse compiler is not
hypothetical here: an IDE with the Java extension open on this repository writes its own class files
into the same `target/classes` the rules read, and that is exactly how the rule came to fire on
`io.restest.core.model.ParameterStyle` — naming a field that is in no source file and that no run
can reach.

Nothing is given up by the exclusion: `synthetic` is a modifier only a compiler can set, so every
static field written in Java source is still subject to the rule, and `GenWithStaticMutableState`
proves it still catches one. Be precise about what guards it, though: `GenSwitchingOverAnEnum` fails
without the exclusion **under a compiler that emits the non-final form**. On CI, which is `javac`
throughout, that assertion is trivially satisfied and guards nothing — the self-test says so in its
own failure message rather than implying a protection the nine CI rows do not provide.

## Reproducing a row locally

Any row, given that JDK:

```bash
JAVA_HOME=/path/to/jdk-21 ./mvnw --batch-mode verify
```

On macOS, `/usr/libexec/java_home -V` lists what is installed and `/usr/libexec/java_home -v 21`
prints the path. A row and the step after it, which fails a module JaCoCo did not check:

- `clean` removes the execution data of an earlier build, as a runner starts with none. Without
  it, JaCoCo may check old data and the step may pass wrongly.
- The script runs only when Maven succeeds, as in CI. The subshell keeps `pipefail` out of the
  shell it is typed in.

```bash
log=$(mktemp)
(set -o pipefail && ./mvnw --batch-mode clean verify | tee "$log" &&
  .github/scripts/check-coverage-checked.sh "$log")
```

Just the rules — the architecture and documentation tests, after building what
they read, with no coverage check, which would read the data an earlier build left:

```bash
./mvnw -q verify -pl restest-arch-tests -am -Dtest='io.restest.arch.**' -Dsurefire.failIfNoSpecifiedTests=false -Djacoco.skip=true
```

The check that the temporary exceptions of tests only shrink, against the commit of `master` this
branch starts from, as CI compares with the base of the merge:

```bash
git fetch origin master && .github/scripts/check-exceptions-only-shrink.sh "$(git merge-base HEAD origin/master)"
```

The smoke job, given a running container runtime:

```bash
./mvnw verify -Psmoke
```

That runs **only** the container-backed tests. `-Pit` runs everything, those included. An ordinary
`./mvnw verify` runs neither: the tests carrying the `smoke` tag are excluded by default, so nobody
pays a container pull for a build they did not ask one for.

The image and the launchers, as `ci.yml`'s smoke and image jobs and `release.yml` check them:

```bash
version=$(dist/version.sh)
docker build --tag restest .
.github/scripts/check-restest.sh "$version" --image restest
./mvnw -q package -DskipTests
dist/assemble.sh target/dist --archives
.github/scripts/check-restest.sh "$version" --launcher "target/dist/restest-$version/bin/restest"
.github/scripts/check-restest.sh "$version" --checkout ./restest
```

The Homebrew formula, as `release.yml` checks it, on a machine with Homebrew where RESTest is not
installed with it already. It installs `openjdk@21` and what that needs, which stay, as do Homebrew
updated and the Ruby gems `brew test` and `brew style` install; RESTest and the local tap it is
installed from are removed again, and developer mode is turned off again if it was off:

```bash
tgz="$PWD/target/dist/restest-$version.tgz"
dist/homebrew/formula.sh "file://$tgz" "$(shasum -a 256 "$tgz" | cut -d ' ' -f 1)" > restest.rb
.github/scripts/check-homebrew.sh restest.rb "$version"
```

Worth knowing where the rules are actually looking. Under `verify` the reactor has reached
`package`, so what the rules read is each module's **jar**, not its `target/classes` — only
`mvn test` leaves them reading the directories. It matters now that the modules hold code: anything excluded from a
jar leaves the architecture rules' field of view entirely. `HarnessCoverageTest` exists for that
reason — it compares what each module compiled on disk against what the rules actually imported,
and fails naming any module whose classes the rules cannot see.

Note the converse, which is the real trap: `./mvnw verify -pl restest-core` runs **no** architecture
checks at all while appearing to pass. They live in `restest-arch-tests`, and only a full-reactor
build exercises them.

## Adding a rule

Architecture rules go in `ArchitectureRules`, as a factory taking the root package it reasons about:

```java
static ArchRule myRule(String root) { ... }
```

The root parameter is not decoration. Rules that name module packages in their own text can only be
exercised against fixtures if the fixtures live under a parallel package tree, so production passes
`io.restest` and the self-test passes the mirror root.

Then, in the same commit:

1. A check in `ProductionArchitectureTest`.
2. A fixture under `io.restest.arch.fixtures.mirror` that breaks the rule on purpose.
3. An assertion in `ArchitectureRulesSelfTest` that the rule reports it. Where the rule permits
   something — `restest-cli` may call `System.exit` — assert that too, or the rule is a blanket ban
   rather than a boundary.

Invariants about text rather than bytecode — a file that must exist, a name that must not appear —
belong in `SourceTreeRulesTest` instead. ArchUnit cannot see a string that never became a class.

Note the scope of the benchmark-platform rule if you extend it. It reads every file git tracks, the
build files, and every module's `src/` from disk whether git tracks it or not — so a file written and
not yet committed fails its author's own build rather than waiting for CI. A checkout with no history
at all, an unpacked source release, is walked instead; a checkout whose git cannot answer is not,
because its working directory holds things that are not part of the repository. The rule matches a
file's name as well as its contents, and permits the platform's name only in the documents its own
exemption list names. Adding a workflow, a script or a note that names the platform means adding it
to that list, in the same commit, with a reason. Both of its gates have a test of their own in the
same class, which is where to add one if you widen it again.

## Releases

A release is made from a version tag, `vX.Y.Z`, on a commit of `master` whose `pom.xml` says `X.Y.Z`.
Pushing the tag starts `.github/workflows/release.yml`, which leaves everything the release carries
in a **draft**, and RESTest's modules on the Central Portal, validated and not published; the notes
are written in the draft, and a person publishes both. What a release carries, and why it is made
this way, is [ADR-0032](adr/0032-how-a-release-is-published.md); Maven Central's part is
[ADR-0044](adr/0044-maven-central.md).

| Job | Where | What it does |
|---|---|---|
| `archive` | Linux | Checks the tag against `pom.xml` and `master`, compiles RESTest with the `central` profile, assembles `restest-<v>.zip` and `restest-<v>.tgz` with `dist/assemble.sh`, and lays out what Maven Central gets with `dist/central.sh`, from the same build; on a pull request, rehearses its signing with a key made for that run |
| `check-archive` | Linux, macOS, Windows | Unpacks the archive into a folder with a space in its name and runs `check-restest.sh` on `bin/restest` — also through a symbolic link, also with Java 17 to be refused — and on Windows on `bin\restest.cmd`, with a `JAVA_HOME` that has a space in it |
| `check-homebrew` | Linux, macOS | Fills in the Homebrew formula, `dist/homebrew/restest.rb`, for the `.tgz` and runs `check-homebrew.sh` on it: `brew style`, installed from a local tap, its own test, the folder it installs compared with the archive, and `check-restest.sh --own-java` on the command it installs |
| `check-jbang` | Linux | Fills in the jbang catalog, `dist/jbang/jbang-catalog.json`, for this version and runs `check-jbang.sh` on it, with RESTest's modules taken from what Maven Central gets and every other library from Central: with no Java at all, then the command `jbang app install` writes, its jars compared with the archive's, and `check-restest.sh --own-java` on it ([jbang](#jbang)) |
| `image` | an `amd64` and an `arm64` machine | Builds the image on each machine's own processor, runs `check-restest.sh` on it, and on a tag pushes that very image as `ghcr.io/isa-group/restest:<v>-amd64` or `-arm64` |
| `central` | Linux, on a tag only, once a maintainer approves it | Signs what Maven Central gets with `sign-for-central.sh` and uploads it with `upload-to-central.sh` to the Central Portal, which validates it and publishes nothing; leaves it alone when Central has the version already ([Maven Central](#maven-central)) |
| `publish` | Linux, on a tag only | Joins the two into `:<v>` in the registry, checks it as published, moves `:latest` when no higher version is tagged, and drafts the release with the archives and `checksums_sha256.txt` |

The order is what keeps a broken release from being seen: nothing is pushed before it has been
checked, the image a release names is made of the images that were checked, the release is drafted
only once the Homebrew formula for its archive installs and passes, the jbang catalog runs it, and the
Central Portal has validated what Maven Central gets, and the files appear only when the draft is
published. A Portal that is down holds back the draft, and the image's `:<v>` and `:latest` with it. A rerun of the same
tag never replaces anything: an image already pushed is left as it is, a draft keeps the files it
has, a version Maven Central has is not uploaded again, and a published release is not touched. A pull
request that changes `Dockerfile`, `.dockerignore`, `dist/`, `.github/scripts/`, the workflow,
`.gitattributes`, the root `pom.xml` or `restest-cli/pom.xml` rehearses every job but `central` and
`publish`, and pushes nothing.

When what failed is the workflow itself, `workflow_dispatch` makes the same release with the
workflow as it is on `master`: Actions → Release → Run workflow, with the tag. Everything else it
uses — the `Dockerfile`, `dist/`, `check-restest.sh` — is still the tag's, except in the `central`
job, which takes what it uploads from the `archive` job and checks out the workflow's own commit, so
that its signing and its upload are `master`'s. A tag is never moved or deleted; a fault in what the
tag holds, or a draft that cannot be published as it is, is put right in the next patch. When the
Portal refuses an upload for a reason of its own — a token it does not take, a key it cannot find on
the key servers — put that right where it is and run the failed `central` job again from the run's
page ("Re-run failed jobs"), which uploads the files of that same run. A tag made before the jbang
catalog was, v2.4.0 or older, holds no `dist/jbang/`, and one made before Maven Central was, v2.3.0
or older, no `dist/central.sh`, so `master`'s workflow can no longer make their releases again.

The steps of every release, in order, each taken by a maintainer:

1. **The base images.** While Dependabot is switched off, move the `Dockerfile`'s two digests to the
   newest patch of `eclipse-temurin:25-jdk` and `eclipse-temurin:21-jre`
   (`docker buildx imagetools inspect eclipse-temurin:21-jre` prints the digest).
2. **The pull request that prepares the release**: the version in every `pom.xml`; the version in the
   `$id` of both files in `schemas/`, which `PublishedSchemasTest` requires to equal it on a release;
   and the pages that name the version to install — the README's installation section and chapters 2
   and 9 of the manual — with output from the image and the archive built from that commit, and, for
   chapter 2's Homebrew and jbang sections, what `check-homebrew` and `check-jbang` print in that pull
   request's run of `release.yml`; and [the pictures of the report](#the-pictures-of-the-report),
   made again if `git diff --stat v<previous> -- restest-report/src/main/resources/io/restest/report/report.html
   restest-core/src/main/java/io/restest/core/oracle/FaultCategory.java` lists either file, or a pull
   request since the previous release says the page or the kinds of fault changed.
3. **The tag**, pushed once that pull request is merged and the documentation site builds from
   `master` as it now is: start the site's workflow by hand in `isa-group/restest-site` (Actions →
   Site → Run workflow, from `main`) and wait until it is green — its weekly run is older than that
   pull request. A tag the site cannot build leaves it unable to publish anything until the site is
   changed ([The documentation site](#the-documentation-site)). Then, when the run asks, approve the
   `central` job (*Review deployments*).
4. **The draft**: its notes written and read.
5. **Maven Central**: on the Portal's [Deployments](https://central.sonatype.com/publishing/deployments)
   page, publish the deployment `RESTest <v> run <run>` the `central` job named on the run's page, and
   wait until the Portal says it is *Published*. Should two runs of the tag have left two validated
   deployments, publish the one of the run that drafted the release and drop the other.
6. **The release published**, once Maven Central has the version, since its notes may name it.
7. **From outside**: the README's installation commands, run against the published release with no
   one signed in to GitHub or to the registry, and
   `https://repo1.maven.org/maven2/es/us/isa/restest/restest-cli/<v>/` answering. Publishing the
   release has started `homebrew.yml`, `jbang.yml` and `documentation-site.yml` (below), which
   install RESTest from the tap on macOS and Linux, run it from the catalog on Linux, macOS and
   Windows, once each has written there, and wait until the documentation site names the new
   version; check that the three runs are green, and that
   `jbang --fresh restest@https://isa-group.github.io/jbang-catalog/jbang-catalog.json version` says
   the new version (`--fresh`, since jbang keeps a catalog it has read for twelve hours).
8. **The pull request that moves `master` on**: every `pom.xml` to the next version's snapshot, and
   the `$id` of both schemas to the next release, since the schemas on `master` name the release
   being prepared; `PublishedSchemasTest` requires them to be no older than that snapshot.

### The pictures of the report

The manual and the README show what `report.html` looks like with pictures of two real runs, and the
documentation site's first page shows the manual's, with figures it reads from that run's
`report.json`. They are made again when a release changes how the page looks, or the kinds of fault
a run reports. That happens in the pull request that prepares the release, with the archive built
from it, so that they show a version numbered as a release: `DocumentedRunTest` holds the manual's
run to being a whole default run of such a version, not of a snapshot, that chapter 4 names.

1. Build RESTest as the release will be (`./mvnw -q package -DskipTests && dist/assemble.sh
   target/dist`); it is then `target/dist/restest-<v>/bin/restest`.
2. **The manual's run.** Start the clinic as the Web Fuzzing Dataset builds it, which runs natively
   on Apple silicon as well as on Intel and AMD, unlike the image chapter 3 uses, pinned to the image
   the kept run was made with:

   ```bash
   docker run -d --name clinic -p 9967:8080 webfuzzing/wfd-petclinic-rest:FINAL@sha256:88331a1fdf244ae7bbbf5a7f3f434d17b9b8c0b3f839d193007851d213e90a88
   ```

   Once `curl -s http://localhost:9967/petclinic/api/pettypes` prints a list of pet types, run
   `restest run http://localhost:9967/petclinic/v3/api-docs` with no other option and no `RESTEST_`
   variable set. Copy its `restest-out/report.json` into `docs/manual/images/clinic-run/`, and change
   the version chapter 4 names.
3. **Its pictures**, from its `report.html` in Chrome, 1280 pixels wide at a device pixel ratio of 2
   (Developer Tools' device toolbar), so that they are 2560 pixels wide and sharp on any screen, once
   light and once dark (Rendering, "Emulate CSS media feature prefers-color-scheme"), each saved as
   `<view>-light.png` and `<view>-dark.png` in the same folder:
   - `summary`: the page from its top to the end of the timeline;
   - `fault`: the operation where the first kind under "What was found" was first written out,
     opened with that kind chosen, from its row to the end of what opened —
     `jq -r '.findings[] | select(.category.title == "<that kind>") | .operation' report.json | head -1`
     names it;
   - `found`: the section "What was found".
4. **The README's**: the pet shop's ten-second run that [the README](../README.md#your-first-run)
   gives, and the top of its page to the end of the timeline, as
   `docs/images/petstore-report-light.png` and `-dark.png`.

Developer Tools' "Capture node screenshot" takes one element, and "Capture full size screenshot" the
whole page, to cut.

### Homebrew

`brew install isa-group/tap/restest` reads RESTest's formula from the repository
`isa-group/homebrew-tap`, which holds that one file, `Formula/restest.rb`. The formula is kept here,
as `dist/homebrew/restest.rb`, and `.github/workflows/homebrew.yml` writes it into the tap once a
release is published, since Homebrew cannot download a draft's files.
[ADR-0040](adr/0040-homebrew.md) says why it is done this way.

| Job | Where | What it does |
|---|---|---|
| `formula` | Linux | Checks the tag, downloads the release's `checksums_sha256.txt` with no token, and fills in the formula with the archive's address and checksum, with `dist/homebrew/formula.sh` |
| `check` | Linux, macOS | `check-homebrew.sh --online` on that formula |
| `push` | Linux | Writes it into the tap — never over a higher version, and over the same version only when the formula changed — with the deploy key of the environment `homebrew-tap` |
| `check-published` | Linux, macOS | Once `push` wrote something: `brew install isa-group/tap/restest`, as anybody would, and `check-restest.sh --own-java` on it |

The formula and the scripts are those of the commit the workflow runs on; the archive is the
release's. Starting it by hand — Actions → Homebrew → Run workflow, from `master`, with a tag — puts
a release already published in the tap, one made before the workflow existed included, and is how a
failed run is repeated. A pull request that changes the formula, its scripts or the workflow runs
`formula` and `check` against the latest published release, and writes nothing. Runs that may write
the tap wait for one another; GitHub keeps only one waiting, so three started within minutes of one
another cancel the middle one, which is started again by hand.

A tap holds one version. A fix to the formula of a version already in the tap reaches it by the next
run for that version; when the fix changes what is installed, raise the formula's `revision` in the
same commit, so that Homebrew installs it again where it is installed already.

**Set up once**, by an owner of the organisation, before the workflow first runs:

1. Create `isa-group/homebrew-tap`, public, with a README, so that it has a branch to write to.
2. Make an SSH key with no passphrase (`ssh-keygen -t ed25519 -N '' -f homebrew-tap`), and add its
   public half to that repository as a deploy key with write access.
3. In this repository's settings, create the environment `homebrew-tap`, whose deployment branches
   and tags are `master` and `v*` only, and add the private half to it — not to the repository's
   secrets — as `HOMEBREW_TAP_KEY`. Then delete both files. An environment the workflow names that
   does not exist yet is created without those limits, so it comes first.

Where the organisation does not allow deploy keys, a GitHub App installed on the tap alone does the
same. That changes `homebrew.yml`: a step that makes the App's token, and the tap's checkout given
`token:` in place of `ssh-key:`.

### Maven Central

RESTest's eight modules are published as `es.us.isa.restest:<module>:<v>` through Sonatype's Central
Portal, `central.sonatype.com`. Nothing published there can be changed or removed, so `release.yml`
only uploads them, and a person publishes them on the Portal ([ADR-0044](adr/0044-maven-central.md)).

| Step | Where | What it does |
|---|---|---|
| `dist/central.sh` | the `archive` job, and the `ubuntu-latest` / Java 25 row of `ci.yml` | Lays out, from the build the archives come from, `restest-cli` and every module it runs with, each with its jar, sources, Javadoc and POM and an `.md5` and a `.sha1` beside each, and checks them ([What Maven Central would get](#what-maven-central-would-get)) |
| `.github/scripts/sign-for-central.sh` | the `central` job, with RESTest's key; the `archive` job on a pull request, with a key made for that run | Signs every file but the checksums, checks each signature, and zips the result into the bundle the Portal takes |
| `.github/scripts/upload-to-central.sh` | the `central` job, and by hand for the trial upload below | Sends the bundle as `USER_MANAGED`, waits up to half an hour for the Portal to validate it, and fails, with the Portal's reasons, when the Portal refuses it; the job then writes the deployment's name, its id and each jar's SHA-256 on the run's page |

Each published POM names every library its module runs with, at the version the archive carries,
and nothing below them; no parent POM is published. ADR-0044 §3 says why.

**Set up once**, by the maintainer, before the first tag the workflow uploads for. None of the
secrets below is ever written into a file of this repository, an issue or a chat:

1. **The namespace.** An account of the Central Portal that can publish under `es.us.isa`, the
   namespace RESTest 1.x is published in: its *Namespaces* page lists it as verified. The account's
   token can publish under every namespace the account can - `es.us.isa` and the group's other
   ones - so name whose account it is.
2. **The signing key**, made for RESTest's releases alone, with GnuPG (`brew install gnupg` on a
   Mac). A primary key that only certifies, and a signing subkey, which is all GitHub holds: should
   that secret leak, the subkey is revoked and another one added, and RESTest's key keeps its
   fingerprint.

   ```bash
   gpg --quick-gen-key 'RESTest releases <address>' rsa4096 cert 5y
   ```

   ```bash
   gpg --quick-add-key <fingerprint> rsa4096 sign 2y
   ```

   ```bash
   gpg --list-keys --with-subkey-fingerprints <fingerprint>
   ```

   The first asks for a passphrase, which is `SIGNING_PASSPHRASE`, and prints the key's
   fingerprint, forty hexadecimal digits; the third shows the subkey's, under the line marked
   `[S]`. Then the public key goes to the two key servers the Portal checks signatures against, the
   second of which answers with a link to confirm the address:

   ```bash
   gpg --keyserver keyserver.ubuntu.com --send-keys <fingerprint>
   ```

   ```bash
   gpg --export <fingerprint> | curl -T - https://keys.openpgp.org
   ```

   What `SIGNING_KEY` holds is the subkey alone, the `!` naming exactly that one:

   ```bash
   gpg --armor --export-secret-subkeys '<subkey fingerprint>!' > restest-signing-subkey.asc
   ```

   That it holds the subkey alone shows only in a keyring that holds nothing else, as the job's
   does: imported there, `gpg --homedir <empty folder> --list-secret-keys` lists `sec#`, the `#`
   saying the primary's secret is not there. `gpg --show-keys` asks the machine's own keyring
   instead, which still holds the primary's secret, and lists `sec` either way.

   Keep `gpg --armor --export-secret-keys <fingerprint>` and the revocation certificate GnuPG wrote
   under `~/.gnupg/openpgp-revocs.d/` off any machine that runs builds, and remove the exported file
   once it is a secret. Before the subkey expires, `gpg --quick-set-expire <fingerprint> 2y
   '<subkey fingerprint>'`, send the key to both servers again, and replace `SIGNING_KEY` with the
   subkey exported again.
3. **The token.** On the Portal, *View User Tokens* in the account's menu, and a new token there,
   named for what it is for: a username and a password, which the Portal shows once, so it is made
   when it is about to be kept as the secrets `CENTRAL_USERNAME` and `CENTRAL_PASSWORD` below. When
   it expires, the `central` job says so, and a new one replaces both secrets.
4. **The environment.** In this repository's settings, the environment `maven-central`: the
   maintainer as its required reviewer, the branch `master` and the tags `v*` - added as a tag rule,
   not a branch rule - as the only refs that may deploy to it, and the four secrets as its own, not
   the repository's. As for Homebrew's, an environment the workflow names that does not exist yet is
   created without those limits, so it comes first.
5. **Who may push a version tag.** A tag ruleset on `v*` that restricts creating, updating and
   deleting matching tags to the maintainers: a tag runs the tag's own `release.yml`, and the
   environment's limit to `v*` would not stop a tag pushed on a commit that never reached `master`.
6. **One trial upload**, with the scripts the `central` job runs and a version that will never be
   published, so that the first tag runs nothing that has not run before. In a clone of its own:

   ```bash
   ./mvnw -q versions:set -DnewVersion=0.0.0-trial -DgenerateBackupPoms=false
   ```

   ```bash
   ./mvnw -q --batch-mode package -Pcentral -DskipTests -pl restest-cli -am && dist/central.sh target/central
   ```

   The passphrase and the token's two halves are typed, or pasted, where nothing shows them:

   ```bash
   printf 'Passphrase: '; read -rs SIGNING_PASSPHRASE; echo; export SIGNING_PASSPHRASE
   ```

   ```bash
   SIGNING_KEY=$(cat restest-signing-subkey.asc) \
     .github/scripts/sign-for-central.sh target/central/maven-central trial.zip
   ```

   ```bash
   printf 'Token username: '; read -rs CENTRAL_USERNAME; echo; export CENTRAL_USERNAME
   ```

   ```bash
   printf 'Token password: '; read -rs CENTRAL_PASSWORD; echo; export CENTRAL_PASSWORD
   ```

   ```bash
   .github/scripts/upload-to-central.sh trial.zip 'RESTest trial'
   ```

   ```bash
   unset SIGNING_PASSPHRASE CENTRAL_USERNAME CENTRAL_PASSWORD
   ```

   Once it says the deployment is `VALIDATED`, **drop** it on the Portal's *Deployments* page, or
   read there why it failed. Never publish it.

### jbang

`jbang restest@https://isa-group.github.io/jbang-catalog/jbang-catalog.json` reads RESTest's alias
from the repository `isa-group/jbang-catalog`, as GitHub Pages publishes it, whose
`jbang-catalog.json` names RESTest's command line on Maven Central at one version, with its main
class, the option Java needs and Java 21 or later. The documentation gives that address rather than
`restest@isa-group`, which jbang first looks for in the folder it runs in, and on GitLab and Bitbucket
when GitHub does not answer. The catalog is kept here, as
`dist/jbang/jbang-catalog.json`, `dist/jbang/catalog.sh` fills in the version, and
`.github/workflows/jbang.yml` writes the alias into the catalog once a release is published, since
jbang can fetch only what Maven Central serves. `JbangAliasTest` keeps the alias starting RESTest as
the archive's launchers do. [ADR-0045](adr/0045-jbang.md) says why it is done this way.

| Job | Where | What it does |
|---|---|---|
| `catalog` | Linux | Checks the tag and that Maven Central serves that version, fills in the catalog, and downloads the release's `.tgz` with no token, checked against its `checksums_sha256.txt` |
| `check` | Linux, macOS, Windows | `check-jbang.sh` on that catalog, against Maven Central and the archive |
| `push` | Linux | Writes RESTest's alias into the catalog — never over a higher version, over the same version only when the alias changed, and nothing else in the catalog — with the deploy key of the environment `jbang-catalog` |
| `check-published` | Linux | Once `push` wrote the alias, or found it there already, and GitHub Pages serves the new catalog: `check-jbang.sh` with the catalog's address on GitHub Pages, as anybody types it |

`.github/scripts/check-jbang.sh` runs a catalog with jbang 0.142.0, pinned by its SHA-256 in the
script, in a folder of its own that it removes: jbang's Javas, its libraries, and the home folder its
Java writes in. It checks that with no Java at all a jbang that has never run starts RESTest of that
version; that `jbang app install` writes the command `restest`; that jbang runs RESTest on the
archive's `lib/`, byte for byte; that the command passes `check-restest.sh --own-java`, on Windows as
`cmd.exe` runs it, and through Windows PowerShell, which runs the `.ps1` scripts instead; and that nothing
wrote a shell's start-up file or, on Windows, changed the user's `Path` or `JAVA_HOME`. Moving jbang
on is changing its version and checksum there.

The catalog and the scripts are those of the commit the workflow runs on; the jars are Maven
Central's. Starting it by hand — Actions → jbang → Run workflow, from `master`, with a tag — puts a
release already published in the catalog, one made before the workflow existed included, and is how
a failed run is repeated: a run that finds the alias in the catalog already checks the published
catalog again. A pull request that changes the catalog, its scripts or the workflow runs `catalog` and
`check` against the latest published release, and writes nothing. The sizes chapter 2 gives for jbang
are what `check` prints: `release.yml`'s `check-jbang` counts the sources and the Javadoc of what Maven
Central gets among the libraries.

**Set up once**, by an owner of the organisation, before the workflow first runs, as for the tap:

1. Create `isa-group/jbang-catalog`, public, with a README, so that it has a branch to write to, and
   turn on GitHub Pages for it, from that branch's root (*Settings* → *Pages*), which publishes it at
   `https://isa-group.github.io/jbang-catalog/`.
2. Make an SSH key with no passphrase (`ssh-keygen -t ed25519 -N '' -f jbang-catalog`), and add its
   public half to that repository as a deploy key with write access.
3. In this repository's settings, create the environment `jbang-catalog`, whose deployment branches
   and tags are `master` and `v*` only, and add the private half to it as `JBANG_CATALOG_KEY`. Then
   delete both files.

`restest@isa-group`, which the documentation never gives, reaches GitLab and Bitbucket when GitHub
does not answer. On 1 November 2026 the name `isa-group` was taken on GitLab by somebody not known,
and on Bitbucket by a workspace holding the ISA group's own old projects.

### The documentation site

`https://restest.org/docs/` publishes this repository's documentation, at the latest release, with
search, and `/llms.txt` beside it lists the Markdown of every page in its menu, for coding agents.
The site is the repository `isa-group/restest-site`. Before each build it reads the Markdown under
`docs/`, `README.md`, `AGENTS.md` and `CONTRIBUTING.md` at the tag its one-line file
`restest-version` names, with its `v` (`v2.4.0`), and every week it is also built from `master`,
without publishing it. `.github/workflows/documentation-site.yml` writes a release's tag into that file
once the release is published. [ADR-0047](adr/0047-the-documentation-site.md) says why it is done this
way, and what in the pages the site relies on.

| Job | Where | What it does |
|---|---|---|
| `version` | Linux | Checks the tag, and that it is a published release rather than a draft |
| `push` | Linux | Writes the tag into the site's `restest-version` — never over a higher version, and not again when it is there — with the deploy key of the environment `restest-site`; the push starts the site's own workflow, which builds the site from that tag and publishes it |
| `check-published` | Linux | Once `push` wrote the tag, or found it there already: waits up to fifteen minutes until the site's `llms.txt` names the version |

Starting it by hand — Actions → Documentation site → Run workflow, from `master`, with a tag — moves
the site on to a release already published, and is how a failed run is repeated: a run that finds the
tag in `restest-version` already checks the site again. When `check-published` fails after a push, the
site's own run, in `isa-group/restest-site`, says why; running this one again does not change it.

A tag never changes, so a release whose pages the site cannot build leaves the site unable to build
at all: the site is then changed until it builds that tag. `restest-version` is never put back to an
earlier version, and the site publishes nothing new meanwhile; the step before every tag
([Releases](#releases)) is there so that this does not happen. `DocumentationSiteTest` holds every
pull request to the shape of `docs/` the site reads; what only the site checks is listed in ADR-0047.

**Set up once**, by an owner of the organisation, before the workflow first runs:

1. In this repository's settings, create the environment `restest-site`, whose deployment branches
   and tags are `master` and `v*` only. An environment the workflow names that does not exist yet is
   created without those limits, so it comes first.
2. Make an SSH key with no passphrase (`ssh-keygen -t ed25519 -N '' -f restest-site`), add its public
   half to `isa-group/restest-site` as a deploy key with write access, and its private half to the
   environment — not to the repository's secrets — as `RESTEST_SITE_KEY`. Then delete both files.
   Should the site's `main` be protected one day, the key has to be allowed past that protection.
3. Run the workflow by hand with the release the site documents already: `push` finds the tag there,
   and `check-published` is green.

## Dependency updates

`.github/dependabot.yml` describes weekly pull requests for Maven dependencies, for the workflow
actions and for the `Dockerfile`'s two base images, but **they are switched off for now**: each
entry's `open-pull-requests-limit` is `0`, which is how GitHub stops version updates while keeping
the configuration. Giving each entry its limit again switches them back on. GitHub reads that file
from the repository's default branch, `master`. The pairs that must move together have groups of
their own — `jackson-core` with `jackson-annotations`, and `swagger-parser` with `swagger-core` —
beside the test libraries and the build plugins. Until the updates are back, check what is out of
date by hand:

```bash
./mvnw -q versions:display-dependency-updates versions:display-plugin-updates
```

A library that a release carries and that is added, dropped or moved to another version also
changes a line of `dist/THIRD-PARTY.txt`, which lists each one with its licence: `dist/assemble.sh`
refuses to assemble a release until the list names exactly the jars in `restest-cli/target/lib`,
and says which differ, so the image job fails on any pull request that forgets it. Read the new
version's licence before writing its line; a new version can change it
([ADR-0032](adr/0032-how-a-release-is-published.md)).

Actions are pinned to commit SHAs, not tags. A tag can be repointed at any commit by whoever owns
the action; a SHA cannot. The version in the trailing comment is what lets Dependabot recognise the
pin and bump it, and what tells a human reader which release a SHA is.

`SourceTreeRulesTest` enforces all of that: it fails the build if a pin regresses to a tag, if a SHA
has no trailing version comment, or if no external pin is found at all — the last so the rule cannot
quietly stop matching. It scans every `.yml` under `.github`, so composite actions in
`.github/actions` are covered as well as the workflows.

## Known noise

`restest-arch-tests` has no main sources, so Maven prints `JAR will be empty` on every build.
Silencing it with `skipIfEmpty` would leave `mvn install` without an artifact to install, so the
warning stays.

The first `-Psmoke` run on a machine downloads about 280 MB of container images: about 160 MB for
the two APIs — less than they add up to, because they share their base layers — and about 120 MB
more for the Java 21 runtime the plain-runtime gate uses. Afterwards the job is dominated by the two
ten-second runs rather than by the download; the plain-runtime gate adds about seventeen seconds,
most of it spent copying the compiled class path into the container and on the three-second run
handed a key.

The image job downloads the JDK the image is compiled with and everything Maven needs on every run,
inside the build: the runner's own Maven cache is not shared with Docker. A build on a laptop keeps
its own cache between builds.
