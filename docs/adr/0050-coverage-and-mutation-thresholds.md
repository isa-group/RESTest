# ADR-0050: Coverage and mutation thresholds

**Status:** Accepted, amended on 15 December 2026; its reason for leaving out `restest-cli` changed by
ADR-0051
**Date:** 2026-12-14

## Context

Until this record, each threshold was written in the POM of its module:

- JaCoCo's 90% of lines and 85% of branches, in `restest-core` and `restest-oracles`.
- PIT's 85% of mutants killed, in `restest-oracles` only, scored by one step of the build row on
  `ubuntu-latest` with Java 25.

PIT measured the other modules, and nothing stopped their scores from falling. No rule said how a
threshold is chosen, when it may change, or which modules must have one.

PIT counts a mutant as killed when a test fails, when it times out and when it runs out of memory.
A slower machine times out more mutants, so the same code scores a few mutants apart from one run to
another: core scored 1,414, 1,415 or 1,416 of 1,666 in seven runs, on a laptop and in GitHub
Actions.

## Decision

### The policy

- **Three global targets:** 90% of lines and 85% of branches covered, measured by JaCoCo, and 85% of
  mutants killed, measured by PIT.
- **An exception per module.** A module inherits a global when it measures at least the global plus
  two points. Otherwise its threshold is its exact score minus two points, rounded down:
  `floor(killed / total × 100 − 2)`. Only the result of the subtraction is rounded: 1,414 of 1,666
  is 84.87%, and gives 82. A higher threshold that exists already is kept.
- **Static values, never lowered.** A threshold is written in a file and changes only in a commit.
  No threshold goes down. An exception rises, or goes as soon as its metric reaches the global plus
  two points, one metric at a time.
- **The two points** make it less likely that the few mutants a score moves between runs fail the
  build. They do not rule it out.
- **The measure that sets a threshold** is the lower exact score of a run on a laptop and a run in
  GitHub Actions, on the same commit. A difference over one point between the two is explained
  before the threshold is set, timeouts first. Both runs are needed only when a threshold is set or
  raised.
- **How a score is compared.** PIT computes `killed × 100 / total`, rounds it half up to
  `thresholdPrecision` decimals, and passes when the result is at least the threshold; it is set to
  2, since with PIT's default of 0, 84.50% would pass 85. JaCoCo compares the exact covered ratio
  with its minimum.
- **Three kinds of module out of a global:**
  1. a numeric exception, as above;
  2. a module excluded for cost, whose POM gives the reason and the condition that ends the
     exclusion. A module excluded for cost comes in when the slowest of three consecutive runs of
     the job with it stays within 15 minutes;
  3. a module with no production code, which PIT leaves out by itself.
- **The cost limit.** The mutation job takes at most 15 minutes, with 10 as the target. Its safety
  timeout, 20 minutes, is a separate number, so that a run slightly over the limit still ends and
  can be measured.

### Its implementation today

- **Mutation** is centralised in the parent POM: the global is the property `mutation.threshold`,
  and PIT is configured once there. A module POM overrides only that property: core 82, spec 77,
  store 69.
- **Coverage** keeps its thresholds in the POMs of core and oracles, the only two modules with a
  minimum. They move to the parent POM under this policy in a later change.
- In CI, one job, "Mutation score", scores the gated modules and is the required check.
- `ThresholdRulesTest` checks the POMs without copying a threshold into Java. Consequences says
  what it refuses and what review holds.
