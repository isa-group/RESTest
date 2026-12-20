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
package io.restest.core.oracle;

import java.util.Objects;

/**
 * One check saying it could not judge a reply, and why: where a {@link Finding} says that a reply
 * is wrong, this says that the reply was not checked in this way. It is not a fault, and does not
 * change how a run ends.
 *
 * @param kind the kind of fault the check reports, by which a report names the check
 * @param what what the check looks at, as the console writes it before "of 12 replies":
 *     {@code the shape}, {@code the status code}
 * @param why why it could not
 */
public record CouldNotJudge(FaultCategory kind, String what, WhyNotJudged why) {

    public CouldNotJudge {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(what, "what");
        Objects.requireNonNull(why, "why");
        if (what.isBlank()) {
            throw new IllegalArgumentException("a check that could not judge a reply says what it "
                    + "would have looked at");
        }
    }
}
