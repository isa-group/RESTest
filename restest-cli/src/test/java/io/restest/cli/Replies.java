package io.restest.cli;

import io.restest.core.execution.Header;
import io.restest.core.execution.HttpRequestRecord;
import io.restest.core.execution.HttpResponseRecord;
import io.restest.core.execution.Interaction;
import io.restest.core.execution.Payload;
import io.restest.core.execution.StatusLine;
import io.restest.core.execution.TestCase;
import io.restest.core.model.Operation;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

final class Replies {

    private Replies() {
    }

    static Interaction of(Operation operation, String body) {
        return Interaction.answered(
                TestCase.of(operation.id(), List.of()),
                HttpRequestRecord.of(operation.method(), "https://api.example" + operation.path()),
                new HttpResponseRecord(StatusLine.of(200),
                        List.of(Header.of("Content-Type", "application/json")),
                        Optional.of(Payload.of(body.getBytes(StandardCharsets.UTF_8),
                                "application/json"))),
                Instant.EPOCH, Duration.ofMillis(9));
    }

}
