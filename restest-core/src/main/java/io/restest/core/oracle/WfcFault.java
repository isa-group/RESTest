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
package io.restest.core.oracle;

import java.util.Optional;

/**
 * Every kind of fault of the Web Fuzzing Commons catalogue, as it publishes them: the number, the
 * name and the name of a test that reproduces each are what let a count from RESTest be compared
 * with one from another tool. A test holds this list to the catalogue's published file.
 *
 * <p>The 100s are what HTTP forbids, the 200s what the API's own document forbids, and the 300s
 * security weaknesses; the 900s, which the catalogue leaves to each tool, are not listed. Numbers
 * have moved between versions of the catalogue, so a count is read with {@link #CATALOGUE_VERSION}.
 * Each constant is named by the key the catalogue gave every kind in 0.9.0 and says is meant never
 * to change.
 */
public enum WfcFault implements FaultCategory {

    HTTP_STATUS_500(100, "HTTP Status 500", "causes500_internalServerError"),
    HTTP_STATUS_NO_NON_STANDARD_CODES(101, "HTTP Violation: no-non-standard-codes", "invalidStatusCode"),
    HTTP_STATUS_NO_201_IF_DELETE(102, "HTTP Violation: no-201-if-delete", "201OnDelete"),
    HTTP_STATUS_NO_201_IF_GET(103, "HTTP Violation: no-201-if-get", "201OnGet"),
    HTTP_STATUS_NO_201_IF_PATCH(104, "HTTP Violation: no-201-if-patch", "201OnPatch"),
    HTTP_STATUS_NO_204_IF_CONTENT(105, "HTTP Violation: no-204-if-content", "204WhenContent"),
    HTTP_STATUS_NO_413_IF_NO_PAYLOAD(106, "HTTP Violation: no-413-if-no-payload", "413WhenNoPayload"),
    HTTP_STATUS_NO_415_IF_NO_PAYLOAD(107, "HTTP Violation: no-415-if-no-payload", "415WhenNoPayload"),
    HTTP_STATUS_NO_304_IF_NO_GET_OR_HEAD(108, "HTTP Violation: no-304-if-no-get-or-head", "304OnWrongVerb"),
    HTTP_STATUS_NO_401_IF_NO_WWW_AUTHENTICATE(109,
            "HTTP Violation: no-401-if-no-authenticate",
            "401MissingWwwAuthenticate"),
    HTTP_STATUS_NO_405_IF_NO_ALLOW(110, "HTTP Violation: no-405-if-no-allow", "405MissingAllow"),
    HTTP_STATUS_NO_205_IF_CONTENT(111, "HTTP Violation: no-205-if-content", "205WhenContent"),
    HTTP_STATUS_NO_426_IF_NO_UPGRADE(112, "HTTP Violation: no-426-if-no-upgrade", "426MissingUpgrade"),
    HTTP_NONWORKING_DELETE(113,
            "HTTP Violation: Resource Still Accessible After Successful DELETE",
            "deleteDoesNotWork"),
    HTTP_SIDE_EFFECTS_FAILED_MODIFICATION(114,
            "HTTP Violation: A Failed PUT or PATCH Must Not Change The Resource",
            "sideEffectsFailedModification"),
    HTTP_REPEATED_CREATE_PUT(115,
            "HTTP Violation: Repeated PUT Creates Resource With 201 Instead of Updating",
            "repeatedCreatePut"),
    HTTP_MISLEADING_CREATE_PUT(116,
            "HTTP Violation: Misleading PUT 201 Creates When Resource Already Exists",
            "misleadingCreatePut"),
    HTTP_PARTIAL_UPDATE_PUT(117, "HTTP Violation: The Verb PUT Must Make a Full Replacement", "partialUpdatePut"),
    HTTP_NON_IDEMPOTENT_PUT(118, "HTTP Violation: PUT Implementation Must be Idempotent", "nonIdempotentPut"),
    HTTP_INVALID_MERGE_PATCH(119, "HTTP Violation: Invalid JSON Merge Patch", "invalidMergePatch"),
    HTTP_INVALID_LOCATION(120, "HTTP Violation: Invalid Location HTTP Header", "returnsInvalidLocationHeader"),
    HTTP_OTHER_STATUS_5XX(121, "HTTP Status 5xx Other Than 500 And 501", "causes5xx_serverError"),
    HTTP_CREATED_RESOURCE_NOT_FOUND(122,
            "HTTP Violation: Resource Not Found Right After Successful Creation",
            "createdResourceNotFound"),
    SCHEMA_INVALID_RESPONSE(200,
            "Schema Violation: Received A Response From API With A Structure/Data That Is Not Matching Its Schema",
            "returnsMismatchResponseWithSchema"),
    SCHEMA_INVALID_ALLOW(201, "Schema Violation: Invalid Allow HTTP Header", "invalidAllow"),
    SCHEMA_STATUS_NO_401_IF_NO_AUTH(202, "Schema Violation: no-401-if-no-auth", "401WhenNoAuth"),
    SCHEMA_STATUS_NO_403_IF_NO_401(203, "Schema Violation: no-403-if-no-401", "403WhenNo401"),
    SCHEMA_STATUS_HAS_406_IF_ACCEPT(204, "Schema Violation: has-406-if-accept", "406WhenValid"),
    SCHEMA_STATUS_NO_501_IF_IMPLEMENTED(205, "Schema Violation: no-501-if-implemented", "501OnDeclaredEndpoint"),
    SCHEMA_VALIDATION_BYPASS(206, "Received Success Response When Sending Wrong Data", "successOnInvalidInputs"),
    SCHEMA_VALID_INPUT_REJECTED(207,
            "Received User Error Response When Sending Valid Data",
            "rejectedValidInputs"),
    SECURITY_SQL_INJECTION(300, "SQL Injection (SQLi)", "vulnerableToSQLInjection"),
    SECURITY_XSS_INJECTION(301, "Cross-Site Scripting (XSS)", "vulnerableToXSS"),
    SECURITY_SSRF(302, "Server-Side Request Forgery (SSRF)", "vulnerableToSSRF"),
    SECURITY_MASS_ASSIGNMENT(303, "Mass Assignment", "vulnerableToMassAssignment"),
    SECURITY_EXISTENCE_LEAKAGE(304,
            "Leakage Information Existence of Protected Resource",
            "allowsUnauthorizedAccessToProtectedResource"),
    SECURITY_NOT_RECOGNIZED_AUTHENTICATED(305,
            "Wrongly Not Recognized as Authenticated",
            "authenticatedButWronglyToldNot"),
    SECURITY_INCONSISTENT_WRITE_AUTHORIZATION(306,
            "Allowed To Modify Resource That Likely Should Had Been Protected",
            "missedAuthorizationCheck"),
    SECURITY_IGNORE_ANONYMOUS(307,
            "A Protected Resource Is Accessible Without Providing Any Authentication",
            "ignoreAnonymous"),
    SECURITY_ANONYMOUS_MODIFICATIONS(308, "Anonymous Modifications", "anonymousModifications"),
    SECURITY_LEAKED_STACK_TRACES(309, "Leaked Stack Trace", "leakedStackTrace"),
    SECURITY_HIDDEN_ACCESSIBLE_ENDPOINT(310, "Hidden Accessible Endpoint", "hiddenAccessible"),
    SECURITY_DECLARED_AUTH_NOT_ENFORCED(311,
            "Declared Authentication Is Not Enforced",
            "declaredAuthNotEnforced"),
    SECURITY_CALL_TIMEOUT(312, "Call Timeout", "callTimeout");

