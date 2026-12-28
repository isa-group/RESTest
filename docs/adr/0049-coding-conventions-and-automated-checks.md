# ADR-0049: Coding conventions and automated checks

**Status:** Accepted, amended on 17, 22, 23, 24 and 26 December 2026
**Date:** 2026-12-13

## Context

Until this record, the rules of RESTest covered comments only: C1 to C11 of the
[Coding conventions](../code-conventions.md), decided in [ADR-0048](0048-comment-policy.md).

- Nothing said how names are written, how long a method may grow or which simple mistakes are
  refused.
- The build checked none of it.
- `RunCommand.testing` has 113 counted lines and 13 parameters, and no rule said that is too many.
- A module sweep, a change that brings one module to the rules, needs a fixed target: the checks,
  the limits and the exceptions that stay.

The counts below come from `src/main/java` of the eight modules at `cd3f0c20`, 202 files, with
Checkstyle 14.5.0. ADR-0048 counts at `1b3d908c`. No file of `src/main` differs between the two
commits.

| What | Count |
|---|---|
| Files over 1,000 lines | 6 |
| Methods and constructors over 80 counted lines | 9 |
| Methods and constructors over 7 parameters | 9 |
| Methods and constructors over a cyclomatic complexity of 15 | 16 |
| Names over four words, with words counted approximately by capitals | 117 warnings for 106 distinct names, in 46 files |
| Javadoc comments on private declarations | 748 |
| Records with more than 7 components | 13, `GenerationSettings` with 24 |

How each count is made:

