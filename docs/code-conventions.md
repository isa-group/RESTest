# Coding conventions

The rules for the code, the tests and the POM files of RESTest. They bind people and coding agents
alike. [ADR-0048](adr/0048-comment-policy.md) gives the reason for each rule, and representative
examples before and after.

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
- Lines containing comment text have at most 100 columns, including indentation. Lines of code
  alone are outside this rule.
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

Once configured, a build check holds form and absolute limits. A reviewer judges need, precision, a
complete contract and exceptions. No build check exists yet: until one does, review holds every
rule.

| What | Held by, once configured |
|---|---|
| Javadoc present on the types that are not private (C2) | a build check |
| Javadoc absent on private members (C4), and on test classes, their fields and their test, setup and teardown methods (C8) | a build check, which treats helpers by the rules of production code (C8) |
| Lines with comment text of 100 columns at most (C5) | a build check |
| Javadoc of 10 lines at most, and other comments of 3 (C5) | a build check |
| No `TODO` (C10) | a build check |
| Whether a comment is needed | a reviewer |
| Whether it is precise | a reviewer |
| Whether the contract is complete | a reviewer |
| The exceptions (C5) | a reviewer |
