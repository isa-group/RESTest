# ADR-0048: Keep comments concise and necessary

**Status:** Accepted, amended on 26 December 2026; its build checks of C5 changed by ADR-0049
**Date:** 2026-12-12

## Context

Until this record, `AGENTS.md` held the only rule on comments, under "Javadoc comments":

- every class explains what it is for when testing a REST API, and how it relates to other
  classes;
- in plain language a non-programmer could follow, without technical jargon;
- Javadoc refers to nothing but other code, through `{@link}`;
- nothing on length, or on where a comment goes.

The counts below come from `src/main/java` of the eight modules at `1b3d908c`:

| What | Count |
|---|---|
| Lines of code | 22,294 |
| Lines of comment, license headers left out | 14,122: 0.63 per line of code |
| Lines of license headers | 3,030: 15 in each of 202 files |
| Javadoc comments | 1,922, with 9,120 lines of text |
| of which on types | 351, with 4,200 lines of text, a median of 9 |
| of which on types and mentioning "API" | 177: 170 as API or APIs, 7 only in OpenAPI |
| of which on private declarations | 748, with 2,461 lines of text |
| of which over 3 lines of text | 766 |
| of which over 10 lines of text | 196 |
| Groups of `//` lines over 3 lines of text | 102 of 493 |
| Records whose Javadoc is over 10 lines of text | 54 of the 167 records with Javadoc |
| Lines with comment text over 100 columns | 638 |

In the 10 POM files, 34 of the 56 XML comments are over 3 lines of text. 15 hold a line over 100
columns, 18 lines in all.

Test code, in `src/test/java` of the nine modules, carries 947 Javadoc comments: 215 on types, 449
on methods and constructors, and 283 on fields. 151 of its lines with comment text are over 100
columns.

How each count is made:

- A line of code is a non-blank line that is neither license nor comment.
- A line of comment is a line that a comment spans, delimiters included.
- A line of text is a line of a comment with words in it. It excludes delimiters and empty lines.
- Strings and text blocks do not count as comments.
- A Javadoc counts for the declaration that follows it.
- Consecutive `//` lines, each on a line of its own, form one group. Grouping across blank lines,
  as C5 does, gives the same 102.
- A line with comment text holds text of a comment, alone or after code. Its width includes the
  indentation. License headers do not count.
