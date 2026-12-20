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

/**
 * The kinds of fault RESTest reports that the shared catalogue has no number for, numbered by
 * RESTest from the 900s the catalogue leaves to each tool: an API answering {@code 201} where its
 * document declares only {@code 200}, or {@code application/problem+json} where it declares
 * {@code application/json}.
 *
 * <p>Their names are RESTest's own, and their keys start with {@code RESTEST_}, so that none is
 * taken for a kind of the catalogue. Another tool may count the same disagreement under another
 * number, so a count of these compares only with a count from RESTest.
 */
public enum RestestFault implements FaultCategory {

    UNDECLARED_STATUS_CODE(920, "A Status Code The Document Does Not Declare",
            "returnsUndeclaredStatusCode"),
    UNDECLARED_CONTENT_TYPE(921, "A Content Type The Document Does Not Declare",
            "returnsUndeclaredContentType");

    private final int code;
    private final String descriptiveName;
    private final String testCaseLabel;

    RestestFault(int code, String descriptiveName, String testCaseLabel) {
        this.code = code;
        this.descriptiveName = descriptiveName;
        this.testCaseLabel = testCaseLabel;
    }

    @Override
    public int code() {
        return code;
    }

    /**
     * {@code RESTEST_} followed by the name of the constant, such as
     * {@code RESTEST_UNDECLARED_STATUS_CODE}.
     */
    @Override
    public String id() {
        return "RESTEST_" + name();
    }

    @Override
    public String descriptiveName() {
        return descriptiveName;
    }

    @Override
    public String testCaseLabel() {
        return testCaseLabel;
    }
}
