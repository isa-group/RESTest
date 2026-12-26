package io.restest.core.oracle;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class FaultCategoryTest {

    private static final FaultCategory OWN_KIND = new FaultCategory() {
        @Override
        public int code() {
            return 950;
        }

        @Override
        public String descriptiveName() {
            return "A kind of RESTest's own";
        }

        @Override
        public String testCaseLabel() {
            return "ownKind";
        }
    };

    @Test
    @DisplayName("a kind of a tool's own has a key no key of the catalogue can be mistaken for")
    void a_kind_of_our_own_has_a_key_of_its_own() {
        assertThat(OWN_KIND.id()).isEqualTo("RESTEST_950");
        assertThat(OWN_KIND.label()).isEqualTo("F950:A kind of RESTest's own");
        assertThat(WfcFault.values()).extracting(FaultCategory::id)
                .noneMatch(id -> id.startsWith("RESTEST_"));
    }
}
