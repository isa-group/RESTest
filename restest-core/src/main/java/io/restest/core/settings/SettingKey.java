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
package io.restest.core.settings;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * One thing about the tool that somebody can change, and everything a person needs to know to
 * change it: which group it belongs to, what it is called, what kind of value it takes, and what it
 * does.
 *
 * <p>The list of them - {@link #all()} - is the whole of what can be configured. It is what
 * {@code --print-settings} prints, what a misspelt key is measured against when the tool offers the
 * name it thinks was meant, and what a test compares against {@link Settings} itself, so that a
 * number added to the tool without a key here is caught rather than being quietly unreachable.
 *
 * <p>Every key is written the same way everywhere it can be typed. {@code engine.maxConcurrency} in
 * a file and after {@code --set}; {@code RESTEST_ENGINE_MAX_CONCURRENCY} in the environment, where
 * only capitals and underscores are usual. A person learns one name.
 *
 * @param group which part of the tool this belongs to
 * @param name what it is called inside that group
 * @param kind what sort of value it takes
 * @param meaning what it does, in one line, as printed beside it
 */
public record SettingKey(String group, String name, SettingKind kind, String meaning) {

    /** How every environment variable naming a setting begins. */
    public static final String ENVIRONMENT_PREFIX = "RESTEST_";

    public SettingKey {
        Objects.requireNonNull(group, "group");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(meaning, "meaning");
    }

    /** How this key is written in a file and after {@code --set}. */
    public String fullName() {
        return group + "." + name;
    }

    /**
     * How this key is written as an environment variable.
     *
     * <p>The same words, in the spelling environments use: capitals, and an underscore wherever the
     * name has a capital letter of its own. {@code engine.maxConcurrency} becomes
     * {@code RESTEST_ENGINE_MAX_CONCURRENCY}.
     *
     * @return the variable's name
     */
    public String environmentName() {
        StringBuilder written = new StringBuilder(ENVIRONMENT_PREFIX)
                .append(group.toUpperCase(Locale.ROOT))
                .append('_');
        for (int at = 0; at < name.length(); at++) {
            char letter = name.charAt(at);
            if (Character.isUpperCase(letter) && at > 0) {
                written.append('_');
            }
            written.append(Character.toUpperCase(letter));
        }
        return written.toString();
    }

    /** Every setting there is, in the order {@code --print-settings} prints them. */
    public static List<SettingKey> all() {
        return ALL;
    }

    /** The groups there are, in printing order. */
    public static List<String> groups() {
        return List.of("engine", "schedule", "generation", "mutation", "sequences", "memory",
                "document", "checks", "report");
    }

    /**
     * The setting with this name.
     *
     * @param fullName the name as it is written in a file or after {@code --set}
     * @return that setting, or nothing if there is none
     */
    public static Optional<SettingKey> named(String fullName) {
        return Optional.ofNullable(BY_NAME.get(fullName));
    }

    /**
     * The setting whose name this one most looks like, for telling somebody who misspelt one what
     * they probably meant.
     *
     * <p>Nothing is offered when nothing is close. A suggestion that is wrong is worse than none:
     * somebody who typed {@code engine.threads} and is told to try {@code report.writeUpsInTotal}
     * learns that the tool is guessing, and stops reading what it says.
     *
     * @param fullName what was typed
     * @return the nearest real name, when one is near enough to be worth offering
     */
    public static Optional<SettingKey> nearestTo(String fullName) {
        String typed = fullName == null ? "" : fullName.trim().toLowerCase(Locale.ROOT);
        // A quarter of what was typed, so a short name has to be nearly right and a long one may be
        // a few letters out. Below one, nothing is ever offered for an empty or one-letter guess.
        int asFarAsIsWorthIt = Math.max(1, typed.length() / 4);
        SettingKey nearest = null;
        int nearestDistance = Integer.MAX_VALUE;
        for (SettingKey key : ALL) {
            int distance = distanceBetween(typed, key.fullName().toLowerCase(Locale.ROOT));
            if (distance < nearestDistance) {
                nearestDistance = distance;
                nearest = key;
            }
        }
        return nearestDistance <= asFarAsIsWorthIt ? Optional.ofNullable(nearest) : Optional.empty();
    }

    /**
     * How many single-letter changes turn one piece of text into the other.
     *
     * <p>The ordinary edit distance, written out rather than taken from a library, because this is
     * the only place in the tool that needs one and it is a dozen lines.
     */
    private static int distanceBetween(String one, String other) {
        int[] previous = new int[other.length() + 1];
        int[] current = new int[other.length() + 1];
        for (int column = 0; column <= other.length(); column++) {
            previous[column] = column;
        }
        for (int row = 1; row <= one.length(); row++) {
            current[0] = row;
            for (int column = 1; column <= other.length(); column++) {
                int substitution = previous[column - 1]
                        + (one.charAt(row - 1) == other.charAt(column - 1) ? 0 : 1);
                current[column] = Math.min(substitution,
                        Math.min(previous[column] + 1, current[column - 1] + 1));
            }
            int[] swapped = previous;
            previous = current;
            current = swapped;
        }
        return previous[other.length()];
    }

    private static SettingKey key(String group, String name, SettingKind kind, String meaning) {
        return new SettingKey(group, name, kind, meaning);
    }

    private static final List<SettingKey> ALL = List.of(
            key("engine", "connectTimeout", SettingKind.LENGTH_OF_TIME,
                    "how long to wait for the API to accept a connection at all"),
            key("engine", "readTimeout", SettingKind.LENGTH_OF_TIME,
                    "how long to wait for the API to answer once connected"),
            key("engine", "writeTimeout", SettingKind.LENGTH_OF_TIME,
                    "how long to wait while sending a request body"),
            key("engine", "callTimeout", SettingKind.LENGTH_OF_TIME,
                    "the longest one request may take, its whole reply included, however slowly "
                            + "that arrives"),
            key("engine", "minConcurrency", SettingKind.WHOLE_NUMBER,
                    "the fewest requests kept in flight, however badly the API behaves"),
            key("engine", "initialConcurrency", SettingKind.WHOLE_NUMBER,
                    "how many requests are in flight before anything is known about the API"),
            key("engine", "maxConcurrency", SettingKind.WHOLE_NUMBER,
                    "the most requests ever in flight at once. 1 for a fragile API"),
            key("engine", "limitTheRate", SettingKind.YES_OR_NO,
                    "whether the run keeps to mostRequestsPerMinute as well; on by itself once "
                            + "that is named"),
            key("engine", "mostRequestsPerMinute", SettingKind.WHOLE_NUMBER,
                    "the most requests a minute while the rate is limited, evenly spaced: 600 "
                            + "is one every tenth of a second"),
            key("engine", "slowdownFactor", SettingKind.NUMBER,
                    "how much slower than a running average of the API's recent answers counts "
                            + "as the API struggling"),
            key("engine", "maxRetainedResponseBytes", SettingKind.WHOLE_NUMBER,
                    "how much of a reply body is kept in memory"),
            key("engine", "followRedirects", SettingKind.YES_OR_NO,
                    "whether a redirection is followed instead of being reported"),
            key("engine", "userAgent", SettingKind.TEXT,
                    "what the tool calls itself in the User-Agent header"),

            key("schedule", "workAheadFactor", SettingKind.WHOLE_NUMBER,
                    "how many requests may await an answer, as a multiple of maxConcurrency"),
            key("schedule", "announcementsAllowedToPileUp", SettingKind.WHOLE_NUMBER,
                    "how many announcements may await the reports before the run pauses"),
            key("schedule", "stragglerGrace", SettingKind.LENGTH_OF_TIME,
                    "how long past the engine's own timeout, once the time is up, to wait for "
                            + "answers already asked for"),
            key("schedule", "interruptGrace", SettingKind.LENGTH_OF_TIME,
                    "how long a run stopped from outside waits for answers already asked for"),
            key("schedule", "openingLap", SettingKind.YES_OR_NO,
                    "whether a run starts by sending every operation once, the request likeliest to work"),
            key("schedule", "openingLapPatience", SettingKind.LENGTH_OF_TIME,
                    "how long each step of that opening lap waits for the answers to the one before"),
            key("schedule", "stopWhenTheOpeningLapIsRefused", SettingKind.YES_OR_NO,
                    "whether a run stops sending once the API has answered 401 to every request "
                            + "of its opening lap"),
            key("schedule", "waitWhenToldTo", SettingKind.YES_OR_NO,
                    "whether an operation the API answers 429, or 503 with Retry-After, is left "
                            + "alone for as long as the API asks"),
            key("schedule", "firstGuessedWait", SettingKind.LENGTH_OF_TIME,
                    "how long it is left alone the first time the API does not say, doubled "
                            + "each time it is told again"),
            key("schedule", "longestGuessedWait", SettingKind.LENGTH_OF_TIME,
                    "the longest that doubling goes"),
            key("schedule", "stopAfterRequests", SettingKind.YES_OR_NO,
                    "whether a run stops once it has sent a set number of requests, before its "
                            + "budget is spent"),
            key("schedule", "requestsBeforeStopping", SettingKind.WHOLE_NUMBER,
                    "how many requests that is"),
            key("schedule", "interruptWritingGrace", SettingKind.LENGTH_OF_TIME,
                    "how long a run stopped from outside is then given to write what it found"),
            key("schedule", "interruptLookingGrace", SettingKind.LENGTH_OF_TIME,
                    "how long it then gives its directory to say what was written, when writing "
                            + "did not finish"),

            key("generation", "optionalNestingDepth", SettingKind.WHOLE_NUMBER,
                    "below this depth, only what the description insists on is built"),
            key("generation", "hardNestingDepth", SettingKind.WHOLE_NUMBER,
                    "where building stops, however insistent the description is"),
            key("generation", "usualLongestString", SettingKind.WHOLE_NUMBER,
                    "the longest word invented when the description does not demand more"),
            key("generation", "longestString", SettingKind.WHOLE_NUMBER,
                    "beyond this, a demanded length is declined rather than built"),
            key("generation", "lowestNumber", SettingKind.NUMBER,
                    "where an invented number starts, when the description states no bottom, "
                            + "unless its top is lower"),
            key("generation", "roomAboveIt", SettingKind.NUMBER,
                    "how far above that it may go, when the description states no top; and below "
                            + "a top beneath lowestNumber"),
            key("generation", "decimalPlaces", SettingKind.WHOLE_NUMBER,
                    "decimal places for a number allowed to have them"),
            key("generation", "usualMostItems", SettingKind.WHOLE_NUMBER,
                    "the most items put in a list when the description does not demand more"),
            key("generation", "mostItems", SettingKind.WHOLE_NUMBER,
                    "beyond this, a demanded number of items is declined rather than built"),
            key("generation", "optionalPropertyChance", SettingKind.NUMBER,
                    "how often an optional property is included anyway, between 0 and 1"),
            key("generation", "optionalBodyChance", SettingKind.NUMBER,
                    "how often a request that merely accepts a body sends it anyway, between 0 "
                            + "and 1; a GET or a HEAD never does"),
            key("generation", "optionalParameterContinueChance", SettingKind.NUMBER,
                    "how often one more optional parameter is added on top of the ones already "
                            + "chosen, between 0 and 1"),
            key("generation", "optionalParametersBySize", SettingKind.YES_OR_NO,
                    "whether how many optional parameters go in is drawn first, favouring few; "
                            + "off, each is decided on its own at optionalBodyChance"),
            key("generation", "nullInOneIn", SettingKind.WHOLE_NUMBER,
                    "one time in this many, a value allowed to be absent is sent as nothing"),
            key("generation", "uniqueAttempts", SettingKind.WHOLE_NUMBER,
                    "how many times a fresh element is attempted for a list of distinct items"),
            key("generation", "sendableAttempts", SettingKind.WHOLE_NUMBER,
                    "how many times a value is invented again after an unsendable one"),
            key("generation", "writableBodyAttempts", SettingKind.WHOLE_NUMBER,
                    "how many bodies are drawn while looking for one its media type can carry"),
            key("generation", "impliedFormats", SettingKind.YES_OR_NO,
                    "whether an invented word takes the kind its name or description implies, "
                            + "such as an e-mail address for email, where none is declared"),
            key("generation", "impliedFormatChance", SettingKind.NUMBER,
                    "how often it does where a kind is implied, between 0 and 1; the rest are "
                            + "ordinary invented words"),
            key("generation", "omitHalProperties", SettingKind.YES_OR_NO,
                    "whether _links and _embedded, which HAL keeps for what a server writes, are "
                            + "taken out of every body before it is sent"),
            key("generation", "freshWhereMade", SettingKind.YES_OR_NO,
                    "whether, in the body of a POST, a property the API has shown values for is "
                            + "sometimes invented afresh, so that what is made is not a copy of "
                            + "something that exists; identifiers never are"),
            key("generation", "freshWhereMadeChance", SettingKind.NUMBER,
                    "how often it happens, between 0 and 1, decided once for each body"),
            key("generation", "changedValueAttempts", SettingKind.WHOLE_NUMBER,
                    "how many times a fresh value is asked for, to change one value in a thing "
                            + "the API returned"),
            key("generation", "usualRepetitions", SettingKind.WHOLE_NUMBER,
                    "how many times an open-ended repetition runs in a word built to a pattern, "
                            + "unless the length demanded needs more"),

            key("mutation", "violations", SettingKind.YES_OR_NO,
                    "whether accepted requests are changed in ways the description forbids"),
            key("mutation", "dropRequired", SettingKind.YES_OR_NO,
                    "leave out a parameter or body property the description says is required"),
            key("mutation", "wrongLocation", SettingKind.YES_OR_NO,
                    "send a required parameter in the query, a header or a cookie other than its own"),
            key("mutation", "wrongType", SettingKind.YES_OR_NO,
                    "send a value of another kind, such as a word where a number is declared"),
            key("mutation", "outsideABound", SettingKind.YES_OR_NO,
                    "send a value one step past a limit the description states"),
            key("mutation", "breakAnEnumeration", SettingKind.YES_OR_NO,
                    "send a value that is not on the closed list the description states"),
            key("mutation", "breakAPattern", SettingKind.YES_OR_NO,
                    "send a word the stated pattern refuses"),
            key("mutation", "breakAFormat", SettingKind.YES_OR_NO,
                    "send a word that looks like the stated format but is not, such as 2021-02-30 "
                            + "for a date"),
            key("mutation", "sendNull", SettingKind.YES_OR_NO,
                    "send null for a body property that may not be null"),
            key("mutation", "sendEmpty", SettingKind.YES_OR_NO,
                    "send an empty word, list or object where the description forbids one"),
            key("mutation", "oversize", SettingKind.YES_OR_NO,
                    "send a word or list far longer than the longest the description allows"),
            key("mutation", "wrongRoot", SettingKind.YES_OR_NO,
                    "send the whole body as another kind of thing, such as a list where an object "
                            + "is declared"),
            key("mutation", "emptyBody", SettingKind.YES_OR_NO,
                    "send a body of no bytes at all where the description requires one"),
            key("mutation", "notJson", SettingKind.YES_OR_NO,
                    "send a body that is not JSON: the accepted one cut off or broken, or plain "
                            + "words"),
            key("mutation", "wrongContentType", SettingKind.YES_OR_NO,
                    "send the accepted body under a media type the description does not offer"),
            key("mutation", "beyondItsWidth", SettingKind.YES_OR_NO,
                    "send a number past what its declared format holds, such as 2147483648 for "
                            + "int32"),
            key("mutation", "acceptedKept", SettingKind.WHOLE_NUMBER,
                    "how many of each operation's accepted requests are kept to be changed, newest first"),
            key("mutation", "oversizedLength", SettingKind.WHOLE_NUMBER,
                    "how long an oversized word is in characters, and a far too wide number in "
                            + "digits"),
            key("mutation", "oversizedItems", SettingKind.WHOLE_NUMBER,
                    "how many items an oversized list has"),

            key("sequences", "readAfterDelete", SettingKind.YES_OR_NO,
                    "create a thing, delete it, then read it and what hangs from it: is it gone?"),
            key("sequences", "deleteTwice", SettingKind.YES_OR_NO,
                    "create a thing and delete it twice: is the second deletion answered calmly?"),
            key("sequences", "writeUnderDeleted", SettingKind.YES_OR_NO,
                    "create a thing, delete it, then add or change something under it"),
            key("sequences", "putTwice", SettingKind.YES_OR_NO,
                    "create a thing and send it the same PUT twice, reading it after each"),
            key("sequences", "safeGet", SettingKind.YES_OR_NO,
                    "create a thing, read it, send other reads, then read it again: unchanged?"),
            key("sequences", "createTwice", SettingKind.YES_OR_NO,
                    "send the same creation twice"),

            key("memory", "mostValuesUnderOneName", SettingKind.WHOLE_NUMBER,
                    "how many values the run remembers under any one name, and things of any "
                            + "one kind. 0 remembers none"),
            key("memory", "mostNames", SettingKind.WHOLE_NUMBER,
                    "how many different names, shapes and kinds of thing are remembered at all; "
                            + "a new one makes room by letting go of the one heard of longest ago"),
            key("memory", "longestValueKept", SettingKind.WHOLE_NUMBER,
                    "how long one remembered word or number may be, written out"),
            key("memory", "longestReplyRead", SettingKind.WHOLE_NUMBER,
                    "the largest reply the run reads looking for values to remember"),
            key("memory", "asDeepAsAReplyIsRead", SettingKind.WHOLE_NUMBER,
                    "how far into a reply, or an accepted request's body, that search goes"),
            key("memory", "identifiersByResource", SettingKind.YES_OR_NO,
                    "whether a gap such as {petId} in /pets/{petId} is filled from the ids of the "
                            + "pets the API returned; off, only a value named petId fills it"),
            key("memory", "identifiersByResourceFirst", SettingKind.YES_OR_NO,
                    "whether those pets are asked before any value named petId; off, the name is "
                            + "asked first"),
            key("memory", "rememberAcceptedRequests", SettingKind.YES_OR_NO,
                    "whether the values a request carried are remembered too when the API accepted "
                            + "it, such as the password a registration was accepted with"),
            key("memory", "pluralIdentifiers", SettingKind.YES_OR_NO,
                    "whether a gap such as {ids} in /persons/{ids} is filled like {id}, with the "
                            + "id of one of the persons the API returned; only while "
                            + "identifiersByResource is on"),
            key("memory", "namesByResource", SettingKind.YES_OR_NO,
                    "whether a gap such as {productName} is filled with the name of one of the "
                            + "products the API returned, a plain list of words included; only "
                            + "while identifiersByResource is on"),

            key("document", "fetchTimeout", SettingKind.LENGTH_OF_TIME,
                    "how long to wait for a description fetched over the network"),
            key("document", "mostBytesRead", SettingKind.WHOLE_NUMBER,
                    "the largest description that is read at all"),

            key("checks", "internalServerError", SettingKind.YES_OR_NO,
                    "report a reply of 500, which says the API fell over while handling the "
                            + "request (F100)"),
            key("checks", "otherServerError", SettingKind.YES_OR_NO,
                    "report a reply of a server error other than 500 and 501, such as 503 (F121)"),
            key("checks", "replyOffSchema", SettingKind.YES_OR_NO,
                    "report a reply whose body is not the shape the document gives for its status "
                            + "code and media type (F200)"),
            key("checks", "notImplemented", SettingKind.YES_OR_NO,
                    "report a reply of 501, not implemented, to an operation the document declares "
                            + "(F205)"),
            key("checks", "invalidDataAccepted", SettingKind.YES_OR_NO,
                    "report a request broken on purpose, with one thing the document forbids, "
                            + "that the API accepted (F206)"),
            key("checks", "noReplyInTime", SettingKind.YES_OR_NO,
                    "report a request that got no reply, on a connection open to the API, before "
                            + "RESTest stopped waiting (F312)"),
            key("checks", "undeclaredStatusCode", SettingKind.YES_OR_NO,
                    "report a reply whose status code, below 500, the document does not declare for "
                            + "the operation (F920)"),
            key("checks", "undeclaredContentType", SettingKind.YES_OR_NO,
                    "report a reply with a body whose content type the document does not declare "
                            + "for its status code, below 500 (F921)"),
            key("checks", "failOnWarnings", SettingKind.YES_OR_NO,
                    "end the run with 1 when it found warnings, as it does for errors"),

            key("report", "writeUpsPerOperationAndKind", SettingKind.WHOLE_NUMBER,
                    "how many faults of one kind, on one operation, are written out whole"),
            key("report", "writeUpsInTotal", SettingKind.WHOLE_NUMBER,
                    "and how many in the whole file"),
            key("report", "mostBodyBytesKept", SettingKind.WHOLE_NUMBER,
                    "how much of any one body the report quotes"),
            key("report", "faultsShownOnTheConsole", SettingKind.WHOLE_NUMBER,
                    "how many faults are printed in full before the screen stops being the place"),
            key("report", "warningsShownOnTheConsole", SettingKind.WHOLE_NUMBER,
                    "and how many of those may be warnings, so that errors found later still have "
                            + "room"),
            key("report", "skippedOperationsShownOnTheConsole", SettingKind.WHOLE_NUMBER,
                    "how many operations that could not be tested are named on the screen"),
            key("report", "detailsShownPerFault", SettingKind.WHOLE_NUMBER,
                    "how many of a fault's particulars are printed under it on the screen"),
            key("report", "commonestStatusCodesListed", SettingKind.WHOLE_NUMBER,
                    "how many of the status codes answered most the report lists"),
            key("report", "timelineIntervals", SettingKind.WHOLE_NUMBER,
                    "how many equal intervals, up to 10000, the budget is cut into for the run "
                            + "over time in the report"),
            key("report", "html", SettingKind.YES_OR_NO,
                    "write report.html beside report.json: the same run, as a page to open in a "
                            + "browser"));

    private static final Map<String, SettingKey> BY_NAME = byName();

    private static Map<String, SettingKey> byName() {
        Map<String, SettingKey> named = new LinkedHashMap<>();
        for (SettingKey key : ALL) {
            if (named.put(key.fullName(), key) != null) {
                throw new IllegalStateException("two settings are both called " + key.fullName());
            }
        }
        return Map.copyOf(named);
    }
}