- [Mutation score in `docs/ci.md`](../ci.md#mutation-score) gives the job, its cache, the
  commands, what each check refuses, and how to score one module by hand.

Excluded for cost today:

| Module | Why |
|---|---|
| `restest-gen` | Scored alone in CI, it took 15 min 31 s in one run in GitHub Actions, and was cut at 30 minutes in another. A runner has 4 vCPU on 2 physical cores and 16 GB; under PIT on 4 threads its tests run 5 to 6 times slower there than on a laptop, bound by the processor. Gen has 2,707 mutants and runs about 12 tests for each |
| `restest-exec` | Its tests wait in real time: 8 min 53 s on 12 threads on a laptop, with 34 of 241 mutants in timeout |
| `restest-cli` | `RunLoopTest` alone waits over 80 s in real time, and PIT may run it again for every mutant it covers. Not measured |

A run by hand holds gen to its 81, from the measures below, and exec and cli to the global 85,
which exec fails today. Their own exceptions are decided when they enter the gate.

### The cost of the gate

- One job, "Mutation score", scores the five gated modules in one run of the reactor, beside the
  build rows.
- It keeps a Maven cache of its own, apart from the build rows', of about 140 MB for each set of
  POMs. The cache holds what the job resolved, PIT and the plugins included, so later runs download
  less. It is saved only when the job passes.
- In GitHub Actions the job took 11 min 39 s with its cache missing, and 12 min 58 s and
  13 min 8 s with it present: within the limit of 15 minutes and over the target of 10. An earlier
  diagnosis run of the same job took 9 min 36 s. The five jobs it replaced, one per module, took
  from under 2 minutes to 7 min 14 s each, in 6 min 27 s of wait.

### The measures

On the code of `cf3c8ce5`, which this change does not touch. Killed and total mutants, from PIT's
counters; the laptop with 4 and 12 threads, GitHub Actions with 4.

| Module | Laptop, lowest | GitHub Actions, lowest | Threshold |
|---|---|---|---|
| `restest-core` | 1,414 / 1,666 = 84.87% | 1,414 / 1,666 = 84.87% | 82 |
| `restest-spec` | 462 / 580 = 79.66% | 463 / 580 = 79.83% | 77 |
| `restest-store` | 63 / 88 = 71.59% | 63 / 88 = 71.59% | 69 |
| `restest-report` | 405 / 434 = 93.32% | 405 / 434 = 93.32% | 85, inherited |
| `restest-oracles` | 294 / 304 = 96.71% | 294 / 304 = 96.71% | 85, inherited |
| `restest-gen` | 2,252 / 2,707 = 83.19% | 2,258 / 2,707 = 83.41% | 81, for a run by hand |
| `restest-exec` | 194 / 241 = 80.50% | not measured | 85, inherited, for a run by hand |

No difference reaches one point.

## Consequences

- A pull request that brings the score of core, spec, report, store or oracles below its threshold
  fails "Mutation score". Before, only oracles was held.
- A test that gets weaker while its module's score stays above the threshold passes. A score can
  also fall below by a mutant or two between runs, which the two points make rarer without ruling it
  out.
- With `--fail-at-end`, a failure in core skips the modules built on it within the run; the run
  after the fix scores them.
- Every threshold follows one rule, which the build checks only in part. For mutation,
  `ThresholdRulesTest` refuses a module POM whose `pitest-maven` block configures anything beyond
  `coverageThreshold` or declares `<executions>`, that sets a threshold that is not a number or not
  under the global, skips PIT without being excluded for cost, writes `skipPitest` in any form but
  `<skipPitest>true</skipPitest>`, or sets either property in a profile, and a module excluded for
  cost that no longer skips; the job fails when a gated module left no report. Review holds the
  rest: that each number follows the two-point rule, that no threshold goes down, the value of the
  `coverageThreshold` of oracles, a property PIT reads by its own name in a module POM, such as
  `excludedClasses` or `mutators`, a `combine.self` on the configuration of a module's
  `pitest-maven` block, which would drop the inherited threshold, and that the POM of each module
  excluded for cost gives its reason and the condition that ends the exclusion.
- `./mvnw verify` runs no PIT, as before.
- Each pull request pays one more runner, besides the build rows.
- The 15 minutes are one budget for every gated module, of which the job uses 11 min 39 s to
  13 min 8 s today, leaving under 2 minutes after its slowest run. A module that enters, or a job
  that passes the limit, reopens the choice between a faster run and a split.
- Gen, exec and cli have no mutation gate until each meets its condition. Their tests and JaCoCo
  stay as they are.
- "Mutation score" is a required check of `master`, so an older pull request and a revert of this
  change each need a step that `docs/ci.md` gives.

## Alternatives considered

- **One threshold for every module.** It either lowers the 85 of oracles, which `AGENTS.md` forbids,
  or sits far under what most modules measure.
- **The exact score as the threshold.** A score moves by a few mutants between runs, so the build
  would fail on noise far more often.
- **A threshold that follows each run upwards by itself.** A number that changes without a commit is
  not reviewed.
- **One job per gated module.** Each installed the modules its module depends on and scored it
  alone, so a failure in one hid no other score, in 6 min 27 s of wait. They restored only the
  build rows' cache, which never holds PIT or `maven-install-plugin`, so each downloaded them on
  every run, and 2 of 5 runs failed the required check on a `429` from Maven Central. With gen out,
  one job fits the limit, and three jobs, a matrix and a check of their results are more to keep.
- **Leaving the slowest tests of gen out of its score.** It saved a third on the laptop and 6% in
  GitHub Actions, and weakens what is measured.
- **A list of PIT's parameters in the test.** It would grow with each version of PIT; the job's
  check of each gated module's report catches a module skipped by any of them.

## Amendment (15 December 2026): coverage in the parent POM

**Date:** 2026-12-15

JaCoCo now follows the policy, as PIT does. This is the later change that "Its implementation
today" announces.

- **One check for every module.** The root `pom.xml` runs the `check` goal of JaCoCo at `verify`,
  with one rule on each module as a whole.
- **The globals are properties** of the root `pom.xml`: `coverage.line.threshold`, 90, and
  `coverage.branch.threshold`, 85. A module POM overrides either, as it does `mutation.threshold`.
- **Two exceptions**, `restest-spec` and `restest-store`, from the measures below.
- **`restest-arch-tests`** has no production classes. JaCoCo skips its check, so it needs no
  exception.
- **The PIT coverage threshold of oracles goes.** PIT checked 90% of the lines of oracles, which
  JaCoCo now checks on all nine rows of the build, with branches too.

### The measures of coverage

On `45b0fbed`, JaCoCo on a laptop and in GitHub Actions run 49500014126 (ubuntu-latest, Java 25).
The two agree on every module but cli: 1,386 of 1,463 lines and 767 of 853 branches on the laptop,
1,385 and 766 in GitHub Actions. The table gives the lower.

| Module | Lines | Branches | Threshold of lines | Threshold of branches |
|---|---|---|---|---|
| `restest-core` | 96.17% | 92.19% | 90, inherited | 85, inherited |
| `restest-spec` | 878 / 969 = 90.61% | 580 / 728 = 79.67% | 88 | 77 |
| `restest-gen` | 95.29% | 87.61% | 90, inherited | 85, inherited |
| `restest-exec` | 93.83% | 89.61% | 90, inherited | 85, inherited |
| `restest-store` | 158 / 182 = 86.81% | 89.19% | 84 | 85, inherited |
| `restest-oracles` | 99.14% | 97.84% | 90, inherited | 85, inherited |
| `restest-report` | 98.04% | 93.31% | 90, inherited | 85, inherited |
| `restest-cli` | 94.67% | 89.80% | 90, inherited | 85, inherited |

The two tools count lines differently. On the same commit, PIT counted 455 of 463 lines of oracles
covered, 98.27%, and JaCoCo 460 of 464, 99.14%. The difference, under one point, is accepted.

### What ThresholdRulesTest refuses now

In a module POM:

- a `pitest-maven` or a `jacoco-maven-plugin` block, anywhere, a profile or `pluginManagement`
  included;
- a `coverage.line.threshold`, a `coverage.branch.threshold` or a `mutation.threshold` that is not
  a whole number from 1 up to the global, the global excluded;
- a coverage threshold set in a profile;
- a property whose name starts with `jacoco.`, such as `jacoco.skip` or `jacoco.haltOnFailure`, at
  the top or in a profile.

It also refuses a parent POM without one of the three globals, or with one that is not a whole
number from 1 to 100.

- **Whole numbers only**, since the rule of the two points gives no other. The parent POM adds a
  percent sign to a coverage threshold, so a ratio such as `0.88` would require 0.88% of lines.
- **Nothing of PIT** is set in a module POM any longer, so the `coverageThreshold` that
  Consequences lets oracles set is refused too.

### Consequences of the amendment

- A pull request that brings the coverage of any of the eight modules with production code under
  its threshold fails every row of the build. Before, only core and oracles were held.
- A module whose tests leave no execution data has nothing to check. JaCoCo skips it without
  failing the build, and the `build` job then fails, naming it. After `verify`, each row reads its
  log. Every module with production code must have `All coverage checks have been met.` there.
- **A check of the log, not a list of settings**, as the mutation job checks the reports of PIT. A
  list in `ThresholdRulesTest` would miss what it does not name. A review found three settings of a
  POM that switch the check off, and `-Dmaven.test.skip.exec=true` was a fourth.
- `-DskipTests`, `-Dmaven.test.skip=true` and the profiles `smoke` and `mutation` switch JaCoCo
  off, as before.
- Review holds the rest, as for mutation: each number against the two-point rule, no threshold
  lowered, and that the `check` execution of the root `pom.xml` reads the two properties.
