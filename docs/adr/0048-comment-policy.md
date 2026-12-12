# ADR-0048: A comment says what the code cannot, to a developer, in 3 lines or 10 for a contract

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
| of which on private declarations | 750, with 2,449 lines of text |
| of which over 3 lines of text | 766 |
| of which over 10 lines of text | 196 |
| Groups of `//` lines over 3 lines of text | 102 of 493 |
| Records whose Javadoc is over 10 lines of text | 54 of 167 |

How each count is made:

- A line of code is a non-blank line that is neither license nor comment.
- A line of comment is a line that a comment spans, delimiters included.
- A line of text is a line of a comment with words in it. Delimiters and empty lines are left out.
- Strings and text blocks are not taken for comments.
- A Javadoc counts for the declaration that follows it.
- Of the 750 on private declarations, 698 are on private members and 52 on private nested types.
  They hold 2,267 and 182 lines of text.
- Consecutive `//` lines, each on a line of its own, form one group.

Test code, in `src/test/java` of the nine modules, carries 947 Javadoc comments. 215 are on types,
449 on methods and constructors, and 283 on fields.

What the counts show:

- **Type comments talk about APIs.** 177 of the 351 contain "API": 170 as the word API or APIs,
  and 7 only in OpenAPI.
- **Comments outgrow the code.** `BudgetDuration`, which reads `--budget 30s`, holds 15 lines of
  code under a class comment of 9 lines of text. Its package and imports are left out.
- **750 comments reach no page.** Every module publishes its Javadoc on Maven Central
  ([ADR-0044](0044-maven-central.md)), and a private declaration shows on none of it.
- **Published is not exported.** `restest-cli` exports no package. `restest-core` keeps
  `io.restest.core.internal` unexported.

No check of comments could be configured, and no comment of a module rewritten, until a rule was
decided.

## Decision

