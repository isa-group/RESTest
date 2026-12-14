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
package io.restest.exec;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketException;
import javax.net.SocketFactory;
import okhttp3.Connection;
import okhttp3.Interceptor;
import okhttp3.Protocol;
import okhttp3.Response;

/**
 * Marks a plain connection that an HTTP/1.0 reply without {@code keep-alive} will close, so that
 * OkHttp sends the next request on another. OkHttp must open its connections with
 * {@link #sockets()} and run this as a network interceptor. A connection over TLS is not marked.
 */
final class ConnectionsTheApiCloses implements Interceptor {

    static SocketFactory sockets() {
        return new Sockets();
    }

    @Override
    public Response intercept(Chain chain) throws IOException {
        Response response = chain.proceed(chain.request());
        Connection connection = chain.connection();
        if (connection != null && connection.socket() instanceof ApiSocket socket
                && closesAfter(response)) {
            socket.markClosing();
        }
        return response;
    }

    /**
     * Whether this is an HTTP/1.0 reply without {@code keep-alive} in {@code Connection}; false for
     * other versions, whose closing OkHttp handles itself.
     */
    static boolean closesAfter(Response response) {
        if (response.protocol() != Protocol.HTTP_1_0) {
            return false;
        }
        for (String value : response.headers("Connection")) {
            for (String option : value.split(",")) {
                if (option.strip().equalsIgnoreCase("keep-alive")) {
                    return false;
                }
            }
        }
        return true;
    }

    /**
     * A socket that reports its output as shut down once a reply shows that the API will close the
     * connection. Over TLS it is never marked: {@link Connection#socket()} and OkHttp's health
     * check use the TLS socket laid over it.
     */
    static final class ApiSocket extends Socket {

        private volatile boolean closing;

        void markClosing() {
            closing = true;
            try {
                // A close then resets the connection, so that no local port waits in TIME_WAIT
                // when every request opens a connection.
                setSoLinger(true, 0);
            } catch (SocketException e) {
                // The connection stays marked; only the reset is lost.
            }
        }

        /** Also true once {@link #markClosing} has been called. */
        @Override
        public boolean isOutputShutdown() {
            return closing || super.isOutputShutdown();
        }
    }

    // OkHttp calls only createSocket() and connects the socket itself; the other methods are
    // abstract in SocketFactory.
    private static final class Sockets extends SocketFactory {

        @Override
        public Socket createSocket() {
            return new ApiSocket();
        }

        @Override
        public Socket createSocket(String host, int port) throws IOException {
            return connected(new InetSocketAddress(host, port), null);
        }

        @Override
        public Socket createSocket(String host, int port, InetAddress localHost, int localPort)
                throws IOException {
            return connected(new InetSocketAddress(host, port),
                    new InetSocketAddress(localHost, localPort));
        }

        @Override
        public Socket createSocket(InetAddress host, int port) throws IOException {
            return connected(new InetSocketAddress(host, port), null);
        }

        @Override
        public Socket createSocket(InetAddress address, int port, InetAddress localAddress,
                int localPort) throws IOException {
            return connected(new InetSocketAddress(address, port),
                    new InetSocketAddress(localAddress, localPort));
        }

        private static Socket connected(InetSocketAddress remote, InetSocketAddress local)
                throws IOException {
            Socket socket = new ApiSocket();
            try {
                if (local != null) {
                    socket.bind(local);
                }
                socket.connect(remote);
                return socket;
            } catch (IOException e) {
                socket.close();
                throw e;
            }
        }
    }
}
