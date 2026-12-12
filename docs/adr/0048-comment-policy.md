# ADR-0048: Keep comments concise and necessary

**Status:** Accepted
**Date:** 2026-12-12

## Context

Until this record, `AGENTS.md` held the only rule on comments, under "Javadoc comments":

- every class explains what it is for when testing a REST API, and how it relates to other
  classes;
- in plain language a non-programmer could follow, without technical jargon;
- Javadoc refers to nothing but other code, through `{@link}`;
- nothing on length, or on where a comment goes.

The code shows the result. Counted at `1b3d908c`, in `src/main/java` of the eight modules:

| What | Count |
|---|---|
| Lines of code | 22,294 |
| Lines of comment, license headers left out | 14,122: 0.63 per line of code |
| Lines of license headers | 3,030: 15 in each of 202 files |
| Javadoc comments | 1,922, with 9,120 lines of text |
| of which on types | 351, with 4,200 lines of text, a median of 9 |
| of which on private declarations | 748, with 2,461 lines of text |
| of which over 3 lines of text | 766 |
| of which over 10 lines of text | 196 |
| Groups of `//` lines over 3 lines of text | 102 of 493 |
| Records whose Javadoc is over 10 lines of text | 54 of the 167 records with Javadoc |
| Lines with comment text over 100 columns | 638 |

In the 10 POM files, 34 of the 56 XML comments are over 3 lines of text. 15 hold a line over 100
columns, 18 lines in all.

Test code, in `src/test/java` of the nine modules, carries 947 Javadoc comments. 215 are on types,
449 on methods and constructors, and 283 on fields. 151 of its lines with comment text are over 100
columns.

How each count is made:

- A line of code is a non-blank line that is neither license nor comment.
- A line of comment is a line that a comment spans, delimiters included.
- A line of text is a line of a comment with words in it. Delimiters and empty lines are left out.
- Strings and text blocks are not taken for comments.
- A Javadoc counts for the declaration that follows it.
- Consecutive `//` lines, each on a line of its own, form one group. Counting groups across blank
  lines, as C5 does, gives the same 102.
- A line with comment text holds text of a comment, alone or after code. Its width includes the
  indentation. License headers are left out.