- Each uses the check and the setting of [the table below](#the-checks).
- A count at a lower limit, such as the 45 over 40 lines, uses the same check with that limit.
- The records use `RecordComponentNumber` with a maximum of 7.
- The pull request of this record gives the configuration and the command that reproduce every
  count.

## Decision

The rules are C12 to C15, in the section [Code](../code-conventions.md#code) of the Coding
conventions. This record keeps their reasons, the checks of the build, the exceptions and what a
module sweep must reach. The maintainers decided them on 13 December 2026.

### The four limits

**80 lines for a method or a constructor**, blank and comment lines not counted.

- 9 exceed it, among them `RunLoop.run` with 173 lines and `RunCommand.testing` with 113.
- 11 exceed 60, and 45 exceed 40.
- **Reason:** the 9 stand apart, since only 2 more exceed 60. A limit of 40 would flag 45.

**7 parameters for a method or a constructor.**

- 9 exceed it, the longest `RunCommand.explain` with 14.
- 14 exceed 6, and 29 exceed 5.
- **Reason:** 7 holds the 9 longest parameter lists, from 8 to 14. A limit of 5 would more than
  triple the number of findings, to 29.
- Record components are not parameters. A record names each of its values, and reviewers check its
  design.

**A cyclomatic complexity of 15, a `switch` counting 1.**

- 16 exceed it.
- 31 exceed 12, and 49 exceed 10.
- **Reason:** 15 holds the 16 with the most branches. A limit of 10 would more than triple the
  number of findings, to 49.
- A `switch` counts 1, so a `switch` that gives each value its own case counts as one decision.

**1,000 lines for a file.**

- 6 exceed it, the six largest files, each with 1,034 lines or more. The next has 835.
- A limit of 800 would flag 9 files.
- **Reason:** the six stand apart from the rest. The limit is also coarse: it counts every line, the
  license and the comments included, so the limits on methods do the finer work.

### The checks

29 checks are blocking and 1 is advisory. The findings count before the permanent exceptions.

| # | Check | Setting | Findings | Kind | Rule |
|---|---|---|---:|---|---|
| 1 | `AvoidStarImport` | — | 0 | blocking | [C14](../code-conventions.md#c14-simple-mistakes) |
| 2 | `UnusedImports` | — | 3 | blocking | [C14](../code-conventions.md#c14-simple-mistakes) |
| 3 | `NeedBraces` | — | 0 | blocking | [C14](../code-conventions.md#c14-simple-mistakes) |
| 4 | `EmptyStatement` | — | 0 | blocking | [C14](../code-conventions.md#c14-simple-mistakes) |
| 5 | `FallThrough` | — | 0 | blocking | [C14](../code-conventions.md#c14-simple-mistakes) |
| 6 | `EmptyCatchBlock` | some text inside, `\S` | 0 | blocking | [C14](../code-conventions.md#c14-simple-mistakes), [C10](../code-conventions.md#c10-form-limitations-and-what-is-not-allowed) |
| 7 | `EqualsHashCode` | — | 0 | blocking | [C14](../code-conventions.md#c14-simple-mistakes) |
| 8 | `StringLiteralEquality` | — | 0 | blocking | [C14](../code-conventions.md#c14-simple-mistakes) |
| 9 | `OneStatementPerLine` | — | 0 | blocking | [C14](../code-conventions.md#c14-simple-mistakes) |
| 10 | `MultipleVariableDeclarations` | — | 0 | blocking | [C14](../code-conventions.md#c14-simple-mistakes) |
| 11 | `FileTabCharacter` | — | 0 | blocking | [C14](../code-conventions.md#c14-simple-mistakes) |
| 12 | `NewlineAtEndOfFile` | — | 0 | blocking | [C14](../code-conventions.md#c14-simple-mistakes) |
| 13 | Trailing whitespace, `RegexpSingleline` | `\s+$` | 0 | blocking | [C14](../code-conventions.md#c14-simple-mistakes) |
| 14 | `MethodLength` | 80, blank and comment lines not counted | 9 | blocking | [C13](../code-conventions.md#c13-size) |
| 15 | `ParameterNumber` | 7, a method with `@Override` skipped | 9 | blocking | [C13](../code-conventions.md#c13-size) |
| 16 | `CyclomaticComplexity` | 15, a `switch` counting 1 | 16 | blocking | [C13](../code-conventions.md#c13-size) |
| 17 | `FileLength` | 1,000 lines | 6 | blocking | [C13](../code-conventions.md#c13-size) |
| 18–25 | `TypeName`, `MethodName`, `MemberName`, `ParameterName`, `LocalVariableName`, `LocalFinalVariableName`, `RecordComponentName`, `ConstantName` | default patterns | 0 | blocking | [C12](../code-conventions.md#c12-names) |
| 26 | More than four words in a name: a second instance of checks 18 to 24 | words counted approximately by capitals; severity `warning` | 117 | advisory | [C12](../code-conventions.md#c12-names) |
| 27 | Javadoc on a private declaration, `MatchXpath` | the query below | 748 | blocking | [C4](../code-conventions.md#c4-private-members), [C2](../code-conventions.md#c2-types-and-modules) |
| 28 | `InvalidJavadocPosition` | — | 2 | blocking | [C10](../code-conventions.md#c10-form-limitations-and-what-is-not-allowed) |
| 29 | `MissingJavadocType` | `scope=package` | 0 | blocking | [C2](../code-conventions.md#c2-types-and-modules) |
| 30 | `TodoComment` | `TODO` | 0 | blocking | [C10](../code-conventions.md#c10-form-limitations-and-what-is-not-allowed) |

Check 27 finds each Javadoc that stands before a private member or a private nested type.
Checkstyle attaches the comments before a declaration to its modifiers, so the query reads:
`//MODIFIERS[LITERAL_PRIVATE]//BLOCK_COMMENT_BEGIN[COMMENT_CONTENT[starts-with(@text, '*')]]`.

With the three permanent exceptions, the checks report 790 errors and 117 warnings.

### How the build runs them

- Checkstyle runs in the `validate` phase of every build, with no profile to activate.
- It reads `src/main/java` with these checks. Since the amendment of 26 December 2026 it also reads
  `src/test/java` with the checks of tests, which that amendment describes.
- An error fails the build. The warnings of check 26 are printed, and do not.

### Permanent exceptions

Three, all in `restest-gen`. The amendment of 17 December 2026 adds a fourth, in `restest-core`,
and the amendment of 22 December 2026 removes two. Two remain: the complexity of
`DateTimeTemplate.fromLetters(String)` and the length of `Settings.written(SettingKey)`.

| Method | Rule | Finding | Reason |
|---|---|---|---|
| `DateTimeTemplate.fromLetters(String)` | cyclomatic complexity | 45 | a linear tokeniser, with explicit handling of each date and time token |
| `DateTimeTemplate.fromLetters(String)` | method length | 81 lines | keeping the tokeniser together justifies its 81 counted lines |
| `MatchLength.Reading.escape()` | cyclomatic complexity | 18 | explicit recognition of the regular expression escapes it supports |

- Each is a `SuppressionXpathSingleFilter` in the configuration, one per method and rule, with a
  comment that gives its reason. No Java file changes.
- Each names the full path of its file, its class and the signature of its method. An overload, or
  a file of the same name elsewhere, stays checked.
- They remove only what they name: `DateTimeTemplate.fromSample`, complexity 17, stays reported.
- The sweep of `restest-gen` reviews them.
- A new one needs the four conditions of
  [C15](../code-conventions.md#c15-where-the-checks-run-and-exceptions), a new or amending ADR
  among them.

### Temporary exceptions

- One file of suppressions holds one entry per file and rule. No entry names a whole module or a
  line.
- At `cd3f0c20`, 120 entries bring the errors to 0. The 117 warnings stay.
- **Limitation:** an entry also hides a new finding of the same rule in the same file. A new
  method of 200 lines in `RunCommand.java` would pass. Reviewers check for that.
- The file only shrinks. Each module sweep removes the entries of its module and adds none.
- Once every module is swept, the file and its reference in the configuration go.

### Comment rules no check holds yet

This record changes the table under
[C11](../code-conventions.md#c11-existing-comments-and-checks). ADR-0048 expected a build check for
the limits of C5. A check that reads lines as text takes strings and text blocks for comments, so
reviewers keep checking these:

- C5: Javadoc of 10 lines at most; `//` and XML comments of 3 lines at most.
- C5: 100 columns on lines with comment text, in Java and in XML.
- C2: a nested type that is not private, inside a private type, without Javadoc.
- C2: the sentence a `module-info.java` carries on the responsibility of its module.
- C4: Javadoc on an enum constructor written without `private`, which is private all the same.
- Every comment rule in POM files. In tests, every comment rule but C8 and the `TODO` of C10,
  which the checks of tests hold since the amendment of 26 December 2026.
- C8 and C10 in tests: a license header or a Javadoc written with `//` or `///` lines, which the
  check of `/* */` comments does not see.
- C10: whether the reason of an empty `catch` or of a `@SuppressWarnings` holds. `EmptyCatchBlock`
  checks only that some text is there.

### What a module sweep must reach

1. It reviews every production file of the module, including files with no finding and classes
   refactored before.
2. It reviews the meaning and consistency of every name, short ones included, and every name over
   four words.
3. It reviews every comment against C1 to C11, including the rules no check holds.
4. It ends with no temporary exception for the module.
5. In `restest-gen`, it runs the checks without each permanent exception. It removes the exception
   when the code can meet the rule without losing clarity or changing behaviour. An exception that
   stays is justified in its pull request.
6. After the last sweep, the file of suppressions and its reference in the configuration go.
7. Its pull request gives the production files reviewed out of the total of the module: all of
   them.
8. It checks compatibility before it renames a public declaration.
9. A sweep split by package covers the whole module across its parts.

### Copies of code

The build refuses a copy of 100 tokens or more in production code. CPD, the copy-paste detector of
PMD, runs in the build since the amendment of 26 December 2026, on the main and test code of each
module.

## Consequences

- A later change installs the configuration and its 120 temporary entries in the build.
- Each module sweep removes the entries of its module. The sweep of `restest-gen` reviews the three
  permanent exceptions.
- Reviewers check what the build does not: the meaning of names, a new finding that a temporary
  entry hides, and the comment rules above.
- 13 records have more than 7 components and pass the build. Reviewers check their design.

## Alternatives considered

| Alternative | Rejected because |
|---|---|
| A limit on the length of a line of code | C5 already limits the lines with comment text; the amendment of 23 December 2026 adopts one for production code |
| `MissingSwitchDefault`, a `default` in every `switch` | no check tells whether a `switch` already covers every value; reviewers judge it |
| `IllegalCatch`, no broad `catch` | no check tells whether a broad `catch` stands at an isolation boundary; reviewers judge it |
| `MagicNumber`, no bare number | it cannot tell a fact from a tuning decision, and [ADR-0025](0025-settings.md) governs decisions |
| `NPathComplexity`, `ClassFanOutComplexity`, `JavaNCSS`, `ReturnCount`, `BooleanExpressionComplexity` and a limit of nesting depth | simplicity, and little added benefit over the four size limits; any of them can join later with its own count |
| The four optional naming checks: lambda parameters, pattern variables, `catch` parameters and static fields that are not final | simplicity, and little added benefit observed |
| An earlier configuration of 72 checks | rules with no evidence that they matter, and many findings |
| A limit of characters on a name | the length of a name is judged in words, not characters |
| A profile of its own for the checks | a profile nobody activates holds nothing; hence `validate` |
| Exceptions written in Java with `@SuppressWarnings` | the configuration keeps the Java unchanged |
| Temporary exceptions by module | an entry would hide any new finding in the whole module |

## Amendment (17 December 2026): a fourth permanent exception

**Date:** 2026-12-17

| Method | Rule | Finding | Reason |
|---|---|---|---|
| `Settings.written(SettingKey)`, in `restest-core` | method length | 137 lines | a table that gives each of the 107 settings its text, one `case` for each |

- **What it does.** A setting is found by its name, and its value is written as text. No `case`
  depends on another, so the length comes from the number of settings.
- **Only the length needs an exception.** The `switch` counts 1 in the cyclomatic complexity.
- **It grows by one `case` for each new setting.** The exception sets no other limit, so reviewers
  check that the method stays a table.
- **The tests caught all 5,490 cases in which a setting read another setting's value.** Every pair
  of settings of the same type was exchanged in `written`, and each setting was also given the value
  of the other.
- The sweep of `restest-core` reviews it, as the sweep of `restest-gen` reviews the other three.

| Alternative | Rejected because |
|---|---|
| An accessor beside each entry of `SettingKey` | it moves the repetition to the catalogue: the two files lose 14 lines of the 1,163 they had before `from` was split |
| Reflection on the components of the records | it would be the first in production code, and a native image needs configuration for it; it saves 121 lines |
| One method for each group, as `Settings.from` has | nine methods and one more `switch` to choose among them, for a table that reads from top to bottom |

## Amendment (22 December 2026): two exceptions of `restest-gen` go

**Date:** 2026-12-22

The sweep of `restest-gen` ran the checks without each of its three permanent exceptions, as item 5
of "What a module sweep must reach" asks.

| Method | Rule | Before | After | Exception |
|---|---|---|---|---|
| `MatchLength.Reading.escape()` | cyclomatic complexity | 18 | 9 | goes |
| `DateTimeTemplate.fromLetters(String)` | method length | 81 lines | 77 lines | goes |
| `DateTimeTemplate.fromLetters(String)` | cyclomatic complexity | 45 | 43 | stays |

- **`escape`** compared the escaped letter with ten letters, one by one. It now looks the letter up
  in one string, as `DateTimeTemplate` does with its separators.
- **`fromLetters`** counted the digits of a fraction in a loop of its own. That loop is now a
  method of its own, which brings the length under 80.
- **The complexity of `fromLetters` stays.** It reads a template from left to right, with one
  branch for each token of a date or a time. The order of the branches decides what a token means:
  `mm` is the month before an hour, and the minutes when it is the first pair after it. Split into
  four methods, for dates, times, zones and other text, that order would be spread over the four.
- **`fromSample`**, whose complexity of 17 a temporary entry hid, checks the ranges of a date in a
  method of its own, which brings it to 12.
- `escape`, `fromLetters` and `fromSample` give the same answers as before for the same input. The
  pull request shows the evidence.
- Two permanent exceptions remain: the complexity of `fromLetters`, and the length of
  `Settings.written(SettingKey)` in `restest-core`, which the amendment of 17 December 2026 adds.

## Amendment (23 December 2026): a limit on a line of code

**Date:** 2026-12-23

C5 limits the lines with comment text to 100 columns. Nothing limited a line of code.

- **The build refuses a line of production code over 120 columns,** with `LineLength`, in the
  `validate` phase like the other checks. It is blocking, and has no exception. Like the default of
  `LineLength`, it skips the `package` and `import` lines.
- At `e4cd3e82`, 83 lines of production code are over 100 columns, and none is over 120.
- **Reason:** a limit that keeps every line of code as it is today, without reflowing any. A limit
  of 100 would flag the 83.
- The 100 columns of comment text stay with reviewers, as "Comment rules no check holds yet" says:
  `LineLength` reads lines as text, so it cannot tell a line with comment text from one without.
- The temporary exceptions and their file are gone since #496, so the new check starts with none.

## Amendment (24 December 2026): the rules for test code

**Date:** 2026-12-24

**C12 to C15 now bind tests.** The new rule [C16](../code-conventions.md#c16-tests) says how,
and where a test method differs. Until this amendment, no rule said which of C12 to C15 binds a
test, and the build checked none of them in tests. The maintainers decided each rule on
24 December 2026, from the counts below.

The counts come from `src/test/java` of the nine modules at `9d14b0f8`.

| What | Count |
|---|---|
| Test files | 240, with 68,551 lines, 52,327 of them lines of code |
| Test methods | 2,462: 2,452 named in `snake_case`, 2,447 with a `@DisplayName` |
| Of the 2,447 pairs of a method name and a `@DisplayName`, those that share almost no word | 769; 15 have the same words in the same order |
| Of the 2,447 `@DisplayName` texts, those over 100 characters | 421 |
| Of the 2,462 test names, those over four words | 2,124, with a median of 7 |
| Lines of code over 120 columns | 42: 22 in a `@DisplayName`, 9 in a text block that copies the output of a tool, 11 other code |
| Methods over 80 lines | 5: 3 tests, 2 support methods |
| Methods over 7 parameters | 2: a parameterised test with 9, a support method with 10 |
| Methods over a complexity of 15 | 1, a support method with 19 |
| Unused imports | 4 |
| Names of the wrong form, besides the `snake_case` of tests | 4, 2 of them support methods named in `snake_case` |
| Files over 1,000 lines | 8, the largest `RunLoopTest` with 2,253 |
| Of the 2,462 test methods, those over a complexity of 5 | 16, the highest with 10; 54 over 3, 110 over 2, 323 over 1 |
| Of the 2,462 test methods, those that call `Thread.sleep`, catch an exception, or loop | 6, 16 and 234 |
| `Thread.sleep` calls in test code | 13: 6 in test methods, 7 in support code |
| Copies of 100 tokens or more | 20, with 342 duplicated lines in 19 files |
| Copies of 60 tokens or more | 103, with 1,363 duplicated lines in 57 files |

### The decisions

- **C14, the forms of C12, the 120 columns of C5 and the limits of C13 bind test code as
  production code,** except the two limits a test method has of its own, below. Reason: a long
  line, a long method or a simple mistake reads as badly in a test. The checks report 58 findings,
  22 of them on a `@DisplayName` that goes anyway.
- **1,000 lines for a test file, as in production.** Reason: the reasons of the limit in
  production hold in tests. 8 files exceed it.
- **A test method is named in strict `snake_case`, with no warning for more than four words, and
  a parameterised test has no limit of parameters.** Lowercase words and digits, acronyms in
  lowercase, a symbol written as words. Reason: 2,452 tests already use `snake_case`, a sentence
  needs more than four words, and each parameter is a column of the data.
- **A test name takes the words of the code,** as ADR-0052 gives them, and a protected name keeps
  its word. Reason: a test name is an identifier.
- **A complexity of 5 at most in a test method, stricter than the 15 of production.** A loop
  counts toward it, and each assertion inside a loop names its item. Reason: 16 of 2,462 exceed
  it. A test that branches asserts different things in different cases.
- **No check of the build for sleeping or catching. A test does not sleep where a clock the test
  moves can replace the wait,** even when the code under test must first take that clock.
  Reviewers watch every wait. Reason: a check cannot tell a wait a clock can replace from one it
  cannot, and a clock the test moves makes the test fast and exact.
- **100 tokens for a copy, as in production.** Reason: 20 copies. Smaller copies are mostly the
  set-up of a case with its own data, which reads better where it is.
- **The method name alone names a test, as a concise sentence that states the expected
  behaviour.** `@DisplayName` goes from every test method and nested class. A nested class is
  named in `PascalCase` after what the group tests. Reason: CI, Surefire and PIT already print the
  method name, one name cannot drift, and the build can hold it. JUnit shows it with spaces for
  underscores, from one line of `junit-platform.properties` in each module.
- **A new test meets C16 from the start, with no `@DisplayName`, even in a class not yet brought
  to C16. An existing test that a change only edits need not be renamed.** Reason: a new
  `@DisplayName` is debt that a later change removes. The IDE shows such a class with two kinds of
  name until then.

The change that adds the checks of tests installs them and that file. Later changes, one for each
module, rename the 2,447 tests that carry a `@DisplayName` and remove about 3,000 lines of
annotations.

| Alternative | Rejected because |
|---|---|
| Lines in a text block exempt from the 120 columns | 9 fewer findings, and `LineLength` reads text, so it cannot tell such a line apart |
| 1,500 lines for a test file | 5 files of 1,041 to 1,178 lines would pass, and 3 would still exceed it |
| No limit of length for a test file | 8 files of 1,041 to 2,253 lines would stay as they are |
| `lowerCamelCase` for test methods | 2,452 renames of test methods, with no gain in reading |
| A complexity of 15 in a test method, as in production | no test exceeds it, so it holds nothing |
| No `if` or `switch` in a test method | 85 findings, most of them a loop that skips an item of a corpus, which is not a branch over what is asserted |
| The build refuses `Thread.sleep` in a test | 13 calls, 6 in test methods and 7 in support code, and a check cannot tell a wait a clock can replace from one it cannot |
| 60 tokens for a copy in tests | 103 copies, most of them the set-up of a case with its own data |
| Both names: the method a short label, `@DisplayName` the sentence | no check can hold the two in step, so they drift again with each new test |
| `@DisplayName` alone, the method name free | CI then prints a label nobody reviews |
| A new test follows its class, with a `@DisplayName`, until the class is brought to C16 | each such test adds a `@DisplayName` that a later change removes |

### How each count is made

The pull request of this amendment gives the scripts and the commands that reproduce every count.

- **The checks:** Checkstyle 14.5.0 with `config/checkstyle/checkstyle.xml`, run on
  `src/test/java` of the nine modules.
- **Test methods:** the methods with a test annotation, written plainly or fully qualified, read
  from source.
- **The complexity of each test method:** Checkstyle with `CyclomaticComplexity` at a maximum of 1,
  a `switch` counting 1. The finding on each test method gives its complexity.
- **The copies:** CPD 7.17.0, one analysis per module, at 100 and at 60 tokens. The duplicated lines
  of a copy are its lines times its occurrences after the first.
- **The names:** each test method and its `@DisplayName`, with a text split over several lines
  joined. Two names share almost no word when neither holds every word of the other and fewer
  than a fifth of the words of the two are in both. A count that reads only a `@DisplayName` on
  one line finds fewer pairs.
- **Lines of code:** lines that are neither blank nor comment.
- **Sleeping, catching and looping:** `Thread.sleep`, a `catch` and a loop, read in the body of
  each test method.

## Amendment (26 December 2026): the checks of tests

**Date:** 2026-12-26

The amendment of 24 December 2026 decided the rules for tests, C16, and C8 forbids Javadoc and block
comments in them. No check of the build read a test. The build now checks tests with Checkstyle,
runs CPD on all code, and lets the findings of today pass through lists that only shrink. The
maintainers decided each point on 26 December 2026.

The counts come from `src/test/java` of the nine modules at `d01a6a95`, 239 files, with Checkstyle
14.5.0 and CPD 7.17.0.

| What | Count |
|---|---|
| Errors of the checks of tests, `@DisplayName` aside | 85 in 44 files |
| Of those, lines over 120 columns | 42 in 19 files |
| Of those, test methods over a complexity of 5 | 16 in 12 files |
| Of those, files over 1,000 lines | 8 |
| Of those, methods over 80 lines | 5 |
| Of those, unused imports | 4 |
| Of those, test methods not in `snake_case` | 4, all in `DocumentedRunTest` |
| Of those, names of another wrong form | 4: 2 support methods in `snake_case`, 1 constant, 1 local variable |
| Of those, a support method over 7 parameters, and one over a complexity of 15 | 1 and 1 |
| Of those, Javadoc, block comments and `TODO` | 0 |
| Warnings for a name of more than four words | 117 |
| `@DisplayName` | 2,566 in 202 files |
| Copies of 100 tokens or more, per module, main and test code together | 20, with 334 duplicated lines, in 19 files, all of them tests |
| Of those, copies that touch production code | 0 |

### The decisions

- **The checks of tests are a file of their own, `config/checkstyle/checkstyle-tests.xml`, run by
  a second execution of Checkstyle on `src/test/java`.** `checkstyle.xml` stays as it is. A check
  both files have is written twice, with the same settings, and `TestCheckRulesTest` fails when
  they differ. Reason: a change to the rules of tests never touches the configuration of
  production code.
- **Four of the checks that depend on a test annotation are written twice, one copy for test
  methods and one for support methods; the limit of parameters is written once, and silenced on
  a `@ParameterizedTest`.** A `SuppressionXpathSingleFilter` reads whether a method carries
  `@Test`, `@ParameterizedTest`, `@RepeatedTest`, `@TestFactory` or `@TestTemplate`, plainly or
  fully qualified, and silences a check on the methods it does not govern. Reason: Checkstyle can
  then hold the name, the warning, the parameters and the complexity of a method by what it is,
  in `validate`.
- **Any `/* */` comment in tests is refused,** Javadoc and license headers included, with
  `MatchXpath` on `BLOCK_COMMENT_BEGIN`. Checkstyle gives that token to a real comment only, never
  to a slash and a star in a string, a text block or a line comment.
- **A `@DisplayName` is refused now,** on a method or a class, plainly or fully qualified. The
  2,566 of today pass through the lists until the changes that rename the tests remove them.
  Reason: a new test meets C16 from the start, as the amendment of 24 December 2026 decided.
- **CPD reads production and test code together, per module, and refuses a copy of 100 tokens or
  more.** It makes the section on copies above true, and production code has none today.
- **The findings and copies of today are temporary exceptions, one per finding and per copy,
  which only shrink.** The findings are in `config/checkstyle/exceptions-in-tests/`, one file per
  module, so that each module reads only its own; the copies are in
  `config/cpd/copies-in-tests.txt`. One temporary exception is one line. No new one is ever
  added or approved, unlike a permanent exception. CI refuses a line the base of a pull request
  does not have as many times. Reason: a pull request can delete temporary exceptions, and cannot
  add one, even in place of another.
- **JUnit shows the method name with spaces for underscores,** from
  `junit-platform.properties` in each module. A `@DisplayName` still wins. The Surefire reports,
  the console output of a failure and the `mutations.xml` of PIT name the same methods as without
  it.

| Alternative | Rejected because |
|---|---|
| One file of checks, with filters by path for tests | every change to the rules of tests would touch the configuration of production code |
| An ArchUnit rule for the rules that depend on a test annotation | it cannot compute a complexity, and runs only in the full build |
| Reviewers alone for those rules | the build could hold them |
| The limit of parameters lifted for the five test annotations | C16 lifts it for a parameterised test only |
| `@DisplayName` left to reviewers until every test is renamed | each new test could add one that a later change removes |
| CPD on test code only | production code would keep no check of copies, against the section on copies |
| Entries checked only by the guard test | a pull request could add a finding with its entry |
| One entry per file and rule | an entry would hide any new finding of the rule in its file |
| CI comparing the number of entries | a pull request could remove three entries and add two |
| One list of findings for all modules | each module read all 2,651 entries: with Checkstyle alone, a warm `validate` took about 8.3 s on one machine, and 4.9 s with one list per module |
| The warnings of tests in a third file, run by a third execution with no list | the warnings came out the same, but `validate` took 4.3 s warm, from 5.6 s, and 11.1 s cold, from 9.2 s: too little for a third file and execution |

### What counts as the same exception

A temporary exception names the identity of a finding, which moving code by some lines does not
change:

- **A finding of a check of the syntax tree:** the file, the check, and the path to its element by
  the names of its classes, method, field or import, as Checkstyle writes it with `-g`. Renaming
  the element, or moving it to another class, makes a new identity, so whoever renames it fixes
  it.
- **A line too long:** the file and the length that the message gives, such as `(found 188)`.
- **A file too long:** the file.
- **A copy:** the file of each of its places, named by its package and name, such as
  `io.restest.gen.DictionariesTest.java` twice for a copy inside that file. A third place of the
  same code adds a name to the line of its copy. A second copy between the same files repeats the
  line. CPD in the build reads a line as the set of its files, and the extension stays so that its
  match by substring cannot take `FooTest` for `FooTestSupport.java`.

### What each place catches

| Place | Catches | Misses |
|---|---|---|
| `./mvnw validate`, in every module | a finding whose identity the list of its module does not name; a copy between files no line names | a second finding of an identity already named; a second copy between the same files |
| `./mvnw verify`, `TemporaryExceptionsTest` in `restest-arch-tests` | lists that differ from the findings and copies of today, counted with repeats: a second finding or copy of a named identity, an entry with nothing left to name, a list with no entry | an entry added with its finding |
| CI, on each pull request | an entry the base of the pull request does not have as many times: an entry added, or put in place of another | nothing in the lists; a change to the configuration of the checks, which review holds |

**What none catches:**

- A new finding with the same identity as one fixed in the same pull request. A line of 188
  characters fixed and another of 188 added in the same file pass, as does a copy between two
  files removed and another between the same two added. An element of the same name, such as an
  overloaded method, shares its identity too.
- A finding or copy that gets worse and keeps its identity: a longer file or method, a higher
  complexity, a longer copy. An identity names the element, not its size. `RunLoopTest`, with
  2,253 lines, can grow without any check failing.

Reviewers check both.

**The limit of the test annotations:** a method under an annotation of RESTest that carries
`@Test` would be held as a support method. There is none today.

**The end of the lists:** when the last temporary exception goes, the lists go, and with them the
step of CI and `TemporaryExceptionsTest`, with the two filters of `checkstyle-tests.xml` that read
the lists. The rules and `TestCheckRulesTest`, with the test on planted files and the comparison
of the checks both files share, stay.

### How each count is made

The pull request of this amendment gives the scripts and the commands that reproduce every count.

- **The errors and warnings:** `checkstyle-tests.xml` without its lists, run on `src/test/java` of
  the nine modules.
- **The copies:** CPD, one analysis per module on `src/main/java` and `src/test/java` together, at
  100 tokens. The duplicated lines of a copy are its lines times its occurrences after the first.
- **The time of `validate`:** three rounds of one run after `./mvnw clean` and two runs after it,
  before and after the change, on one machine.

### Consequences

- A new test meets C8 and C16 in `./mvnw validate`, which names the file, the line and the rule.
- `./mvnw validate` takes longer: one more pass of Checkstyle, which reads the list of each module,
  and one of CPD. On one machine, a warm run takes about 5.6 s, from 1.6 s, and a run after
  `./mvnw clean` 9.2 s, from 3.4 s. Checkstyle checks a file with a warning again on every build,
  and the entries of its file make that slower.
- Each change that fixes a finding of the lists deletes its temporary exception, as
  `TemporaryExceptionsTest` asks.
