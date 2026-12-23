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

import java.io.File;
import java.io.FileReader;
import java.io.IOException;
import java.io.LineNumberReader;
import java.io.Reader;
import java.io.Serial;
import java.io.StreamTokenizer;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Reads the files of arguments of a command line: {@code @name} stands for the words the file
 * holds, which may name other files the same way, and {@code @@word} for {@code @word}. Read here
 * rather than by the command-line framework, picocli, so that the words the command looks through
 * for a key are those it acts on, the framework reads no pipe a second time, and a file that cannot
 * be read, such as a directory, is a mistake in what was typed rather than a stack trace. The rules
 * are the framework's: spaces and line breaks separate words; a single or double quotation mark
 * keeps a word whole and reads a backslash in it; {@code #} begins a comment to the end of the
 * line; a lone {@code @}, or a name that is no file the program may read, is a word as it is;
 * within one argument a file is read once; files after {@code --} are read too.
 */
final class FilesOfArguments {

    private FilesOfArguments() {
    }

    /** One argument as it was given: a word, or a file of arguments with what it holds. */
    sealed interface Given permits Word, ReadFrom {
    }

    /** A word, typed or found in a file. */
    record Word(String text) implements Given {
    }

    /**
     * A file of arguments, and what it holds.
     *
     * @param name the file, as it was named after the {@code @}
     * @param holds its words and the files it names, in order
     */
    record ReadFrom(String name, List<Given> holds) implements Given {

        ReadFrom {
            holds = List.copyOf(holds);
        }
    }

    /** A file of arguments that is there, and could not be read. */
    static final class CannotBeRead extends Exception {

        @Serial
        private static final long serialVersionUID = 1L;

        CannotBeRead(String said) {
            super(said, null, false, false);
        }
    }

    /**
     * Every argument, with each file of arguments read.
     *
     * @param arguments what was typed
     * @return each argument as it was given, the files with what they hold
     * @throws CannotBeRead when a file named with {@code @} is there and cannot be read, with a
     *     sentence saying which and why
     */
    static List<Given> read(List<String> arguments) throws CannotBeRead {
        List<Given> given = new ArrayList<>();
        for (String argument : arguments) {
            // A fresh memory of the files read for each argument, and never forgotten while it is
            // read: the framework's rule, which reads a file named twice in one argument once.
            given.addAll(readOne(argument, new HashSet<>()));
        }
        return given;
    }

    /**
     * The words the command is handed: every file of arguments in the place of its name.
     *
     * @param given each argument as it was given
     * @return the words, in order
     */
    static List<String> words(List<Given> given) {
        List<String> words = new ArrayList<>();
        for (Given argument : given) {
            switch (argument) {
                case Word word -> words.add(word.text());
                case ReadFrom file -> words.addAll(words(file.holds()));
            }
        }
        return words;
    }

    private static List<Given> readOne(String argument, Set<String> alreadyRead)
            throws CannotBeRead {
        if (argument.length() < 2 || !argument.startsWith("@")) {
            return List.of(new Word(argument));
        }
        String name = argument.substring(1);
        if (name.startsWith("@")) {
            return List.of(new Word(name));
        }
        File file = new File(name);
        // The framework's own test: a name it may not read is a word as it is, which is how an
        // argument that happens to begin with @ reaches the command as it was typed.
        if (!file.canRead()) {
            return List.of(new Word(argument));
        }
        if (!alreadyRead.add(file.getAbsolutePath())) {
            return List.of();
        }
        List<Given> holds = new ArrayList<>();
        for (String word : wordsIn(name, file)) {
            holds.addAll(readOne(word, alreadyRead));
        }
        return List.of(new ReadFrom(name, holds));
    }

    // Split exactly where the framework splits the words of a file.
    private static List<String> wordsIn(String name, File file) throws CannotBeRead {
        if (file.isDirectory()) {
            throw new CannotBeRead("@" + name + " names a file of arguments, and it is a directory");
        }
        // Read by the name as typed, in the characters the program reads text in, through a reader
        // that makes every line break one character, as the framework reads it: the same file,
        // however the name reaches it, and the same words, whichever editor wrote it.
        try (Reader reader = new LineNumberReader(new FileReader(file))) {
            StreamTokenizer words = new StreamTokenizer(reader);
            words.resetSyntax();
            words.wordChars(' ', 255);
            words.whitespaceChars(0, ' ');
            words.quoteChar('"');
            words.quoteChar('\'');
            words.commentChar('#');
            List<String> found = new ArrayList<>();
            while (words.nextToken() != StreamTokenizer.TT_EOF) {
                found.add(words.sval);
            }
            return found;
        } catch (IOException | RuntimeException unreadable) {
            throw new CannotBeRead("@" + name + " names a file of arguments, and it cannot be read: "
                    + unreadable.getMessage());
        }
    }
}