- The width of an XML comment counts on every line it spans, the `<!--` line included.
- The 748 on private declarations are 696 on private members, with 2,279 lines of text, and 52 on
  private nested types, with 182. The pull request of this record,
  [#455](https://github.com/isa-group/RESTest/pull/455), gives the tool, the procedure, and why a
  first count gave 750.

A build check and a rewrite of the comments both need a rule first.

## Decision

The rules are on one page, [Coding conventions](../code-conventions.md#comments), numbered from C1.
`AGENTS.md` sends every contributor there before a comment is written or changed. This record keeps
the reasons and representative examples. The maintainers decided the rules on 12 December 2026.

The table gives the benefit of each rule, and its cost where one exists. The counts describe the
code. They do not show that a given comment is surplus.

| Rule | Benefit | Cost |
|---|---|---|
| [C1. Reader](../code-conventions.md#c1-reader) | the manual explains API testing once, not each class | a reader new to API testing reads the manual first |
| [C2. Types and modules](../code-conventions.md#c2-types-and-modules) | each type that is not private states its purpose; one rule is simple to check | one sentence to maintain on each type that is not private |
| [C3. Non-private members](../code-conventions.md#c3-non-private-members) | the consumer gets what the signature omits, without repetition | each member requires a judgement of what its consumer needs |
| [C4. Private members](../code-conventions.md#c4-private-members) | no second description of private code to maintain | an editor shows no documentation on hover for a private member |
| [C5. Length and exceptions](../code-conventions.md#c5-length-and-exceptions) | short comments reduce reading and maintenance effort; two limits are simple to check | a longer contract needs an approved exception |
| [C6. Wording and claims](../code-conventions.md#c6-wording-and-claims) | review can verify each claim and reject a comment that excuses a shortcut | each claim needs checking |
| [C7. Links](../code-conventions.md#c7-links) | Javadoc links to a specification instead of repeating it, and reads without the ADRs | Javadoc cannot point to the ADR behind a choice |
| [C8. Tests](../code-conventions.md#c8-tests) | no test comments to keep in step with the assertions | a test name must state its case |
| [C9. POM files](../code-conventions.md#c9-pom-files) | comments only where the build does something unusual | — |
| [C10. Form, limitations and what is not allowed](../code-conventions.md#c10-form-limitations-and-what-is-not-allowed) | one form for each kind; git keeps the history, and an issue keeps a task | a task is read in the issue, not beside the code |
| [C11. Existing comments and checks](../code-conventions.md#c11-existing-comments-and-checks) | each change keeps its own comments accurate; a build check leaves review to judgement | untouched comments may remain non-compliant until a later [sweep](../code-conventions.md#c11-existing-comments-and-checks) |

### Examples

Representative examples of placement, length, wording, claims and a known limitation.

- Each "before" is copied from the code at `1b3d908c`.
- Each "after" keeps only claims checked against the code, the tests or a specification, within the
  limits of C5. Shortening keeps the contract.
- No comment in the code changes with this record.

#### Placement: a type

Before, in `restest-cli/src/main/java/io/restest/cli/BudgetDuration.java`, 9 lines of text above
15 lines of code, package and imports left out:

```java
/**
 * Reads the length of time a person typed after {@code --budget}.
 *
 * <p>How long to spend testing an API is the one number every run needs, and it is written the way
 * people write lengths of time: {@code 30s}, {@code 5m}, {@code 2h}, {@code 500ms}. That spelling
 * is not this class's own - it is {@link LengthOfTime}, which reads every length of time RESTest
 * accepts anywhere, so that a timeout somebody sets and a budget somebody types are written the
 * same way and neither has to be explained twice.
 *
 * <p>What is this class's own is the one thing a budget asks that a length of time does not: it
 * cannot be zero or negative. A run that is over before it starts sends nothing, and silently
 * accepting that would produce an empty report rather than an explanation.
 */
final class BudgetDuration implements ITypeConverter<Duration> {
```

After, 1 line. The reader knows Java, picocli and the terms of RESTest (C1, C2):

```java
/** Parses {@code --budget} as a positive duration using {@link LengthOfTime}. */
final class BudgetDuration implements ITypeConverter<Duration> {
```

#### Placement: a private member

Before, the field `insert` in
`restest-store/src/main/java/io/restest/store/SqliteInteractionStore.java`:

```java
    /** Made once and used for every interaction, rather than built again for each one. */
    private final PreparedStatement insert;
```

After, no comment (C4). The constructor prepares the statement once. Each insert reuses it. The
comment adds no information:

```java
    private final PreparedStatement insert;
```

#### Placement: a test

Before, the class comment of
`restest-cli/src/test/java/io/restest/cli/ABrokenRunAnswersFourTest.java`, 13 lines of text:

```java
/**
 * A run in which RESTest itself lost part of its own work answers 4, the number that says the tool
 * went wrong, and never the 0, 1 or 3 that say something about the API.
 *
 * <p>Two things can go wrong on RESTest's side while the API answers perfectly well. The part of
 * the tool that sends a request can fail on the thread the request is sent on - running out of
 * memory while it reads an enormous reply, say - and then nothing comes back for that request at
 * all. And the part that hides a key the run was handed can fail to pick it out of an exchange, and
 * keep that exchange with nearly everything in it blanked. Either way every report is missing
 * something, so finding nothing wrong - or finding faults, or finding nobody at the address - is
 * not an answer the run is in a position to give.
 *
 * <p>The API here is a stand-in that answers every request; what breaks is a stand-in for the
 * sending part of the tool, wrapped around the real one, that fails the way the real one does when
 * it breaks. The failure is a stack that ran out rather than memory that ran out, which is the same
 * kind of failure and one the test framework does not treat as the end of every test.
 */
class ABrokenRunAnswersFourTest {
```

After, no Javadoc: the test names and assertions state the cases (C8). A `//` explains the choice of
`StackOverflowError`, where the test throws it:

```java
class ABrokenRunAnswersFourTest {
```

```java
                    // Stands in for OutOfMemoryError, which JUnit treats as unrecoverable.
                    throw new StackOverflowError(said != null ? said
```

#### Placement: a member that is not private

Before, `BudgetDuration.parse` in `restest-cli/src/main/java/io/restest/cli/BudgetDuration.java`,
package-private, which `BudgetDurationTest` calls:

```java
    /**
     * The length of time the text describes, which has to be one a run can be given.
     *
     * @param value what was typed, for instance {@code 30s}
     * @return that length of time
     * @throws IllegalArgumentException if the text is not a length of time, or is not a positive one
     */
    static Duration parse(String value) {
```

After, 2 lines. The consumer needs the exception, which the signature does not express (C3). The
`@param` and the `@return` add nothing (C6):

```java
    /**
     * Parses a duration such as {@code 30s}.
     *
     * @throws IllegalArgumentException for invalid or non-positive durations
     */
    static Duration parse(String value) {
```

#### Length: a contract that stays

Before, `HttpEngine.close` in `restest-core/src/main/java/io/restest/core/exec/HttpEngine.java`:

```java
    /**
     * Releases the connections and threads the engine is holding.
     *
     * <p>Closing does not throw, and closing twice is harmless. Requests still in flight are given
     * no special treatment: a caller that wants their answers waits for them first. A request handed
     * over and still waiting to be sent is not sent: it comes back as one that never went out.
     */
    @Override
    void close();
```

After, 4 lines. The method overrides `AutoCloseable.close` and changes its contract, so its Javadoc
stays (C3). It states what the consumer receives, in the terms of the interface. Each sentence
matches `OkHttpEngine.close`:

```java
    /**
     * Releases connections and threads without waiting for in-flight requests.
     * Requests still awaiting dispatch complete with a transport failure.
     * Await pending responses before closing if needed.
     * Repeated calls have no effect. Closing does not throw.
     */
    @Override
    void close();
```

#### Length: an implementation note

Before, 7 lines of `//` in
`restest-gen/src/main/java/io/restest/gen/RandomTestCaseGenerator.java`:

```java
        // Built directly rather than asked for by the name of an algorithm. The better-sounding
        // names - L64X128MixRandom and the rest of that family - are only compulsory from Java 23
        // on. On 21 and 22 they live in a separate, optional module, jdk.random, which the official
        // eclipse-temurin JRE images for those two releases do not carry, and neither does anything
        // jlink produces unless it is asked. Since 21 is the oldest release this tool supports,
        // asking by name means the tool cannot start on the oldest runtime it promises to run on.
        // This one is in java.base on every release, which every runtime has by definition.
        this.random = new SplittableRandom(seed);
```

After, 1 line. The constraint and its consequence stay. The code already names the generator chosen;
the history of the alternatives, the images and jlink go:

```java
        // L64X128MixRandom fails without jdk.random, an optional module on Java 21 and 22.
        this.random = new SplittableRandom(seed);
```

#### Length: a POM comment

Before, in the root `pom.xml`, 4 lines of text:

```xml
                        <!--
                          A key left in RESTEST_AUTH on the machine running the build would be read
                          by every test that starts the command, and change what those tests send -
                          or have them refuse to start. The tests that are about that variable hand
                          the command an environment of their own instead.
                        -->
                        <excludedEnvironmentVariables>RESTEST_AUTH</excludedEnvironmentVariables>
```

After, 2 lines. The reason for the exclusion stays; its possible consequences go (C9):

```xml
                        <!--
                          Prevent local credentials from affecting CLI tests.
                          Tests of RESTEST_AUTH supply their own environment.
                        -->
                        <excludedEnvironmentVariables>RESTEST_AUTH</excludedEnvironmentVariables>
```

#### Wording

Before, the enum `Statement` nested in
`restest-core/src/main/java/io/restest/core/execution/ValueOrigin.java`. It narrates ("hand us",
"earned its keep"), and "which is the usual shape" is a claim nothing checks:

```java
        /**
         * The three ways a document can hand us a concrete value.
         *
         * <p>They are worth telling apart because they are not equally good inputs, and because a
         * finished run should be able to say which of them earned its keep. Comparing the value
         * against the schema afterwards cannot answer that: a document whose default is also one of
         * its allowed values - {@code default: available} among {@code [available, pending, sold]},
         * which is the usual shape - leaves two of these indistinguishable.
         */
        public enum Statement {
```

After, 1 line of text (C6). It names the specification as the source. Why the origin is recorded
rather than inferred is a design reason, not a contract:

```java
        /**
         * Identifies the source of a value in the specification: default, enumeration or example.
         */
        public enum Statement {
```

#### Claims: a comment that is wrong

Before, in `restest-exec/src/main/java/module-info.java`, 8 lines of text:

```java
/**
 * The HTTP engine: the part of RESTest that actually talks to the API under test.
 *
 * <p>Everything else in the tool works with records describing a request and a reply. This module is
 * where those become a real conversation over a socket, and where what came back becomes a record
 * again. It is the only module that opens a network connection.
 *
 * <p>The HTTP client is declared as {@code okhttp-jvm} rather than {@code okhttp}. In version 5 the
 * plainly named artifact holds no Java classes at all - it describes a library built for several
 * platforms - and the classes this module compiles against live in the {@code -jvm} one. That
 * artifact names itself {@code okhttp3}, which is why the clause below reads as it does.
 */
module io.restest.exec {
    requires io.restest.core;
    requires okhttp3;
```

"The only module that opens a network connection" is false: `SwaggerSpecificationParser`, in
`restest-spec`, opens one to read a specification given as an `http://` or `https://` address.
`HttpEngine` and `OkHttpEngine` make the same claim. A later change corrects them.

After, 1 sentence that states what the module does (C2, C6). Where C9 requires a reason for the
artifact `okhttp-jvm`, it belongs beside the dependency in the POM:

```java
/** Sends HTTP requests and reports their outcomes. */
module io.restest.exec {
    requires io.restest.core;
    requires okhttp3;
```

#### A known limitation, and a `TODO`

Before, the first 4 of the 19 lines of text of a `TODO` in
`restest-arch-tests/src/test/java/io/restest/arch/ArchitectureRules.java`:

```java
    /*
     * TODO: extend the rule above to static *final* fields of a mutable type, which it cannot
     * currently see. `static final List<String> SEEN = new ArrayList<>()` has a final reference and
     * writable contents, so it passes the rule while remaining exactly the cross-run channel
     * design principle 6 forbids.
```

After (C10):

- The task goes into an issue.
- The limitation stays true, and a reader needs it to maintain the rule. A `//` states it and its
  consequence on the line it explains.
- The comment neither justifies, approves nor resolves the limitation.

```java
                .and().areDeclaredInClassesThat().resideInAPackage(root + "..")
                // Static final fields can still share mutable state across runs.
                .should().beFinal()
```

### Build checks and review

Once configured, a build check holds form and absolute limits. A reviewer judges need, precision, a
complete contract and exceptions. The table under
[C11](../code-conventions.md#c11-existing-comments-and-checks) says which holds each rule. No build
check exists yet: until one does, review holds every rule.

### What a sweep reports

For its module, production code and tests apart, license headers left out, a sweep reports before
and after:

- the lines of text of Javadoc, and of `//`;
- the Javadoc comments on private members;
- the comments over the limit, with their approved exceptions;
- the ratio of comment to code, which is reported and never a target.

## Consequences

- Later changes rewrite the existing comments, module by module, and report as above.
- A later change configures the build check.
- 8 records have 10 components or more, such as `GenerationSettings` with 24. Their Javadoc fits 10
  lines only by leaving out obvious components, or with an approved exception.

## Alternatives considered

| Alternative | Rejected because |
|---|---|
| The non-programmer as reader | each class would explain concepts the manual explains once |
| No type comment, or only on public types | a reader of any type needs its purpose, and one rule for every type that is not private is simpler to check |
| Javadoc on every member | it rewards paraphrase of the obvious |
| Different rules inside and outside the published API | the consumer needs the same information, and one rule is simpler |
| Javadoc on private members | its only reader has the code in view; a `//` gives a constraint or reason without a second description |
| Limits per kind of declaration, with `@param` counted apart | one limit is simpler to apply and to check |
| One limit of 3 lines for all | it would cut contracts short |
| No limit | review has no boundary |
| Links to ADRs in Javadoc | published Javadoc must stand alone |
| Javadoc on test classes and methods | the name states the case |
| The rules in `AGENTS.md` itself | the conventions grow, and one page holds them |
| A `TODO` with an issue | the task belongs in the issue |
| Every comment of a touched class | it turns a small change into a sweep |
| A target ratio of comment to code | it rewards deleting useful text |

## Amendment (26 December 2026): no Javadoc and no license in tests

**Date:** 2026-12-26

**Test code carries no Javadoc, no license header and no block comment.** A new `//` in test code
is only for the cases [C8](../code-conventions.md#c8-tests) names. The 1,064 that existed stay until
the sweep of each module, as C11 says.

Before: C2 asked for Javadoc on every type. C8 asked for it on test helpers. C10 kept the license in
every file. The maintainers decided on 26 December 2026, from the counts below.

The terms, as the counts use them:

- A **license header** is a block comment before the `package` line that holds "Licensed under the
  Apache License".
- **Javadoc** is a comment that starts with `/**`.
- A **block comment** is any other `/* */` comment.

The counts come from `src/test/java` of the nine modules at `2db0a136`.

| What | Count |
|---|---|
| Test files | 240 |
| License headers | 240, with 3,600 lines: 15 in each file |
| Javadoc comments | 941, with 3,573 lines, in 189 files |
| Block comments | 2, with 28 lines: a `TODO` in `ArchitectureRules`, and a note in the fixture `GenWithStaticMutableState` |
| `//` comments | 1,064, one line each, in 114 files |

### The decisions

- **No Javadoc in test code, helpers included.** Reason: the name of a test and its assertions say
  the case. A check cannot tell a helper from a test class without judgement. With no exception, a
  check can hold the rule.
- **No license header in a test file.** Production code keeps its headers. Reason: the License does
  not ask for one in each file.
  - Section 4 of Apache-2.0 asks each redistribution to give a copy of the License and to include
    the `NOTICE` file.
  - A notice in each file is the recommendation of the appendix of the License, not a condition.
- **No block comment, and a `//` only in the cases of C8:** an odd fixture, a synchronisation, the
  cause of a regression, or a known limitation that C10 keeps. Two reasons:
  - The block comment: C10 already asks for `//` lines in implementation comments.
  - The `//`: the maintainers asked on 26 December 2026 for as few comments in tests as possible. A
    comment is a second description to keep in step with the code.
- **The 2 block comments go.**
  - The `TODO` goes: C10 does not allow one. Its limitation is the fourth case of C8, so one `//`
    keeps it on the line it explains, as the "after" of the example "A known limitation, and a
    `TODO`" shows.
  - The note on the fixture goes with no `//`: `ArchitectureRulesSelfTest` expects a violation on
    each of its three fields by name.
- **One change removes them all, by a script.** Reason: 7,201 lines of deletions would otherwise mix
  into the sweeps of each module, which reviewers read for meaning.
  - The script removes the 7,201 lines of comment, and 1 blank line where 2 would follow each other.
  - Two checks show that only comments go. Every remaining test file keeps the same tokens. Every
    remaining test class keeps the same bytecode, line numbers aside.
  - A `package-info.java` with no annotation and nothing left but its `package` line goes. The
    empty class that Maven generated for it goes with it.
  - The `//` comments stay. The sweep of each module trims them.

| Alternative | Rejected because |
|---|---|
| Javadoc on helpers, as C8 asked | a check cannot tell a helper from a test class, so it would need a list of exceptions |
| The license kept in test files | 3,600 lines that the License does not require |
| Removal module by module, in the sweep of each module | 7,201 lines of deletions mixed into changes that reviewers read for meaning |

### How each count is made

- **The files:** every file of `src/test/java` that git tracks, in the nine modules.
- **The comments:** a lexer that knows strings, characters and text blocks. Text in them that looks
  like a comment, such as `/*` or `//`, is not one.
- **The kinds:** license header, Javadoc and block comment, as the terms above define them.
- **The lines of a comment** are the lines it spans, delimiters included.
- **The cross-check:** the lexer of `javac` reads the same files and gives the same counts. It
  counts license headers among the block comments.
