package io.restest.exec;

import io.restest.core.execution.HttpRequestRecord;
import io.restest.core.execution.Payload;
import io.restest.core.execution.TestCase;
import io.restest.core.model.HttpMethod;
import io.restest.core.model.OperationId;
import java.util.List;
import java.util.Optional;

final class Requests {

    private Requests() {
    }

    static TestCase testCase(HttpMethod method, String path) {
        return TestCase.of(OperationId.synthesised(method, path), List.of());
    }

    static HttpRequestRecord get(String url) {
        return HttpRequestRecord.of(HttpMethod.GET, url);
    }

    static HttpRequestRecord json(HttpMethod method, String url, String body) {
        return new HttpRequestRecord(method, url, List.of(),
                Optional.of(Payload.text(body, "application/json")));
    }
}
