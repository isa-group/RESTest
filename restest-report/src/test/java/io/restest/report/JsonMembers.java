package io.restest.report;

import io.restest.core.json.JsonValue;
import java.util.List;

final class JsonMembers {

    private JsonMembers() {
    }

    static JsonValue.JsonObject document(JsonReport report) {
        return (JsonValue.JsonObject) report.document().orElseThrow();
    }

    static JsonValue.JsonObject object(JsonValue.JsonObject parent, String name) {
        return (JsonValue.JsonObject) parent.member(name).orElseThrow();
    }

    static JsonValue.JsonArray array(JsonValue.JsonObject parent, String name) {
        return (JsonValue.JsonArray) parent.member(name).orElseThrow();
    }

    static List<JsonValue.JsonObject> objects(JsonValue.JsonObject parent, String name) {
        return array(parent, name).elements().stream().map(JsonValue.JsonObject.class::cast)
                .toList();
    }

    static String text(JsonValue.JsonObject parent, String name) {
        return ((JsonValue.JsonString) parent.member(name).orElseThrow()).value();
    }

    static int number(JsonValue.JsonObject parent, String name) {
        return ((JsonValue.JsonNumber) parent.member(name).orElseThrow()).value().intValueExact();
    }
}
