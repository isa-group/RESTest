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
package io.restest.core.execution;

/**
 * Which status codes say that the API accepted a request, and which that it failed while handling
 * one. The oracles, the generator and the reports ask here, so that they agree; a store answers a
 * query by class of status code with a range of its own. Which replies have a status code is
 * decided by where it is read: {@link Interaction#statusCode()} has one for a reply that broke off
 * after its status line, {@link HttpResponseRecord#statusCode()} only for a reply read whole.
 */
public final class StatusCodes {

    private StatusCodes() {
    }

    /** Whether the code says the API accepted the request: 200 to 299. */
    public static boolean isSuccess(int statusCode) {
        return statusCode >= 200 && statusCode <= 299;
    }

    /**
     * Whether the code says the API failed while handling the request: 500 to 599. A code past 599,
     * which an API may send, is not one.
     */
    public static boolean isServerError(int statusCode) {
        return statusCode >= 500 && statusCode <= 599;
    }

    /**
     * Whether HTTP gives the code a meaning: 100 to 599. A document cannot declare a code outside
     * it either.
     */
    public static boolean isHttpStatus(int statusCode) {
        return statusCode >= 100 && statusCode <= 599;
    }
}
