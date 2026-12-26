package planted;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;

class Accepted {

    @ParameterizedTest
    void nine_columns(int a, int b, int c, int d, int e, int f, int g, int h, int i) {
    }

    @org.junit.jupiter.params.ParameterizedTest
    void nine_columns_qualified(int a, int b, int c, int d, int e, int f, int g, int h, int i) {
    }

    @Test
    void a_complexity_of_five(int a, int b) {
        if (a > 1 && b < 2) {
            a++;
        }
        for (int i = 0; i < a; i++) {
            a--;
        }
        if (b > 0) {
            b--;
        }
    }

    @Test
    void a_test_name_of_ten_words_gets_no_warning_here() {
    }
}
