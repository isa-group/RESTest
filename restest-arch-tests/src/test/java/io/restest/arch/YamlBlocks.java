package io.restest.arch;

import io.restest.core.json.JsonException;
import io.restest.core.json.JsonValue;
import io.restest.core.json.YamlText;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class YamlBlocks {

    private static final Pattern LABEL = Pattern.compile("^\\*\\*([^,:*]+)");

    private YamlBlocks() {
    }

    record Block(String text, String label, String heading) {
    }

    static List<Block> on(String page) {
        List<Block> found = new ArrayList<>();
        String heading = "";
        String label = "";
        StringBuilder inside = null;
        for (String line : page.lines().toList()) {
            if (inside != null) {
                if (line.equals("```")) {
                    found.add(new Block(inside.toString(), label, heading));
                    inside = null;
                    label = "";
                } else {
                    inside.append(line).append('\n');
                }
            } else if (line.equals("```yaml")) {
                inside = new StringBuilder();
            } else if (line.startsWith("## ")) {
                heading = line.substring("## ".length()).trim();
                label = "";
            } else {
                Matcher labelled = LABEL.matcher(line);
                if (labelled.find()) {
                    label = labelled.group(1).trim();
                }
            }
        }
        return found;
    }

    static Set<String> members(String block) {
        try {
            return YamlText.read(block, "a block of a page") instanceof JsonValue.JsonObject object
                    ? object.members().keySet()
                    : Set.of();
        } catch (JsonException notAFile) {
            return Set.of();
        }
    }
}
