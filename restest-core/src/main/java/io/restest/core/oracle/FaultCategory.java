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
 * One kind of fault an API can have, named by a number of the Web Fuzzing Commons catalogue, which
 * several testing tools share so that their counts can be compared. Since its version 0.9.0 the
 * catalogue also gives each kind a key in words, such as {@code HTTP_STATUS_500}, which it says is
 * meant never to change, and would change only in a new major version; its numbers have changed
 * once.
 *
 * <p>The catalogue leaves the numbers 900 to 999 to each tool, for kinds of its own:
 * {@link WfcFault} lists the catalogue, and {@link RestestFault} the kinds RESTest numbers itself.
 */
public interface FaultCategory {

    /**
     * The number of the kind in the catalogue, such as {@code 100}, or, from 900 to 999, one a tool
     * gives a kind of its own. Within one version of the catalogue, it tells the kinds apart.
     */
    int code();

    /**
     * The catalogue's key for this kind, such as {@code HTTP_STATUS_500}, on which counts made
     * under two versions of the catalogue are matched. A kind of a tool's own has no key in the
     * catalogue; by default, its key is {@code RESTEST_} and its number, {@code RESTEST_950}.
     */
    default String id() {
        return "RESTEST_" + code();
    }

    /**
     * What the catalogue calls this kind of fault, for example "HTTP Status 500", or what the tool
     * calls a kind of its own.
     */
    String descriptiveName();

    /**
     * The name the catalogue suggests for a test that reproduces this fault, such as
     * {@code causes500_internalServerError}, or the tool's own for a kind of its own.
     * {@code report.json} writes it.
     */
    String testCaseLabel();

    /** How the catalogue writes this category in one piece: {@code F100:HTTP Status 500}. */
    default String label() {
        return "F" + code() + ":" + descriptiveName();
    }
}
