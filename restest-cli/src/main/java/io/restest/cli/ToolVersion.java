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
package io.restest.cli;

import picocli.CommandLine.IVersionProvider;

/**
 * Answers {@code restest version} and {@code restest --version}: which RESTest this is, and which
 * Java and machine it runs on. The version is the one in the manifest of the jar this class was
 * loaded from, or {@code unknown} when there is none, as with loose classes. The first line is the
 * version alone, for a script that reads one line.
 */
final class ToolVersion implements IVersionProvider {

    @Override
    public String[] getVersion() {
        return new String[] {"RESTest " + describing(), "Java " + System.getProperty("java.version")
                + " (" + System.getProperty("java.vendor") + "), " + System.getProperty("os.name")
                + " " + System.getProperty("os.version") + " " + System.getProperty("os.arch")};
    }

    /** The version this copy of RESTest was built as, or {@code unknown}. */
    static String describing() {
        String version = ToolVersion.class.getPackage().getImplementationVersion();
        return version == null ? "unknown" : version;
    }
}
