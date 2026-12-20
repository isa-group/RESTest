/*
 * Copyright 2026 ISA Research Group, Universidad de Sevilla.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.restest.core.execution;

/**
 * What was expected of the API when a {@link TestCase} was built: that it accept the request, that
 * it refuse it, or nothing in particular. The same {@code 400} is a right answer to a request that
 * broke a rule of the document and a wrong one to a request that kept them all, so whoever judges a
 * reply needs it. It says how the request was built, whatever the API answers.
 */
public enum Intent {

    /**
     * Every value in it came from something that knows the API, so it is expected to be accepted.
     * RESTest builds no request with it: a body records one origin for the whole of it, so it
     * cannot show that every value in it came from something that knows the API.
     */
    ACCEPTABLE,

    /**
     * The API is expected to refuse it, for a reason the test case names: the {@link Mutation} made
     * to a request the API had accepted, or the earlier steps a {@link SequenceStep} follows, such
     * as the deletion of the thing it is about. An acceptance can then be put down to that reason.
     */
    REFUSAL_EXPECTED,

    /**
     * Nothing in particular is expected: a value made up to fit the document may still be refused
     * for a rule it does not state, and a second deletion of a thing may be answered with a success
     * or with not found.
     */
    UNKNOWN,

    /**
     * Built to push at the API, such as with an awkward value, to see whether it fails. Neither
     * acceptance nor refusal is expected: many APIs accept an empty word or a zero.
     */
    PUSHING
}
