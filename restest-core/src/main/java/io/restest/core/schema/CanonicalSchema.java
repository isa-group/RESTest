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
package io.restest.core.schema;

/**
 * The shape of a value, as the parser reads a JSON Schema of OpenAPI 2.0, 3.0 or 3.1: one of eleven
 * records, each with its {@link SchemaMetadata}. {@link AnySchema} constrains a value by its
 * metadata alone, {@link NothingSchema} accepts no value, and {@link UnsupportedSchema} is a shape
 * RESTest could not represent.
 */
public sealed interface CanonicalSchema
        permits AnySchema, ArraySchema, BooleanSchema, ChoiceSchema, NothingSchema, NullSchema,
                NumberSchema,
                ObjectSchema, SchemaReference, StringSchema, UnsupportedSchema {

    SchemaMetadata metadata();
}
