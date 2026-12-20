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
 * The command line, {@code restest}: it builds a run from every other module and drives its
 * request loop, and it is the only module that reads the environment or ends the program.
 */
module io.restest.cli {
    requires info.picocli;
    requires io.restest.core;
    requires io.restest.spec;
    requires io.restest.gen;
    requires io.restest.exec;
    requires io.restest.store;
    requires io.restest.oracles;
    requires io.restest.report;
}
