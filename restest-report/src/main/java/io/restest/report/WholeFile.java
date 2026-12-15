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
package io.restest.report;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.UncheckedIOException;
import java.io.Writer;
import java.nio.charset.CharsetEncoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Objects;

/**
 * Writes a report file under a temporary name and then renames it, so that a file under its own
 * name is whole: {@link JsonReport} and {@link HtmlReport} write their files this way.
 */
final class WholeFile {

    /** What goes into a file. */
    @FunctionalInterface
    interface Content {
        void writeTo(Writer out) throws IOException;
    }

    private WholeFile() {
    }

    /** The temporary name of a file: beside it, with {@code .partial} added. */
    static Path whileBeingWritten(Path file) {
        Objects.requireNonNull(file, "file");
        return file.resolveSibling(file.getFileName() + ".partial");
    }

    /**
     * Writes the file in place of any file of that name. On failure, it deletes the temporary file
     * if it can, and throws {@link UncheckedIOException}.
     *
     * @param what what the file is, for the message of the exception
     */
    static void write(Path file, String what, Content content) {
        Path partial = whileBeingWritten(file);
        try {
            // An unpaired surrogate, from text cut inside a character, is written as '?': the
            // writer of Files.newBufferedWriter throws on it, and the file would not be written.
            CharsetEncoder utf8 = StandardCharsets.UTF_8.newEncoder()
                    .onMalformedInput(CodingErrorAction.REPLACE)
                    .onUnmappableCharacter(CodingErrorAction.REPLACE);
            try (Writer out = new BufferedWriter(
                    new OutputStreamWriter(Files.newOutputStream(partial), utf8))) {
                content.writeTo(out);
            }
            try {
                Files.move(partial, file, StandardCopyOption.REPLACE_EXISTING,
                        StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException notInOneStep) {
                // The file is then whole or absent, except while it is being renamed.
                Files.move(partial, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            try {
                Files.deleteIfExists(partial);
            } catch (IOException notDeleted) {
                e.addSuppressed(notDeleted);
            }
            throw new UncheckedIOException(what + " could not be written to " + file, e);
        }
    }
}
