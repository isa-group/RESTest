package io.restest.core.settings;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.util.Map;
import org.junit.jupiter.api.Test;

class MutationSettingsTest {

    @Test
    void defaults_turn_on_violations_the_body_changes_and_break_a_format() {
        MutationSettings defaults = MutationSettings.defaults();

        assertThat(defaults.violations()).isTrue();
        assertThat(defaults.acceptedKept()).isEqualTo(16);
        assertThat(defaults.oversizedLength()).isEqualTo(10_000);
        assertThat(defaults.oversizedItems()).isEqualTo(1_000);
        assertThat(defaults.wrongRoot() && defaults.emptyBody() && defaults.notJson()
                && defaults.wrongContentType() && defaults.beyondItsWidth())
                .describedAs("the changes to a body as a whole each have a switch of their own, "
                        + "on")
                .isTrue();
        assertThat(defaults.breakAFormat())
                .describedAs("a word that only looks like the format named is sent too")
                .isTrue();
    }

    @Test
    void with_nothing_changed_turns_off_mutation_violations_alone() {
        MutationSettings off = MutationSettings.defaults().withNothingChanged();

        assertThat(off.violations()).isFalse();
        assertThat(off.dropRequired())
                .describedAs("each kind keeps its own switch, so turning them all back on "
                        + "brings back what each had")
                .isTrue();
        assertThat(Settings.from(Map.of("mutation.violations", "false")).mutation())
                .isEqualTo(off);
    }

    @Test
    void a_mutation_setting_that_no_longer_exists_is_refused() {
        for (String gone : new String[] {"probes", "oversizeWithNoLimit", "emptyWithNoRule",
                "deepNesting", "extremeNumber", "nestingDepth"}) {
            assertThatExceptionOfType(SettingsException.class)
                    .describedAs("mutation.%s", gone)
                    .isThrownBy(() -> Settings.from(Map.of("mutation." + gone, "true")))
                    .withMessageContaining("there is no setting called");
        }
    }

    @Test
    void accepted_kept_oversized_length_and_oversized_items_below_one_are_refused() {
        assertThatIllegalArgumentException().isThrownBy(() -> new MutationSettings(true, true,
                true, true, true, true, true, true, true, true, true, true, true, true, true, true,
                0, 1, 1))
                .withMessageContaining("acceptedKept");
        assertThatExceptionOfType(SettingsException.class)
                .isThrownBy(() -> Settings.from(Map.of("mutation.oversizedLength", "0")))
                .withMessageContaining("mutation")
                .withMessageContaining("oversizedLength");
        assertThatExceptionOfType(SettingsException.class)
                .isThrownBy(() -> Settings.from(Map.of("mutation.oversizedItems", "-3")))
                .withMessageContaining("oversizedItems");
    }
}
