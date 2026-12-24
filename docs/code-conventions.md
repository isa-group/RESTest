# Coding conventions

The rules for the code, the tests and the POM files of RESTest. They bind people and coding agents
alike. [ADR-0048](adr/0048-comment-policy.md) gives the reason for each rule on comments, and
representative examples before and after.
[ADR-0049](adr/0049-coding-conventions-and-automated-checks.md) gives the reason for each rule on
code, and the checks of the build.

Each rule has a number, such as C3, that a review or a pull request cites. A merged number never
changes. A new rule takes the next number.

## Comments

### C1. Reader

- Write for a developer who knows Java and the terms of RESTest, as the
  [glossary](DESIGN.md#glossary) defines them.
- What testing an API is belongs in [the manual](manual/README.md), not in each class.

### C2. Types and modules

- Every top-level type, and every nested type that is not private, has Javadoc that says what it
  is for.
- A private nested type has no Javadoc, and a `//` where one is needed.
- Test classes follow C8.
- A `module-info.java` has one sentence on the responsibility of its module. It lists none of the
  dependencies, packages or services that the declaration already shows.

### C3. Non-private members

One rule for every member that is not private, in any module or package: Javadoc only when the
consumer needs information the signature does not express. The consumer is the code that calls,
extends or implements the member.

- It covers methods, constructors, fields, enum constants and record components.
- No Javadoc when the member is obvious, or when an override keeps the inherited contract.
- Package-private visibility alone never requires Javadoc.
- Record components and constants have no length of their own: C5 applies.

### C4. Private members

- Private fields, constructors and methods have no Javadoc.
- A `//` only for a constraint or a reason that the code does not say.

### C5. Length and exceptions

- Keep comments to 1 to 3 lines whenever possible.
- Javadoc: at most 10 non-empty content lines, including all tags and record components.
- Implementation and XML comments: at most 3 non-empty content lines.
- Lines containing comment text have at most 100 columns, including indentation.
- Lines of production code, `package` and `import` lines aside, have at most 120 columns,
  including indentation. The build checks them. C16 sets the same limit for tests, which
  reviewers check until the build checks tests.
- The limits above are maximums, not targets.
- Ignore blank lines and lines containing only comment delimiters. Exclude license headers and
  required tool directives.
- Count consecutive `//` lines as one comment, including those separated only by blank lines.
  Review decides whether code between two blocks splits one explanation.
- Do not split comments or omit necessary contract information to meet a limit.
- A maintainer must approve the exact text of any exception before it is applied. Record the
  approval and its reason in the pull request.

**A contract** is concrete conditions, such as accepted values, failures, effects or guarantees. An
explanation of the internal workings is not a contract. Do not use the label to lengthen comments
needlessly.

### C6. Wording and claims

- Active voice, precise and true.
- Use the shortest wording that preserves the necessary information. Prefer one sentence.
- No introductions, narrative, metaphors, filler, repetition of the code, narration of the session,
  words addressed to the reviewer or the agent, or "This method".
- "Always", "never" and "safe" carry their condition.
- `@param`, `@return` and `@throws` only when they add something.
- **Never use a comment to justify a shortcut, excuse a defect, bypass a rule or replace a missing
  implementation or test.**
- The code, the tests or a specification back every claim of a comment.
- A discrepancy still open stays a problem, even when the comment calls it intended.

### C7. Links

In Javadoc:

- `{@link}` to code, and stable links to a specification, such as an RFC or OpenAPI.
- No link to an ADR, and no mention of one.
- The contract is understood without opening the link.

In a `//` or an XML comment:

- An ADR may be cited when it helps: the local reason first, then the reference.
- The citation never replaces the explanation.

### C8. Tests

- A test class declares or inherits tests, contains nested test classes, or carries `@Nested`.
- A test class carries no Javadoc, nor do its fields or its test, setup and teardown methods. The
  name and the assertions say the case.
- Helpers follow the rules of production code. A base class without tests or nested test classes
  counts as a helper.
- A `//` for an odd fixture, a synchronisation or the cause of a regression.

### C9. POM files

- XML comments follow the rules of implementation comments.
- They say only what is unusual, such as a pinned version, an exclusion, an order or a workaround.

### C10. Form, limitations and what is not allowed

Form:

- Javadoc uses `/** */`, never the Markdown form `///`.
- A Javadoc stands right before the declaration it describes: a module, a package, a type, a
  method, a constructor, a field, an enum constant or an annotation member. A record component is
  described in the Javadoc of its record, not before the component.
- Implementation comments use `//` lines, never `/* */` blocks.
- The license keeps its block.

Not allowed:

- commented-out code;
- banners;
- change history, and an author or a date on a declaration;
- any `TODO`: what is left to do goes into an issue.

Two places need a reason:

- An empty `catch` says why the exception is ignored.
- A `@SuppressWarnings` names the rule and gives its reason.

A known limitation:

- Document it only when readers need it to use or maintain the code correctly.
- The comment neither approves the limitation nor resolves it.

### C11. Existing comments and checks

- A change brings to these rules the comments of the declarations it adds or modifies, and of the
  changed code inside them.
- It also updates any comment that it leaves false or incomplete, even in another file.
- Modifying a method does not mean reviewing the whole class.
- A change of formatting only does not widen this scope.
- A change that rewrites the comments of a module is a comment sweep. It brings to these rules every
  comment within the scope a maintainer approved for it.

The build checks some of these rules in production code. Reviewers check the rest, and every rule
in tests and POM files.

| What | Checked by |
|---|---|
| Javadoc on every top-level type and every nested type that is not private (C2) | the build, except a nested type that is not private inside a private one: reviewers |
| No Javadoc on private members (C4) or on private nested types (C2) | the build, except an enum constructor written without `private`: reviewers |
| A Javadoc right before the declaration it describes (C10) | the build |
| No `TODO` (C10) | the build |
| The sentence of a `module-info.java` (C2) | reviewers |
| No Javadoc on test classes, their fields and their test, setup and teardown methods (C8) | reviewers, until checks for tests are decided |
| Lines with comment text of 100 columns at most (C5) | reviewers, until a check reads Java rather than text |
| Javadoc of 10 lines at most, and other comments of 3 (C5) | reviewers, until a check reads Java rather than text |
| The reason of an empty `catch` and of a `@SuppressWarnings` (C10) | reviewers; the build checks only that an empty `catch` holds text |
| Whether a comment is needed, precise and its contract complete; the exceptions of C5 | reviewers |

## Code

C12 to C15 bind production code: `src/main/java` of the eight modules. C16 says how they apply to
tests. Each rule says what it asks, what the build checks and what reviewers check.

### C12. Names

The rule:

- `PascalCase` for types.
- `lowerCamelCase` for methods, fields, parameters, local and pattern variables, and record
  components. Parameters include those of a lambda and of a `catch`.
- `UPPER_SNAKE_CASE` for constants and enum constants.
- `serialVersionUID` and `serialPersistentFields` keep their Java names.
- Domain nouns for types, actions or predicates for methods, roles for variables. A name keeps its
  unit. No forced abbreviations.
- More than four words is a reason to review a name, never to refuse it. Keep a long name when a
  shorter one loses meaning.
- A public declaration is renamed only after a compatibility check.
- One word for each concept: the word of the code, the names no rename touches and the names to
  retire are in [ADR-0052](adr/0052-one-word-for-each-concept.md).

What the build checks:

- The form of types, methods, instance fields, parameters of methods and constructors, local
  variables, `catch` parameters declared `final`, record components and constants. A constant is
  any `static final` field.
- A name of more than four words among those kinds, constants excepted, with a warning that never
  fails the build. Capitals count the words, so `parseHTTPURL`, three words, counts as more.
- A method with `@Override` skips both the check of its name and the warning, since it inherits its
  name. Its parameters are still checked.

What reviewers check:

- The form of enum constants, lambda parameters, `catch` parameters not declared `final`, pattern
  variables and static fields that are not final.
- The meaning of every name, short ones included.
- Every name of more than four words.

### C13. Size

The rule:

- A method or a declared constructor has at most 80 lines. Blank and comment lines do not count.
- The count runs from its opening brace to its closing brace, both included. The lines of the
  signature above the brace do not count; every line of a text block does.
- It has at most 7 parameters. Record components are not parameters.
- Its cyclomatic complexity is at most 15, a `switch` counting 1. An initializer block has the same
  limit of complexity, and no limit of length.
- A file has at most 1,000 lines, every line counted.

What the build checks:

- All four limits.
- A method skips the limit of parameters only when it carries `@Override`.

What reviewers check:

- The design of a record with many components.

### C14. Simple mistakes

The rule:

- No wildcard import, and no unused import.
- Braces on every `if`, `else`, `for`, `while` and `do`.
- No empty statement.
- No fall-through between `case` labels, unless a comment marks it.
- An empty `catch` says why, as C10 asks.
- `equals` and `hashCode` implemented together.
- No `==` or `!=` with a string literal.
- One statement per line, and one variable per declaration.
- No tab, no trailing whitespace, and a newline at the end of the file.

What the build checks:

- Every rule above, with three differences:
  - several variables declared in the header of a `for` pass;
  - an `else` followed directly by an `if` needs no braces of its own, so an `else if` chain
    passes; the body of each `if` still needs them;
  - for an empty `catch`, the build checks only that some text is there.
- A comment such as `// fall through` before the next `case` lets a fall-through pass.

What reviewers check:

- Whether a fall-through that a comment marks is intended.
- Whether the reason of an empty `catch` holds.
- One variable per declaration in the header of a `for`.
- A `switch` without `default`, a broad `catch` and a bare number. Reviewers ask whether the
  `switch` covers every case, the `catch` is an isolation boundary, and the number is a fact.
  [ADR-0025](adr/0025-settings.md) governs a number that is a decision.

### C15. Where the checks run, and exceptions

The rule:

- The build runs the checks in the `validate` phase, on `src/main/java`. An error fails it; a
  warning does not.
- A module sweep brings every production file of one module to C1 to C15. ADR-0049 says what it
  must reach.
- New code meets C12 to C14.
- Changing an element does not require clearing all of its debt: its existing findings of C12 to
  C14. C11 governs the comments of a changed declaration.
- `@SuppressWarnings("checkstyle:…")` and `// CHECKSTYLE:OFF` have no effect. C10 still allows a
  `@SuppressWarnings` with its reason for a compiler warning.

Permanent exceptions:

- ADR-0049 names them. Each is written in the configuration of the build, never in Java.
- Each names the path of its file, its class and the signature of its method, with a comment that
  gives the reason.
- A new one needs the explicit approval of a maintainer, a technical reason written down, the exact
  element and rule, and a new or amending ADR.

What the build checks:

- Errors and warnings. It skips what a permanent exception names.

What reviewers check:

- That no existing finding gets worse.
- Tests, until the build checks them, as C16 says.

### C16. Tests

The rule:

- Test code is `src/test/java` of the nine modules. A **test method** carries `@Test`,
  `@ParameterizedTest`, `@RepeatedTest`, `@TestFactory` or `@TestTemplate`, written plainly or
  fully qualified. A **support method** is any other method of test code: setup, teardown and
  argument sources included.
- C12 to C15 bind test code as they bind production code, with the differences below. ADR-0049
  gives the count and the reason of each.
- Constructors and initializer blocks of test code follow C13 as in production.
- A new test meets C16 from the start, with no `@DisplayName`, even in a class not yet brought to
  C16. An existing test that a change only edits keeps its name.

Every method of test code:

- **C14, every simple mistake.** `RandomTestCaseGeneratorTest` imports `assertThatExceptionOfType`
  and never uses it.
- **The forms of C12** for types, fields, parameters, local variables and constants, and the
  warning for more than four words in these names. In `RandomValueProviderTest`, the
  `static final` field `provider` is a constant, so it is named `PROVIDER`.
- **120 columns for a line of code (C5),** the lines of a text block included.
  `CoverageCheckedTest` copies a Maven log into a text block, and one of its lines has 188.
- **80 lines (C13).** `CredentialPlanTest.no_refusal_repeats_the_key` has 113.
- **1,000 lines for a file (C13).** `RunLoopTest` has 2,253.
- **No copy of 100 tokens or more,** as ADR-0049 sets for production code. The check of copies
  refuses one once the build has it; until then, reviewers refuse a plain copy.
  `IdentifiersByResourceAcrossTheCorpusTest` and `RequestBodiesAcrossTheCorpusTest` share 38 lines,
  218 tokens, that walk the corpus.

A support method, as in production:

- **Its name in `lowerCamelCase` (C12),** with the warning for more than four words. The argument
  source `CoverageCheckedTest.builds_that_leave_restest_store_unchecked` breaks it.
- **7 parameters and a complexity of 15 (C13).** `ImpliedFormatsAcrossTheCorpusTest.walk` takes 10
  parameters. `SimulatedApi.response` has a complexity of 19.

A test method:

- **Its name is the method name alone,** as a sentence that states the expected behaviour: what
  the code under test does in the case. Prefer a concise one. `KeyFinderTest.every_appearance`
  names a topic; `a_key_found_twice_is_two_stretches_each_with_its_mask` states the behaviour.
- **Its form is strict `snake_case`:** lowercase words and digits joined by `_`. An acronym is in
  lowercase, such as `json` or `http`. A symbol is written as words: `--auth` as `auth_option`,
  `+json` as `plus_json`. The name has no limit of length of its own; its declaration fits 120
  columns (C5). It has no warning for more than four words.
- **Its words are those of the code.** A test name is an identifier, so it takes the word of the
  code that [ADR-0052](adr/0052-one-word-for-each-concept.md) gives. A protected name keeps its
  word, as `reply_off_schema` does for `checks.replyOffSchema`.
- **No `@DisplayName`.** JUnit shows the method name with spaces for underscores, from one line of
  `junit-platform.properties` in each module. The change that adds the checks of tests installs
  that file.
- **No limit of parameters for a parameterised test:** each parameter is a column of its data.
  `SettingsTest.one_check_is_switched_off_alone` takes 9.
- **A complexity of 5 at most.** `DocumentedLinksTest.every_link_leads_somewhere` has 10. A loop
  counts toward the 5, as each `if` inside it does. Each assertion inside a loop names its item
  with `describedAs`, as `ExitCodeTest` does with "what the page says for %s".

A nested test class:

- **Its name in `PascalCase` (C12), naming what the group tests, with no `@DisplayName`.** The IDE
  shows the class name: `KeyFinderTest.WholeKeys`.

Sleeping and catching:

- **A test does not sleep where the code under test takes a clock.** It moves that clock instead.
  `StopFromOutsideTest` sleeps 20 ms, although `StopFromOutside` takes an `InstantSource`, so a
  clock the test moves removes the sleep. `SqliteInteractionStoreTest` sleeps past
  `MAX_BATCH_AGE`, which the store measures with `System.nanoTime()`, so that sleep stays. A sleep
  that stays carries a `//`, as C8 asks for a synchronisation.
- **Catching has no rule of its own.** Reviewers judge each `catch`.

What the build checks:

- Nothing in tests yet. The change that adds the checks of tests makes the build check the rules
  above that a check can hold.

What reviewers check:

- Every rule above, until the build checks it.
- Whether the name of a test states the expected behaviour, concisely, in the words of the code.
- Every wait in a test that a clock could replace, and every `catch`.