The rules are on one page, [Coding conventions](../code-conventions.md#comments), numbered from C1.
`AGENTS.md` sends every contributor there before a comment is written or changed. This record keeps
the reasons and the examples. The maintainers decided the rules on 12 December 2026.

| Rule | Reason |
|---|---|
| [C1. Reader](../code-conventions.md#c1-reader) | 177 of 351 type comments mention an API; explaining what testing an API is belongs in the manual |
| [C2. Types and modules](../code-conventions.md#c2-types-and-modules) | one sentence on every type lets a reader find their way, and one rule for all is simpler to check than one by visibility |
| [C3. The API](../code-conventions.md#c3-the-api) | a caller of a published package needs the contract without reading the code; an obvious member needs no paraphrase |
| [C4. Members outside the API that are not private](../code-conventions.md#c4-members-outside-the-api-that-are-not-private) | another class in the package is a caller too; visibility alone does not make a contract |
| [C5. Private members](../code-conventions.md#c5-private-members) | 698 Javadoc comments sit on private members and 52 on private nested types; together they hold 2,449 lines that no documentation page shows |
| [C6. Records, enum constants and fields](../code-conventions.md#c6-records-enum-constants-and-fields) | a component, constant or field is a member; its name often says it all |
| [C7. Length and exceptions](../code-conventions.md#c7-length-and-exceptions) | a number gives review a boundary; a contract may need more room than a note |
| [C8. Wording and claims](../code-conventions.md#c8-wording-and-claims) | a comment can sound right and state something false; a claim must be checked |
| [C9. Links](../code-conventions.md#c9-links) | a specification is stable and outside RESTest; an ADR explains a choice, not a contract, and Javadoc is published alone |
| [C10. Tests](../code-conventions.md#c10-tests) | the name and the assertions of a test say its case; test code carries 947 Javadoc comments |
| [C11. POM files](../code-conventions.md#c11-pom-files) | a POM comment is worth reading only where the build does something unusual |
| [C12. Form, and what is not allowed](../code-conventions.md#c12-form-and-what-is-not-allowed) | one form for each kind keeps the code uniform; git keeps the history and an issue keeps a task |
| [C13. Existing comments and checks](../code-conventions.md#c13-existing-comments-and-checks) | the existing comments are many; a change fixes what it touches and a sweep fixes the rest |

A sweep is a change that rewrites the comments of one module.

### Examples

One example for each rule, but C13, which is about the process and not about a comment.

- Each "before" is copied from the code at `1b3d908c`.
- Each "after" keeps only claims checked against the code, the tests or a specification.
- No comment in the code changes with this record.

#### C1 and C2. A class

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

After, 1 line. The reader knows Java, picocli and the terms of RESTest:

```java
/** Reads {@code --budget}: a length of time as {@link LengthOfTime} reads it, above zero. */
final class BudgetDuration implements ITypeConverter<Duration> {
```

#### C2. A module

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

After, 1 sentence. The reason for the name `okhttp3` moves to the line it explains:

```java
/** The HTTP engine: sends the requests of a run and reports what came back for each. */
module io.restest.exec {
    requires io.restest.core;
    // OkHttp 5 keeps its classes for the JVM in the artifact okhttp-jvm, whose module is okhttp3.
    requires okhttp3;
```

The before also says this is the only module that opens a network connection. `restest-spec` opens
one too, to read a specification given as an `https://` address (C8).

#### C3. A contract of the API that stays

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

After. It overrides `AutoCloseable.close` and changes its contract, so its Javadoc stays. The words
are checked against `OkHttpEngine.close`:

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

#### C4. A contract outside the API that shrinks

Before, `BudgetDuration.parse`, package-private in `restest-cli`, which `BudgetDurationTest` calls:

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

After. The exception is the contract. The `@param` and the `@return` add nothing (C8):

```java
    /**
     * Reads a budget such as {@code 30s}.
     *
     * @throws IllegalArgumentException if the text is not a length of time greater than zero
     */
    static Duration parse(String value) {
```

#### C5. Private members

Before, the field `insert` in
`restest-store/src/main/java/io/restest/store/SqliteInteractionStore.java`, and the constant
`DEEPEST` in `restest-spec/src/main/java/io/restest/spec/SchemaConverter.java`:

```java
    /** Made once and used for every interaction, rather than built again for each one. */
    private final PreparedStatement insert;
```

```java
        /** Deeper than any document written by a person, and shallow enough to be safe. */
        private static final int DEEPEST = 64;
```

After. A final `PreparedStatement` already says it is made once. `DEEPEST` keeps a `//` with its
reason, which `SchemaConverterTest` checks with 5,000 levels:

```java
    private final PreparedStatement insert;
```

```java
        // A combination nested deeper is reported unread, not followed until the stack runs out.
        private static final int DEEPEST = 64;
```

#### C6. A record and an enum constant

Before, two parts of the Javadoc of the record `GenerationSettings`, which has 78 lines of text in
all. Lines 21 to 45, its start, and lines 97 to 102, its longest tag, of
`restest-core/src/main/java/io/restest/core/settings/GenerationSettings.java`:

```java
/**
 * What a value the tool invents for itself is allowed to look like.
 *
 * <p>When the description of an API says a parameter is a word, or a number, or a list of things,
 * and says nothing more, somebody has to decide how long that word is and how many things are in
 * that list. These are those decisions. They are all shapes of a request rather than facts about
 * the world, which is why they are here rather than in the code: an API that refuses anything over
 * thirty characters, or one that falls over on a list of four, is answered by changing a line
 * instead of by rebuilding the tool.
 *
 * <p>The pairs are worth reading together. {@code usualLongestString} is how long an invented word
 * is when the description demands nothing; {@code longestString} is the point beyond which a length
 * the description <em>does</em> demand is declined rather than built, because inventing a word of a
 * million characters costs the run more than the request could ever be worth. The same pair exists
 * for how many items a list holds, and for how deeply one value may be nested inside another.
 *
 * @param optionalNestingDepth where optional nesting stops: below this, only what the description
 *     insists on is built
 * @param hardNestingDepth where everything stops, however insistent the description is
 * @param usualLongestString the longest word invented when the description does not demand more
 * @param longestString beyond this, a demanded length is declined rather than built
 * @param lowestNumber where an invented number starts, when the description states no bottom -
 *     unless the only limit it states is a top lower than this, in which case numbers end at that
 *     top instead. Kept with its trailing zeros stripped, so {@code 1000} and {@code 1E+3} are one
 *     value
```

```java
 * @param usualRepetitions how many times a repetition with no stated end - "one or more letters" -
 *     runs in a word built to a pattern, unless the length the description demands needs more.
 *     Small, and much smaller than the longest word, because repetitions multiply: a pattern of
 *     four nested "one or more" groups builds this number raised to the fourth power. Eight of
 *     them is a few thousand characters; the hundred the pattern library would otherwise use is a
 *     hundred million
```

After, the same parts. The purpose takes 1 line, and each `@param` 3 lines at most, the reason of
the longest tag included. Each is checked against `RandomValueProvider`, `MatchingStrings`, the
record itself and the default of rgxgen 3.0:

```java
/**
 * The settings {@code generation.*}: limits and chances for the values a run invents.
 *
 * @param optionalNestingDepth from this depth on, only the required parts of a value are built
 * @param hardNestingDepth beyond this depth, nothing is built
 * @param usualLongestString the longest invented string, unless the schema demands a longer one
 * @param longestString a string whose minimum length is above this is not built
 * @param lowestNumber the lowest invented number when the schema gives no minimum; if its only
 *     bound is a maximum below this, numbers end at that maximum. Stored without trailing zeros,
 *     so {@code 1000} and {@code 1E+3} are equal
```

```java
 * @param usualRepetitions how many times an open-ended repetition runs in a value built to a
 *     pattern, unless the minimum length needs more. Repetitions multiply: four nested ones build
 *     about 4,000 characters at 8, and a hundred million at 100, the default of rgxgen
```

Before, the enum constant `UNKNOWN` in
`restest-core/src/main/java/io/restest/core/execution/Intent.java`:

```java
    /**
     * Nothing in particular is expected.
     *
     * <p>The honest intent of most requests. A value invented to fit what the documentation
     * describes may still be refused for a rule it never wrote down, and a thing a series deletes a
     * second time may be answered that it is not there, or with a success: either answer is a fair
     * one.
     */
    UNKNOWN,
```

After, 2 lines. `Sequences` gives this intent to a second delete:

```java
    /**
     * No particular answer is expected. An invented value may break a rule the specification does
     * not state, and a thing deleted a second time may be answered as missing or with a success.
     */
    UNKNOWN,
```

#### C7. A note of implementation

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
        // are in the optional module jdk.random. Asking a runtime without it, such as a jlink
        // image, fails before the first request. SplittableRandom is in java.base on every release.
        this.random = new SplittableRandom(seed);
```

#### C8. Wording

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

After, 2 lines, the fact first:

```java
        /**
         * Which statement of the specification gave a value: a default, an enumeration or an
         * example. Recorded with the value, since a default can also be an enumerated value.
         */
        public enum Statement {
```

#### C9. A link to a specification

Before, the constant `UNKNOWN_MEDIA_TYPE` in
`restest-core/src/main/java/io/restest/core/execution/Payload.java`. It names an RFC without a link:

```java
    /**
     * The media type to declare for a partial or unknown body when nothing said what it was meant
     * to be - RFC 2046's standard name for "unknown binary content," not a guess at a
     * {@code Content-Type} the source may never have sent.
     */
    public static final String UNKNOWN_MEDIA_TYPE = "application/octet-stream";
```

After. The link leads to the section, and the contract is clear without it:

```java
    /**
     * The media type of a body, whole or partial, when nothing declared one: the type that
     * <a href="https://www.rfc-editor.org/rfc/rfc2046#section-4.5.1">RFC 2046</a> defines for
     * arbitrary binary data.
     */
    public static final String UNKNOWN_MEDIA_TYPE = "application/octet-stream";
```

#### C10. A test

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

After. The class has no Javadoc: the display names of its six tests say each case. The odd fixture
keeps a `//`, where the engine of the test throws:

```java
class ABrokenRunAnswersFourTest {
```

```java
                    // Stands in for an OutOfMemoryError: both are VirtualMachineError, but JUnit
                    // treats only OutOfMemoryError as unrecoverable.
                    throw new StackOverflowError(said != null ? said
```

#### C11. A POM comment

Before, in the root `pom.xml`:

```xml
                        <!--
                          A key left in RESTEST_AUTH on the machine running the build would be read
                          by every test that starts the command, and change what those tests send -
                          or have them refuse to start. The tests that are about that variable hand
                          the command an environment of their own instead.
                        -->
                        <excludedEnvironmentVariables>RESTEST_AUTH</excludedEnvironmentVariables>
```

After, 3 lines:

```xml
                        <!--
                          A key left in RESTEST_AUTH would change what the tests of the command
                          send, or make them refuse to start. Tests of that variable pass an
                          environment of their own.
                        -->
                        <excludedEnvironmentVariables>RESTEST_AUTH</excludedEnvironmentVariables>
```

#### C12. A block, and a `TODO`

Before, the only `/* */` block of production code but the license headers, at the end of the record
in `restest-core/src/main/java/io/restest/core/schema/NumberSchema.java`:

```java
    /*
     * There is deliberately no lowerBound()/upperBound() pair collapsing the four components into
     * two. A bound without knowing whether it is inclusive or exclusive is the wrong answer to every
     * question worth asking here, since whether the limit itself is accepted is the whole difference
     * between the two. Collapsing them would also have to decide what a document stating both an
     * inclusive and an exclusive bound means, which JSON Schema already answers (the tighter one
     * wins) and a convenience accessor could easily get wrong.
     */
```

After, 3 lines of `//`:

```java
    // No lowerBound() or upperBound(): a bound is of no use without knowing whether it is
    // inclusive. When a document states both kinds, the tighter bound wins, as JSON Schema says,
    // and an accessor could get that wrong.
```

Before, the first 4 of the 19 lines of text of a `TODO` in
`restest-arch-tests/src/test/java/io/restest/arch/ArchitectureRules.java`:

```java
    /*
     * TODO: extend the rule above to static *final* fields of a mutable type, which it cannot
     * currently see. `static final List<String> SEEN = new ArrayList<>()` has a final reference and
     * writable contents, so it passes the rule while remaining exactly the cross-run channel
     * design principle 6 forbids.
```

After, the split. The task goes into an issue, with why it is more than one line. The limitation
is still true, so it stays as a `//` on the line it explains, without the word `TODO`:

```java
                .and().areDeclaredInClassesThat().resideInAPackage(root + "..")
                // A static final field of a mutable type passes, though two runs can share it:
                // static final List<String> SEEN = new ArrayList<>(), for example.
                .should().beFinal()
```

### What a build check holds, and what a reviewer judges

- A build check is meant to hold what a tool can see. That is the presence and absence of
  Javadoc, the width, the limits of 3 and 10 lines, and no `TODO`.
- A reviewer judges whether a comment is needed, whether it is true, whether the contract is
  complete, and the exceptions.
- Until a build check exists, review holds every rule. The table is on the page, under
  [C13](../code-conventions.md#c13-existing-comments-and-checks).

### What a sweep reports

For its module, production code and tests apart, license headers left out, a sweep reports before
and after:

- the lines of text of Javadoc, and of `//`;
- the Javadoc comments on private members;
- the comments over the limit, with their approved exceptions;
- the ratio of comment to code, which is reported and never a target.

## Consequences

- A change brings to the rules the comments it adds or affects. Later changes rewrite the existing
  comments, module by module, and report as above.
- A later change configures the build check. Until then, review holds every rule.
- The Javadoc published on Maven Central keeps every type and every contract. It promises no
  compatibility: [ADR-0044](0044-maven-central.md) leaves the Java code out of semantic versioning.
- A contract over 10 lines, or a note over 3, waits for a maintainer to approve its exact text.
- Comments stop explaining API testing as they are written or rewritten. The manual explains it
  once.

## Alternatives considered

| Alternative | Rejected because |
|---|---|
| The non-programmer as reader | it retells API testing in every class |
| No type comment, or only on public types | a reader of any type needs to know what it is for, and one rule for all is simpler to check |
| Javadoc on every member of the API | it rewards paraphrase of the obvious |
| Javadoc on private members | it reaches no page and doubles what the code says |
| One limit of 3 lines for all | it would cut contracts short |
| No limit | review has no boundary |
| Links to ADRs in Javadoc | Javadoc is published and must stand alone |
| Javadoc on tests | the name says the case |
| The rules in `AGENTS.md` itself | the conventions grow, and one page holds them all |
| A `TODO` with an issue | what is left to do belongs in the issue |
| Every comment of a touched class | it turns a small change into a sweep |
| A target ratio of comment to code | it rewards deleting useful text |
