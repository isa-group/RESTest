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

import io.restest.core.model.ApiModel;
import io.restest.core.model.Server;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

/**
 * Chooses the address requests go to, and refuses one they could not be sent to, before the run
 * starts rather than once per request. An address given with {@code --url} wins; otherwise the
 * first usable address the document declares. Given without a path of its own, the address keeps
 * the directory the document declares; given with one, that path is used instead. An address that
 * is not {@code http} or {@code https}, names no host, or carries a query string or a fragment is
 * not used; one given with {@code --url} is refused too when it carries a user name or a password.
 */
final class BaseAddress {

    private BaseAddress() {
    }

    /**
     * The address requests will be sent to.
     *
     * @param given what was typed after {@code --url}; {@code null} or blank when nothing was
     * @param model the API as its document describes it: its declared addresses are the fallback,
     *     and its declared directory is kept when {@code given} names none
     * @return the address, with a trailing slash left as written unless a directory was added
     *     after it
     * @throws IllegalArgumentException if {@code given} cannot be used, or no usable address was
     *     found
     */
    static String resolve(String given, ApiModel model) {
        Objects.requireNonNull(model, "model");
        if (given != null && !given.isBlank()) {
            return checked(given.trim(), model);
        }
        return model.servers().stream()
                .filter(Server::isResolved)
                .map(Server::resolvedUrl)
                .filter(BaseAddress::isUsable)
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException(explainMissing(model)));
    }

    private static String checked(String address, ApiModel model) {
        if (address.indexOf('?') >= 0) {
            // Not repeated: what follows the question mark in an address somebody typed is, as
            // often as not, the key the API asks for.
            throw new IllegalArgumentException("the address given with --url carries a query "
                    + "string, which is not repeated here in case it holds a key. Give the address "
                    + "up to its path, such as http://localhost:8080/api/v3, and a key the API asks "
                    + "for in the query with --auth query:<name>=<key>");
        }
        if (hasUserInfo(address)) {
            // Not repeated either: what stands before the @ is a password as often as not, and an
            // address is printed by the run, written into its report and put in front of every
            // curl command it quotes.
            throw new IllegalArgumentException("the address given with --url carries a user name "
                    + "or a password before its host, which is not repeated here. Give the address "
                    + "without them, such as http://localhost:8080/api/v3, and a key the API asks "
                    + "for with --auth");
        }
        if (!isUsable(address)) {
            // Not repeated when it reads as an option: an address left out makes whatever was typed
            // next the address, and that may be --auth with a key stuck to it.
            String what = address.startsWith("-")
                    ? "what was given with --url begins with '-', as an option does, and is not "
                            + "repeated here in case it holds a key. It"
                    : "'" + address + "'";
            throw new IllegalArgumentException(what + " is not somewhere requests can be sent. "
                    + "Give a whole web address with a host and nothing after the path, such as "
                    + "http://localhost:8080/api/v3");
        }
        String directory = namesNoDirectory(address) ? declaredDirectory(address, model) : "";
        if (directory.isEmpty()) {
            return address;
        }
        String machine = address;
        while (machine.endsWith("/")) {
            machine = machine.substring(0, machine.length() - 1);
        }
        return machine + directory;
    }

    // A path of slashes alone names no directory: a trailing slash finishes an address, and does
    // not say that the API sits at the root.
    private static boolean namesNoDirectory(String address) {
        String path = pathWithin(address);
        return path.chars().allMatch(slash -> slash == '/');
    }

    // The first of three readings that applies decides, even when it finds no directory: a
    // declared address on the machine given, then the one the run would use without --url, then
    // any directory a declared address names.
    private static String declaredDirectory(String given, ApiModel model) {
        // Every declared address that can be read, defaults filled in, blanks or not: one with a
        // blank names no machine to match and cannot be sent to, but its directory may be plain.
        List<String> readable = model.servers().stream()
                .map(Server::resolvedUrl)
                .filter(BaseAddress::readable)
                .toList();

        // A document may list a production address under a directory and a local one at the root:
        // the one on the machine given says what holds there.
        Optional<String> theSameMachine = readable.stream()
                .filter(address -> namesTheSameMachine(address, given))
                .findFirst();
        if (theSameMachine.isPresent()) {
            return directoryWithin(theSameMachine.get());
        }

        // Chosen as resolve chooses, so that the two do not drift apart, but an address that is
        // only a path counts too: it lacked a machine, and has one now. Moved to another machine,
        // an API does not move into a directory: no directory here means none.
        Optional<String> wouldHaveBeenUsed = model.servers().stream()
                .filter(Server::isResolved)
                .map(Server::resolvedUrl)
                .filter(address -> isUsable(address) || isOnlyAPath(address))
                .findFirst();
        if (wouldHaveBeenUsed.isPresent()) {
            return directoryWithin(wouldHaveBeenUsed.get());
        }

        // No address the run could use: the first directory a readable address names.
        for (String address : readable) {
            String directory = directoryWithin(address);
            if (!directory.isEmpty()) {
                return directory;
            }
        }
        return "";
    }

    // A path alone, such as /v3, means that path on the machine given. Not //api.example.com/v2,
    // which names a machine of its own, nor a path that could not be sent as it is written.
    private static boolean isOnlyAPath(String declared) {
        if (!declared.startsWith("/") || declared.startsWith("//") || !readable(declared)) {
            return false;
        }
        try {
            new URI(declared);
            return true;
        } catch (URISyntaxException notAPath) {
            return false;
        }
    }

    private static boolean namesTheSameMachine(String declared, String given) {
        try {
            URI one = new URI(declared);
            URI other = new URI(given);
            Optional<String> host = hostOf(one);
            return host.isPresent()
                    && host.get().equalsIgnoreCase(hostOf(other).orElse(null))
                    && protocolOf(declared).equals(protocolOf(given))
                    && portOf(one) == portOf(other);
        } catch (URISyntaxException notAnAddress) {
            return false;
        }
    }

    private static int portOf(URI address) {
        if (address.getPort() != -1) {
            return address.getPort();
        }
        // When URI reads no host, as with an underscore in the name, the port is read from the
        // authority, as hostOf reads the host.
        String authority = address.getRawAuthority();
        if (address.getHost() == null && authority != null
                && authority.matches("[^@:\\[\\]]+:\\d{1,5}")) {
            return Integer.parseInt(authority.substring(authority.lastIndexOf(':') + 1));
        }
        return "https".equalsIgnoreCase(address.getScheme()) ? 443 : 80;
    }

    // URI reads no host in a name with an underscore, as Docker Compose services are often named,
    // though requests reach it: the host is then read from the authority, when that holds only a
    // name and perhaps a port.
    private static Optional<String> hostOf(URI address) {
        if (address.getHost() != null) {
            return Optional.of(address.getHost());
        }
        String authority = address.getRawAuthority();
        if (authority == null || !authority.matches("[^@:\\[\\]]+(:\\d{1,5})?")) {
            return Optional.empty();
        }
        int port = authority.indexOf(':');
        return Optional.of(port == -1 ? authority : authority.substring(0, port));
    }

    // Whether a declared address can say where the API lives, though it may not be sent to: one
    // with no protocol, such as /api/v3, or with a blank may. Not one with a protocol other than
    // http or https, nor one with a query or a fragment, which a typed address may not carry.
    private static boolean readable(String declared) {
        if (declared.isBlank() || declared.indexOf('?') >= 0 || declared.indexOf('#') >= 0) {
            return false;
        }
        String protocol = protocolOf(declared);
        if (protocol.isEmpty()) {
            return true;
        }
        if (!"http".equals(protocol) && !"https".equals(protocol)) {
            return false;
        }
        // An address that names a protocol has to name a machine after it. One written with a
        // slash missing, http:/example.com/v2, names none - and everything after the colon would
        // read as a directory made out of a machine's name.
        return declared.regionMatches(true, protocol.length(), "://", 0, 3);
    }

    // Read without a parser, which refuses an address with a blank: the protocol is what comes
    // before the first colon, unless a slash comes first.
    private static String protocolOf(String address) {
        int colon = address.indexOf(':');
        int slash = address.indexOf('/');
        return colon > 0 && (slash < 0 || colon < slash)
                ? address.substring(0, colon).toLowerCase(Locale.ROOT) : "";
    }

    // No directory from a path that does not start at the root, such as api.example/v2, which may
    // be a machine; nor from one URI refuses, with a blank, a space or a half-written escape.
    private static String directoryWithin(String address) {
        String path = pathWithin(address);
        if (!path.startsWith("/")) {
            return "";
        }
        try {
            new URI(path);
        } catch (URISyntaxException notAPath) {
            return "";
        }
        while (path.endsWith("/")) {
            path = path.substring(0, path.length() - 1);
        }
        return path;
    }

    // As written: decoding %2F or %3F would change the resource named, or add a query. An address
    // URI refuses, such as https://{customer}.example.com/v2, is read by hand: after :// or //,
    // the path begins at the first slash.
    private static String pathWithin(String address) {
        try {
            String path = new URI(address).getRawPath();
            return path == null ? "" : path;
        } catch (URISyntaxException notAnAddress) {
            String afterTheMachine = address;
            int protocol = afterTheMachine.indexOf("://");
            if (protocol >= 0) {
                afterTheMachine = afterTheMachine.substring(protocol + 3);
            } else if (afterTheMachine.startsWith("//")) {
                afterTheMachine = afterTheMachine.substring(2);
            }
            int slash = afterTheMachine.indexOf('/');
            return slash < 0 ? "" : afterTheMachine.substring(slash);
        }
    }

    private static boolean hasUserInfo(String address) {
        try {
            return new URI(address).getRawUserInfo() != null;
        } catch (URISyntaxException notAnAddress) {
            return false;
        }
    }

    // A host is required, which refuses the lone "/" a document with no declared address is read
    // as; a query or a fragment is refused, since each request adds its path and query after it.
    private static boolean isUsable(String address) {
        URI parsed;
        try {
            parsed = new URI(address);
        } catch (URISyntaxException notAnAddress) {
            return false;
        }
        String protocol = parsed.getScheme() == null
                ? "" : parsed.getScheme().toLowerCase(Locale.ROOT);
        return ("http".equals(protocol) || "https".equals(protocol))
                && hostOf(parsed).isPresent()
                && parsed.getRawQuery() == null
                && parsed.getRawFragment() == null;
    }

    private static String explainMissing(ApiModel model) {
        Optional<String> unusable = model.servers().stream()
                .map(Server::url)
                .findFirst();
        String because = unusable
                .map(url -> "the document names '" + url + "', which is not one")
                .orElse("the document names none");
        return "there is nowhere to send the requests: " + because + ". Say where the API is "
                + "running with --url, for instance --url http://localhost:8080";
    }
}
