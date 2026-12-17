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
/** Reads an OpenAPI document into RESTest's model of the API. */
module io.restest.spec {
    requires transitive io.restest.core;
    requires swagger.parser.core;
    requires swagger.parser.v3;
    requires io.swagger.v3.core;
    requires io.swagger.v3.oas.models;
    requires org.yaml.snakeyaml;

    exports io.restest.spec;

    provides io.restest.core.spec.SpecificationParser with io.restest.spec.SwaggerSpecificationParser;
}
