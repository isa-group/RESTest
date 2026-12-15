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
package io.restest.oracles;

import io.restest.core.oracle.Finding;
import io.restest.core.oracle.WhyNotJudged;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * What an oracle made of one reply: the faults it found, why it could not judge the reply, or
 * neither. The constructor refuses both faults and a reason.
 */
record Judgement(List<Finding> findings, Optional<WhyNotJudged> notJudged) {

    /** Nothing found wrong, or nothing to judge. */
    static final Judgement NOTHING = new Judgement(List.of(), Optional.empty());

    // One per reason, made once, since an oracle may give one for every reply of a run.
    private static final Map<WhyNotJudged, Judgement> COULD_NOT = couldNotByReason();

    Judgement {
        findings = List.copyOf(findings);
        Objects.requireNonNull(notJudged, "notJudged");
        if (!findings.isEmpty() && notJudged.isPresent()) {
            throw new IllegalArgumentException("a rule that found something wrong with a reply "
                    + "has judged it");
        }
    }

    static Judgement of(Finding finding) {
        return new Judgement(List.of(finding), Optional.empty());
    }

    static Judgement couldNot(WhyNotJudged why) {
        return COULD_NOT.get(Objects.requireNonNull(why, "why"));
    }

    private static Map<WhyNotJudged, Judgement> couldNotByReason() {
        Map<WhyNotJudged, Judgement> each = new EnumMap<>(WhyNotJudged.class);
        for (WhyNotJudged why : WhyNotJudged.values()) {
            each.put(why, new Judgement(List.of(), Optional.of(why)));
        }
        return Collections.unmodifiableMap(each);
    }
}
