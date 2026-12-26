package planted;

import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.api.TestTemplate;
import org.junit.jupiter.params.ParameterizedTest;

class Annotations {

    @Test
    void simpleTest(int a, int b, int c, int d, int e, int f, int g, int h) {
        if (a > 1 && b < 2 || c == 3) {
            a++;
        }
        for (int i = 0; i < a; i++) {
            a--;
        }
        if (d > 0) {
            d--;
        }
    }

    @org.junit.jupiter.api.Test
    void qualifiedTest(int a, int b, int c, int d, int e, int f, int g, int h) {
        if (a > 1 && b < 2 || c == 3) {
            a++;
        }
        for (int i = 0; i < a; i++) {
            a--;
        }
        if (d > 0) {
            d--;
        }
    }

    @ParameterizedTest
    void simpleParameterizedTest(int a, int b, int c, int d, int e, int f, int g, int h) {
        if (a > 1 && b < 2 || c == 3) {
            a++;
        }
        for (int i = 0; i < a; i++) {
            a--;
        }
        if (d > 0) {
            d--;
        }
    }

    @org.junit.jupiter.params.ParameterizedTest
    void qualifiedParameterizedTest(int a, int b, int c, int d, int e, int f, int g, int h) {
        if (a > 1 && b < 2 || c == 3) {
            a++;
        }
        for (int i = 0; i < a; i++) {
            a--;
        }
        if (d > 0) {
            d--;
        }
    }

    @RepeatedTest
    void simpleRepeatedTest(int a, int b, int c, int d, int e, int f, int g, int h) {
        if (a > 1 && b < 2 || c == 3) {
            a++;
        }
        for (int i = 0; i < a; i++) {
            a--;
        }
        if (d > 0) {
            d--;
        }
    }

    @org.junit.jupiter.api.RepeatedTest
    void qualifiedRepeatedTest(int a, int b, int c, int d, int e, int f, int g, int h) {
        if (a > 1 && b < 2 || c == 3) {
            a++;
        }
        for (int i = 0; i < a; i++) {
            a--;
        }
        if (d > 0) {
            d--;
        }
    }

    @TestFactory
    void simpleTestFactory(int a, int b, int c, int d, int e, int f, int g, int h) {
        if (a > 1 && b < 2 || c == 3) {
            a++;
        }
        for (int i = 0; i < a; i++) {
            a--;
        }
        if (d > 0) {
            d--;
        }
    }

    @org.junit.jupiter.api.TestFactory
    void qualifiedTestFactory(int a, int b, int c, int d, int e, int f, int g, int h) {
        if (a > 1 && b < 2 || c == 3) {
            a++;
        }
        for (int i = 0; i < a; i++) {
            a--;
        }
        if (d > 0) {
            d--;
        }
    }

    @TestTemplate
    void simpleTestTemplate(int a, int b, int c, int d, int e, int f, int g, int h) {
        if (a > 1 && b < 2 || c == 3) {
            a++;
        }
        for (int i = 0; i < a; i++) {
            a--;
        }
        if (d > 0) {
            d--;
        }
    }

    @org.junit.jupiter.api.TestTemplate
    void qualifiedTestTemplate(int a, int b, int c, int d, int e, int f, int g, int h) {
        if (a > 1 && b < 2 || c == 3) {
            a++;
        }
        for (int i = 0; i < a; i++) {
            a--;
        }
        if (d > 0) {
            d--;
        }
    }

    void supportMethod(int a, int b, int c, int d, int e, int f, int g, int h) {
        if (a > 1 && b < 2 || c == 3) {
            a++;
        }
        for (int i = 0; i < a; i++) {
            a--;
        }
        if (d > 0) {
            d--;
        }
    }

    void support_method_in_snake_case() {
    }
}
