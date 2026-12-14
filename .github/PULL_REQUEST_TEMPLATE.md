<!--
Title: say what became possible, not what was edited.
  Good: "Generate values that match declared formats"
  Bad:  "Add FormatAwareValueProvider"

Fill in every section. Delete nothing.
-->

**Related:** <!-- the issue this change answers, if there is one; "None" otherwise -->

## What you can do now that you could not before

<!--
One or two sentences. Concrete and user-facing.

Good: "The tool now fills in dates, e-mails and identifiers in a format real APIs accept, so
operations that used to return 400 now return 200."

Bad: "Added the ValueProvider chain and the FormatAwareProvider."

If this change is groundwork with nothing visible yet, say so plainly and say which later change
will make it visible.
-->

## Try it yourself

<!--
Copy-paste commands from a clean checkout, with the real expected output underneath. They must work
on a laptop with only Java and git installed. Run them yourself first and paste the actual output.

    git fetch && git switch feat/format-aware-values
    ./mvnw -q package -DskipTests
    ./restest run <the document> --url <the API's address> --budget 30s

    Expected:
      the lines the run printed, copied as they are, with the one that changed pointed out

If the change is not visible from the command line, say so and give the next best thing: a test to
run, a file to open, a number to compare.
-->

## How it works

<!--
Three short paragraphs at most, for a reader who does not program in Java. Explain the idea, not the
syntax. Define any unavoidable term inline or point at the glossary in docs/DESIGN.md.
A small diagram is welcome when it replaces a paragraph.
-->

## What changed in the code

<!--
For the code reviewer: files, key classes, anything left for later. A choice that could have gone
the other way gets one sentence with its reason. A choice that is expensive to reverse needs an ADR.
-->

## Evidence

<!--
Acceptance criteria first: what the change had to do, numbered, one line each. Say what a person
can see, then the test that checks it. Commands go in "Try it yourself". A fix usually has one; a
large change, three to six.
-->

- [ ] AC1. <!-- what a person can see --> — <!-- the test that checks it -->
- [ ] Tests: <!-- N added, all green --> — <!-- CI run link -->
- [ ] Architecture tests: <!-- unchanged / N added --> — none weakened
- [ ] Mutation score of each module the change touches: <!-- module: X% (previous Y%) -->
- [ ] Per-request overhead: <!-- X ms (previous Y ms) -->
- [ ] Smoke run, two containerised APIs: operations covered <!-- X (previous Y) -->, unique faults <!-- Z (previous W) -->
- [ ] Idle time: <!-- X% of budget -->
- [ ] Artefact: <!-- report file, terminal transcript, or table of results -->

## Open questions

<!-- Anything needed from the maintainer. "None" is a valid answer. -->

---

- [ ] Targets `master`
- [ ] English throughout, including comments and test names
- [ ] The hard rules in `AGENTS.md` hold
