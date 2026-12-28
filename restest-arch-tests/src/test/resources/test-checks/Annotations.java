package planted;

import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.api.TestTemplate;
import org.junit.jupiter.params.ParameterizedTest;

// The ten methods under a test annotation have a complexity of 6, 8 parameters and a camelCase name.
class Annotations {

    @Test // expect: testComplexity
    void simpleTest( // expect: testMethodName parameterNumber
            int a, int b, int c, int d, int e, int f, int g, int h) {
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

    @org.junit.jupiter.api.Test // expect: testComplexity
    void qualifiedTest( // expect: testMethodName parameterNumber
            int a, int b, int c, int d, int e, int f, int g, int h) {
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

    @ParameterizedTest // expect: testComplexity
    void simpleParameterizedTest( // expect: testMethodName
            int a, int b, int c, int d, int e, int f, int g, int h) {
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

    @org.junit.jupiter.params.ParameterizedTest // expect: testComplexity
    void qualifiedParameterizedTest( // expect: testMethodName
            int a, int b, int c, int d, int e, int f, int g, int h) {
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

    @RepeatedTest // expect: testComplexity
    void simpleRepeatedTest( // expect: testMethodName parameterNumber
            int a, int b, int c, int d, int e, int f, int g, int h) {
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

    @org.junit.jupiter.api.RepeatedTest // expect: testComplexity
    void qualifiedRepeatedTest( // expect: testMethodName parameterNumber
            int a, int b, int c, int d, int e, int f, int g, int h) {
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

    @TestFactory // expect: testComplexity
    void simpleTestFactory( // expect: testMethodName parameterNumber
            int a, int b, int c, int d, int e, int f, int g, int h) {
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

    @org.junit.jupiter.api.TestFactory // expect: testComplexity
    void qualifiedTestFactory( // expect: testMethodName parameterNumber
            int a, int b, int c, int d, int e, int f, int g, int h) {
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

    @TestTemplate // expect: testComplexity
    void simpleTestTemplate( // expect: testMethodName parameterNumber
            int a, int b, int c, int d, int e, int f, int g, int h) {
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

    @org.junit.jupiter.api.TestTemplate // expect: testComplexity
    void qualifiedTestTemplate( // expect: testMethodName parameterNumber
            int a, int b, int c, int d, int e, int f, int g, int h) {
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

    @Test
    void aTestNameWithFiveCapitalLetters() { // expect: testMethodName
    }

    void supportMethod( // expect: parameterNumber
            int a, int b, int c, int d, int e, int f, int g, int h) {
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

    void support_method_in_snake_case() { // expect: supportMethodName
    }
}