    /**
     * The version of the fault catalogue this list was copied from, which a report writes beside
     * its counts. It is not the version of the Web Fuzzing Commons release that publishes it: the
     * release tagged 0.11.0 carries faults 0.9.0.
     */
    public static final String CATALOGUE_VERSION = "0.9.0";

    /** What the catalogue is called, as its own authors write it. */
    public static final String CATALOGUE_NAME = "Web Fuzzing Commons";

    private final int code;
    private final String descriptiveName;
    private final String testCaseLabel;

    WfcFault(int code, String descriptiveName, String testCaseLabel) {
        this.code = code;
        this.descriptiveName = descriptiveName;
        this.testCaseLabel = testCaseLabel;
    }

    @Override
    public int code() {
        return code;
    }

    /** The name of the constant, which is the catalogue's key for the kind. */
    @Override
    public String id() {
        return name();
    }

    @Override
    public String descriptiveName() {
        return descriptiveName;
    }

    @Override
    public String testCaseLabel() {
        return testCaseLabel;
    }

    /** The category a number names, or nothing if the catalogue has no such number. */
    public static Optional<WfcFault> byCode(int code) {
        for (WfcFault fault : values()) {
            if (fault.code == code) {
                return Optional.of(fault);
            }
        }
        return Optional.empty();
    }
}
