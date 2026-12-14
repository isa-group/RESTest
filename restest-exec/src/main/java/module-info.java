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

/** Sends requests to the API under test and reports what was sent and what came back. */
module io.restest.exec {
    requires transitive io.restest.core;
    // From the artifact okhttp-jvm: in OkHttp 5 the artifact okhttp holds no classes.
    requires okhttp3;

    exports io.restest.exec;

    provides io.restest.core.exec.HttpEngine with io.restest.exec.OkHttpEngine;
}
