package planted;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;

class Accepted {

    private int count;

    // A constructor holds the complexity of 15 of a support method, not the 5 of a test method.
    Accepted(int a, int b) {
        if (a > 1 && b < 2 || a == 3) {
            count++;
        }
        for (int i = 0; i < a; i++) {
            count--;
        }
        if (b > 0) {
            count++;
        }
    }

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

    // A name of ten words without capitals: no warning for more than four words either way.
    @Test
    void a_test_name_of_ten_words_gets_no_warning_here() {
    }
}
