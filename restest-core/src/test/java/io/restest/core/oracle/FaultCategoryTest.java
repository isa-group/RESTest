package io.restest.core.oracle;

import static org.assertj.core.api.Assertions.assertThat;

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
    void a_category_of_restest_has_an_id_prefixed_restest_that_no_wfc_fault_has() {
        assertThat(OWN_KIND.id()).isEqualTo("RESTEST_950");
        assertThat(OWN_KIND.label()).isEqualTo("F950:A kind of RESTest's own");
        assertThat(WfcFault.values()).extracting(FaultCategory::id)
                .noneMatch(id -> id.startsWith("RESTEST_"));
    }
}
