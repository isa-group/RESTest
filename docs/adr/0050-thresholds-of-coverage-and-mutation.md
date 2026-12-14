# ADR-0050: Thresholds of coverage and mutation: global in the parent POM, an exception per module, never lowered

**Status:** Accepted
**Date:** 2026-12-14

## Context

Until this record, each threshold was written in the POM of its module:

- JaCoCo's 90% of lines and 85% of branches, in `restest-core` and `restest-oracles`.
- PIT's 85% of mutants killed, in `restest-oracles` only, scored by one step of the build row on
  `ubuntu-latest` with Java 25.

PIT measured the other modules, and nothing stopped their scores from falling. A refactoring could
weaken the tests of core and every build would stay green. No rule said how a threshold is chosen,
when it may change, or which modules must have one.

PIT counts a mutant as killed when a test fails, when it times out and when it runs out of memory.
A slower machine times out more mutants, so the same code scores a few mutants apart from one run to
another: core scored 1,414, 1,415 or 1,416 of 1,666 in seven runs, on a laptop and in GitHub
Actions.

## Decision

### Global thresholds

- The parent POM holds the global thresholds: 90% of lines, 85% of branches, 85% of mutants killed.
  The mutation threshold is the property `mutation.threshold`.
- JaCoCo answers for coverage, PIT for mutation. Coverage keeps its thresholds in the two modules
  for now, and moves to the parent POM under this policy in a later change.

### An exception per module

- A module inherits a global when it measures at least the global plus two points.
- Otherwise its POM overrides the property with its exact score minus two points, rounded down:
  `floor(killed / total × 100 − 2)`. Only the result of the subtraction is rounded: 1,414 of 1,666
  is 84.87%, and gives 82.
- A higher threshold that exists already is kept.
- Values are static, written in the POM. No threshold goes down. An exception rises, or goes as soon
  as its metric reaches the global plus two points, one metric at a time.
- The two points absorb the few mutants a score moves between runs, so a threshold fails on a real
  loss of testing.

### The measure that sets a threshold

- A run on a laptop and a run in GitHub Actions, on the same commit. The lower exact score sets the
  threshold.
- A difference over one point between the two is explained before the threshold is set, timeouts
  first.
- Both runs are needed only when a threshold is set or raised, never on every run.

### How each tool compares a score

- PIT computes `killed × 100 / total`, rounds it half up to `thresholdPrecision` decimals, and
  passes when the result is at least the threshold. The parent POM sets `thresholdPrecision` to 2;
  with PIT's default of 0, 84.50% would pass 85.
- JaCoCo compares the exact covered ratio with its minimum.

### Modules out of a global

Three kinds:

1. **A numeric exception**, as above.
2. **A module excluded for cost.** Its POM sets `skipPitest`, with the reason and the condition that
   ends the exclusion, and `ThresholdRulesTest` names it in `EXCLUDED_FOR_COST`. It comes in when
   the slowest of three consecutive runs of its leg in GitHub Actions stays within 15 minutes.
3. **A module with no production code.** PIT leaves it out by itself, saying "Project has either no
   tests or no production code". `restest-arch-tests` is one.

| Module | Excluded because |
|---|---|
| `restest-gen` | Its leg took 15 min 31 s in one run in GitHub Actions, and was cut at 30 minutes in another. A runner has 4 vCPU on 2 physical cores and 16 GB; under PIT on 4 threads its tests run 5 to 6 times slower there than on a laptop, bound by the processor. Gen has 2,707 mutants and runs about 12 tests for each |
| `restest-exec` | Its tests wait in real time: 8 min 53 s on 12 threads on a laptop, with 34 of 241 mutants in timeout |
| `restest-cli` | `RunLoopTest` alone waits over 80 s in real time, and PIT may run it again for every mutant it covers. Not measured |

### The cost of the gate

- In CI, one leg per gated module scores that module once, beside the build rows. A first job lists
  the gated modules from the tree, and a last one, "Mutation score", passes only when every leg
  passed. That last job is the required check.
- The slowest leg takes at most 15 minutes, with 10 as the target.
- The legs have a safety timeout of 20 minutes, a separate number. It frees a run that hangs, and
  lets a leg slightly over the limit end, so that it can be measured.

### Scoring one module by hand

The two steps of a leg, as one command, against a local repository of their own:

```bash
./mvnw install -DskipTests -pl <module> -am \
    -Dmaven.repo.local=target/mutation-repository -Dmaven.repo.local.tail="$HOME/.m2/repository" \
  && ./mvnw -Pmutation verify -pl <module> -DskipPitest=false \
    -Dmaven.repo.local=target/mutation-repository -Dmaven.repo.local.tail="$HOME/.m2/repository"
```

- The first step installs the module and the modules it depends on into
  `target/mutation-repository`. The second scores the module alone. Maven reads the libraries from
  `~/.m2/repository` and writes nothing there.
- `-DskipPitest=false` scores a module excluded for cost. Gen is held to its 81; exec and cli to the
  global 85, which exec fails today, at 194 of 241, 80.50%.
- `./mvnw clean` at the root removes `target/mutation-repository`. The second step alone would then
  score the module against whatever RESTest of that version `~/.m2/repository` holds, so the two
  steps always run as one command.
- `./mvnw -Pmutation verify -pl <module> -am -DskipPitest=false` is shorter, but scores every module
  upstream too, gated or excluded. For cli that includes exec, where the build stops today.

### What holds the policy

- `ThresholdRulesTest` reads the POM files. It fails when a module POM configures PIT beyond
  `coverageThreshold`, or binds it with `<executions>`; sets a `mutation.threshold` that is not a
  number, or not under the global; skips PIT with production code, outside `EXCLUDED_FOR_COST`; or
  sets either property in a profile. It also fails when a module of `EXCLUDED_FOR_COST` no longer
  skips PIT. It copies no threshold into Java.
- Each leg fails when its module left no report, which catches a module PIT skipped through a
  property of its own, such as `skipTests`.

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

No difference reaches one point. The gated legs took from under 2 minutes, for store, oracles and
report, to 7 min 14 s, for core.

## Consequences

- A pull request that weakens the tests of core, spec, report, store or oracles fails "Mutation
  score". Before, only oracles was held.
- Every threshold has one place and one rule, and the build refuses a POM that breaks the rule.
- `./mvnw verify` runs no PIT, as before.
- Each pull request pays one runner for each gated leg, besides the build rows.
- Gen, exec and cli have no mutation gate until each meets its condition. Their tests and JaCoCo
  stay as they are.
- A pull request whose CI ran before "Mutation score" became a required check needs a new push or
  an update of its branch. A revert of this change needs the check removed from the protection of
  `master` first.

## Alternatives considered

- **One threshold for every module.** It either lowers the 85 of oracles, which `AGENTS.md` forbids,
  or sits far under what most modules measure.
- **The exact score as the threshold.** A score moves by a few mutants between runs, so the build
  would fail on noise.
- **A threshold that follows each run upwards by itself.** A number that changes without a commit is
  not reviewed.
- **One job for the whole reactor.** It was cut by its timeout of 20 minutes while scoring gen, and
  a failure in core hid every module built on it.
- **Leaving the slowest tests of gen out of its score.** It saved a third on the laptop and 6% in
  GitHub Actions, and weakens what is measured.
- **A list of PIT's parameters in the test.** It would grow with each version of PIT; the check of
  each leg's report catches a module skipped by any of them.
