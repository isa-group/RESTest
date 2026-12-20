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

/**
 * Holds the domain model of RESTest, the interfaces its other modules implement, and code they
 * share, such as the readers of JSON and YAML and the stream of events of a run.
 */
module io.restest.core {
    requires com.fasterxml.jackson.core;
    requires org.yaml.snakeyaml;

    exports io.restest.core.auth;
    exports io.restest.core.codec;
    exports io.restest.core.event;
    exports io.restest.core.exec;
    exports io.restest.core.gen;
    exports io.restest.core.execution;
    exports io.restest.core.json;
    exports io.restest.core.model;
    exports io.restest.core.oracle;
    exports io.restest.core.schema;
    exports io.restest.core.settings;
    exports io.restest.core.spec;
    exports io.restest.core.store;
}
