package planted;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class DisplayNames {

    @Test
    @DisplayName("a simple display name")
    void a_simple_display_name() {
    }

    @Test
    @org.junit.jupiter.api.DisplayName("a qualified display name")
    void a_qualified_display_name() {
    }

    @Nested
    @DisplayName("a group")
    class Group {
    }
}