- The width of an XML comment is read on every line it spans, the line of `<!--` included.
- The 748 on private declarations are 696 on private members, with 2,279 lines of text, and 52 on
  private nested types, with 182. The pull request of this record,
  [#455](https://github.com/isa-group/RESTest/pull/455), gives the tool, the procedure, and why a
  first count gave 750.

What the counts show:

- **Type comments talk about APIs.** 177 of the 351 contain "API": 170 as the word API or APIs,
  and 7 only in OpenAPI.
- **Comments outgrow the code.** `BudgetDuration`, which reads `--budget 30s`, holds 15 lines of
  code under a class comment of 9 lines of text. Its package and imports are left out.
- **748 Javadoc comments sit on private declarations.** Every module publishes its Javadoc on Maven
  Central ([ADR-0044](0044-maven-central.md)), and a private declaration shows on none of it.
- **The limits of C5 refuse many comments today.** In production code: 196 Javadoc comments over 10
  lines, 102 groups of `//` over 3, and 638 lines over 100 columns. In the POM files: 34 XML
  comments over 3 lines.

No check of comments could be configured, and no comment of a module rewritten, until a rule was
decided.

## Decision

The rules are on one page, [Coding conventions](../code-conventions.md#comments), numbered from C1.
`AGENTS.md` sends every contributor there before a comment is written or changed. This record keeps
the reasons and representative examples. The maintainers decided the rules on 12 December 2026.

Each rule has a benefit, and a cost where it has a real one. The counts describe the code today.
They do not prove, by themselves, that a comment is surplus.

| Rule | Benefit | Cost |
|---|---|---|
| [C1. Reader](../code-conventions.md#c1-reader) | a comment says what the code cannot; the manual explains API testing once | a reader new to API testing reads the manual first |
| [C2. Types and modules](../code-conventions.md#c2-types-and-modules) | a reader of any type learns what it is for in one sentence; one rule is easy to apply and check | one sentence to keep true on each type that is not private |
| [C3. Non-private members](../code-conventions.md#c3-non-private-members) | the consumer gets what the signature does not say, and no text repeats it | each member needs a judgement of what its consumer lacks |
| [C4. Private members](../code-conventions.md#c4-private-members) | no second description of the code to keep true | an editor shows no documentation on hover for a private member |
| [C5. Length and exceptions](../code-conventions.md#c5-length-and-exceptions) | short comments are read and kept true; two limits are easy to apply and check | a contract that needs more waits for an approved exception |
| [C6. Wording and claims](../code-conventions.md#c6-wording-and-claims) | a comment cannot excuse a shortcut or state something false | every claim has to be checked |
| [C7. Links](../code-conventions.md#c7-links) | a specification is not repeated, and published Javadoc stands alone | Javadoc cannot point to the ADR behind a choice |
| [C8. Tests](../code-conventions.md#c8-tests) | the name and the assertions say the case, with no comment to keep in step | a test name has to say its case |
| [C9. POM files](../code-conventions.md#c9-pom-files) | comments only where the build does something unusual | — |
| [C10. Form, limitations and what is not allowed](../code-conventions.md#c10-form-limitations-and-what-is-not-allowed) | one form for each kind; git keeps the history, and an issue keeps a task | a task is read in the issue, not beside the code |
| [C11. Existing comments and checks](../code-conventions.md#c11-existing-comments-and-checks) | a change keeps its own comments true; a build check frees review for what a tool cannot see | existing comments stay off the rules until a sweep reaches them |

A sweep is a change that rewrites the comments of one module.

### Examples

Representative examples, of placement, length, wording, claims and a known limitation.

- Each "before" is copied from the code at `1b3d908c`.
- Each "after" keeps only claims checked against the code, the tests or a specification, within the
  limits of C5. Shortening keeps the contract.
- No comment in the code changes with this record.

#### Placement: a type

Before, in `restest-cli/src/main/java/io/restest/cli/BudgetDuration.java`, 9 lines of text:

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
/** Reads {@code --budget}: a length of time as {@link LengthOfTime} reads it, above zero. */
final class BudgetDuration implements ITypeConverter<Duration> {
```

#### Placement: a private member

Before, the field `insert` in
`restest-store/src/main/java/io/restest/store/SqliteInteractionStore.java`:

```java
    /** Made once and used for every interaction, rather than built again for each one. */
    private final PreparedStatement insert;
```

After, no comment. A final `PreparedStatement` already says it is made once. The comment holds no
constraint or reason that the code does not show (C4):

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

After, no Javadoc: the display names of its six tests say each case (C8). The odd fixture keeps a
`//`, where the engine of the test throws:

```java
class ABrokenRunAnswersFourTest {
```

```java
                    // Stands in for an OutOfMemoryError: both are VirtualMachineError, but JUnit
                    // treats only OutOfMemoryError as unrecoverable.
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

After, 2 lines. Its consumer needs the exception, which the signature does not express (C3). The
`@param` and the `@return` add nothing (C6):

```java
    /**
     * Reads a budget such as {@code 30s}.
     *
     * @throws IllegalArgumentException if the text is not a length of time greater than zero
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

After, 4 lines. It overrides `AutoCloseable.close` and changes its contract, so its Javadoc stays
(C3). The words are checked against `OkHttpEngine.close`:

```java
    /**
     * Releases the connections and threads of the engine.
     *
     * <p>Does not throw, and a second call does nothing. Does not wait for requests in flight: a
     * caller that wants their interactions waits first. A request not yet sent comes back as one
     * that never went out.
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

After, 3 lines. The constraint and its consequence stay; the images that lack the module are an
example, not the reason:

```java
        // Not asked for by name: on Java 21 and 22, L64X128MixRandom and the rest of its family
        // are in the optional module jdk.random, which jlink leaves out unless asked. Asking a
        // runtime without it fails before the first request. SplittableRandom is in java.base.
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

After, 3 lines (C9):

```xml
                        <!--
                          A key left in RESTEST_AUTH would change what the tests of the command
                          send, or make them refuse to start. Tests of that variable pass an
                          environment of their own.
                        -->
                        <excludedEnvironmentVariables>RESTEST_AUTH</excludedEnvironmentVariables>
```

#### Wording

Before, the enum `Statement` nested in
`restest-core/src/main/java/io/restest/core/execution/ValueOrigin.java`. It tells a story: "hand
us", "worth telling apart", "earned its keep". And "which is the usual shape" is a claim nothing
checks:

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

After, 2 lines, the fact first (C6):

```java
        /**
         * Which statement of the specification gave a value: a default, an enumeration or an
         * example. Recorded with the value, since a default can also be an enumerated value.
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

It says this is the only module that opens a network connection. That is false:
`SwaggerSpecificationParser`, in `restest-spec`, opens one to read a specification given as an
`http://` or `https://` address. `HttpEngine` and `OkHttpEngine` make the same claim. These
comments are wrong today, and a later change corrects them; this record does not touch the code.

After, 1 sentence that states what the code does (C6). The reason for the name `okhttp3` moves to
the line it explains (C2):

```java
/** The HTTP engine: sends the requests of a run and reports what came back for each. */
module io.restest.exec {
    requires io.restest.core;
    // OkHttp 5 keeps its classes for the JVM in the artifact okhttp-jvm, whose module is okhttp3.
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

After, the split (C10):

- The task goes into an issue, with why it is more than one line.
- The limitation is still true: the rule asks static fields only to be final.
- A reader needs it to maintain the rule, and to know that principle 6 is not checked for such a
  field. So a `//` keeps it, on the line it explains.
- The comment neither resolves the limitation nor approves it.

```java
                .and().areDeclaredInClassesThat().resideInAPackage(root + "..")
                // A static final field of a mutable type passes, though two runs can share it:
                // static final List<String> SEEN = new ArrayList<>(), for example.
                .should().beFinal()
```

### What a build check holds, and what a reviewer judges

- A build check is meant to hold form and absolute limits. That is the presence and absence of
  Javadoc, 100 columns on lines with comment text, the limits of 10 and 3 lines, and no `TODO`.
- A reviewer judges need, precision, a complete contract and exceptions.
- Until a build check exists, review holds every rule. The table is on the page, under
  [C11](../code-conventions.md#c11-existing-comments-and-checks).

### What a sweep reports

For its module, production code and tests apart, license headers left out, a sweep reports before
and after:

- the lines of text of Javadoc, and of `//`;
- the Javadoc comments on private members;
- the comments over the limit, with their approved exceptions;
- the ratio of comment to code, which is reported and never a target.

## Consequences

- Later changes rewrite the existing comments, module by module, and report as above.
- A later change configures the build check. Until then, review holds every rule.
- 8 records have 10 components or more, such as `GenerationSettings` with 24. Their Javadoc fits 10
  lines only by leaving out obvious components, or with an approved exception.
- An approved exception is recorded in the pull request that applies it.

## Alternatives considered

| Alternative | Rejected because |
|---|---|
| The non-programmer as reader | it leads each class to explain concepts the manual explains once, at a cost of upkeep |
| No type comment, or only on public types | a reader of any type needs to know what it is for, and one rule for every type that is not private is simpler to check |
| Javadoc on every member | it rewards paraphrase of the obvious |
| Different rules inside and outside the published API | one rule for every non-private member is simpler, and the consumer needs the same information |
| Javadoc on private members | its only reader has the code in view; a `//` gives the constraint or reason that reader needs, without a second description to keep true |
| Limits per kind of declaration, with `@param` counted apart | one limit is simpler to apply and to check |
| One limit of 3 lines for all | it would cut contracts short |
| No limit | review has no boundary |
| Links to ADRs in Javadoc | Javadoc is published and must stand alone |
| Javadoc on test classes and methods | the name says the case |
| The rules in `AGENTS.md` itself | the conventions grow, and one page holds them all |
| A `TODO` with an issue | what is left to do belongs in the issue |
| Every comment of a touched class | it turns a small change into a sweep |
| A target ratio of comment to code | it rewards deleting useful text |
