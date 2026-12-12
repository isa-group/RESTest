# Coding conventions

The rules for the code, the tests and the POM files of RESTest. They bind people and coding agents
alike. [ADR-0048](adr/0048-comment-policy.md) gives the reason for each rule, and an example before
and after.

Each rule has a number, such as C4, that a review or a pull request cites. A number stays once
merged: a new rule takes the next number, and a removed rule leaves its number unused.

## Comments

### C1. Reader

- Write for a developer who knows Java and the terms of RESTest, as the
  [glossary](DESIGN.md#glossary) defines them.
- What testing an API is belongs in [the manual](manual/README.md), not in each class.

### C2. Types and modules

- Every top-level type, and every nested type that is not private, has Javadoc on what it is for.
- The Javadoc may add the contract of the type: what other classes must respect to use or
  implement it.
- A private nested type has no Javadoc, and a `//` where one is needed.
- A `module-info.java` has one sentence on the responsibility of its module. It lists none of the
  dependencies, packages or services that the declaration already shows.

### C3. The API

The API is the accessible types of the packages that `module-info.java` exports, and their public or
protected members.

- Accessible types are the public types, and the public or protected types nested in them.
- A qualified export, `exports ... to`, makes a package part of the API for the modules it names.
- A package that is not exported is internal code: C4 and C5 apply to it.

A method or constructor of the API has Javadoc when its name and signature do not tell a caller
everything. Examples: what it throws, whether it blocks, the order or the nulls.

- It has none when it is obvious.
- It has none when it overrides a method without changing the inherited contract.

### C4. Members outside the API that are not private

This covers package-private members, and public or protected members outside the API, such as
those of `restest-cli`.

- Javadoc only when another class needs a contract that the name and signature do not express.
- No comment when the member is obvious.
- A reason of implementation goes in a `//`.
- Package-private visibility alone never requires Javadoc.

### C5. Private members

- Private fields, constructors and methods have no Javadoc.
- A `//` keeps a constraint or a reason that the code does not show, and nothing else.

### C6. Records, enum constants and fields

- A record has Javadoc on its purpose, as every type has (C2). It may add its contract: what whoever
  builds it must respect, such as what its compact constructor rejects.
- Each `@param` of a record is the Javadoc of its component. It is there only when the name and
  type of the component do not say it all.
- Enum constants, public or protected fields, and constants of interfaces: Javadoc only when the
  name and type do not express necessary information.

### C7. Length and exceptions

The limits of Javadoc, in lines of text:

| Declaration | In the API (C3) | Outside the API, not private |
|---|---|---|
| Type | 3, or 10 with a contract | 3, or 10 with a contract |
| Record | its purpose 3, or 10 with a contract; each `@param` 3, counted apart | the same |
| Method or constructor | 3, or 10 with a contract | 10, with 3 as the aim |
| Enum constant, public or protected field, constant of an interface | 3 | 3 |
| Any other field that is not private | none: such a field is outside the API | 10, with 3 as the aim |

The other limits:

- Private members and private nested types have no Javadoc (C2, C5).
- A module takes 3 lines (C2).
- A `//` comment, and an XML comment, take 3 lines.

**A contract** is the concrete conditions that other classes must respect, or can rely on, to use
or implement a declaration. Examples: accepted values, failures, effects or guarantees.

- An explanation of how the code works inside is not a contract.
- Do not use the word to lengthen a comment needlessly.

How lines are counted:

- A line of text is a line of the comment that has content. Empty lines do not count.
- A comment line is 100 columns wide at most, from the start of the line.
- Tags count, such as `@param`, `@return` and `@throws`.
- Each `@param` of a record counts apart from the rest of its Javadoc (C6).
- Delimiters do not count: a line with only `/**`, `*/` or `*` is not a line of text.
- Licenses do not count, nor the tool directives that are needed.

What the limits do not allow:

- One explanation is not split into several blocks to escape a limit.
- Information that a contract needs is not left out to fit a limit.
- Information that is essential is neither removed nor moved as needless prose to another document.
  When it has no room, it needs an exception.

An exception: the author shows the exact comment to a maintainer, with the reason. A maintainer
approves it before it is applied.

### C8. Wording and claims

- Active voice, short and direct. The fact first, and one idea per sentence.
- Precise technical terms.
- No introductions, narrative, metaphors, filler or repetition of the code.
- No account of the session that wrote the code, and nothing addressed to the reviewer or the
  agent.
- No "This method".
- No "always", "never" or "safe" without the condition that makes it true.
- `@param`, `@return` and `@throws` only when they add something.
- Every claim can be checked against the code, the tests or a specification. No invented details.
- A comment cannot justify, by itself, a shortcut, a defect or an exception to these rules.
- A discrepancy still open stays a problem, even when the comment calls it intended.

### C9. Links

In Javadoc:

- `{@link}` to code, and stable links to a specification, such as an RFC or OpenAPI.
- No link to an ADR, and no mention of one.
- The contract is understood without opening the link.

In a `//` or an XML comment:

- An ADR may be cited when it helps to understand a decision.
- The local reason comes first, then the reference, within 3 lines.
- The citation never replaces the explanation, and never excuses breaking a contract.

### C10. Tests

- No Javadoc on test classes, test methods or their fields. The name and the assertions say the
  case.
- A `//` of 3 lines at most explains an odd fixture, a synchronisation or the cause of a regression.
- A helper of the tests follows the rules of production code.

### C11. POM files

- An XML comment follows the rule of `//`: only what is unusual, in 3 lines at most.
- Unusual is, for example, a pinned version, an exclusion, an order or a workaround.
- It may cite an ADR, as C9 says.

### C12. Form, and what is not allowed

Form:

- Javadoc uses `/** */`, never the Markdown form `///`.
- Implementation comments use `//` lines, never `/* */` blocks.
- The license keeps its block.

Not allowed:

- commented-out code;
- banners;
- change history, and an author or a date on a declaration;
- any `TODO`: what is left to do goes into an issue.

A limitation of the code that is still true stays as a `//` of 3 lines at most, without the word
`TODO`.

Two places need a reason:

- An empty `catch` says why the exception is ignored.
- A `@SuppressWarnings` names the rule and gives its reason.

### C13. Existing comments and checks

- A change brings to these rules the comments of the declarations it adds or modifies, and of the
  changed code inside them.
- It also corrects any comment that it leaves false or incomplete, even in another file.
- Modifying a method does not mean reviewing the whole class.
- A change of formatting only does not widen this scope.
- A change that rewrites the comments of a module is a sweep. It brings to these rules every comment
  within the scope a maintainer approved for it.
- Until a build check exists, review holds every rule.

What a build check is meant to hold, and what a reviewer judges:

| What | Held by |
|---|---|
| Javadoc present on the types that are not private (C2) | a build check |
| Javadoc absent on private members (C5), and on test classes, test methods and their fields (C10) | a build check |
| Comment lines of 100 columns at most (C7) | a build check |
| The limits of 3 and 10 lines (C7) | a build check |
| No `TODO` (C12) | a build check |
| Whether a comment is needed | a reviewer |
| Whether it is true | a reviewer |
| Whether the contract is complete | a reviewer |
| The exceptions (C7) | a reviewer |
