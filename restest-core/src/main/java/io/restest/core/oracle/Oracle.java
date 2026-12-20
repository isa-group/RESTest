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

import io.restest.core.execution.Interaction;
import io.restest.core.model.ApiModel;
import java.util.List;

/**
 * A rule that judges one interaction against the document of the API, and reports each fault it
 * finds, such as a server error or a reply whose body does not have the shape the document gives.
 *
 * <p>An oracle that cannot tell reports nothing: a rule that guesses reports faults in APIs that
 * work. An oracle RESTest ships also has a switch among the settings, so that a run can do without
 * it.
 */
public interface Oracle {

    /** A short name, in lower case with hyphens, such as {@code server-error}. */
    String name();

    /** One sentence saying what this oracle checks. */
    String description();

    /**
     * The faults this oracle finds in {@code interaction}, judged against the document of the API;
     * empty when it finds none or cannot tell.
     */
    List<Finding> judge(Interaction interaction, ApiModel api);
}
