package io.restest.arch.fixtures.mirror.gen;

public final class GenWithStaticMutableState {

    static int requestsSoFar;

    private static int failuresSoFar;

    public static int lastStatusCode;

    public void count(int statusCode) {
        requestsSoFar++;
        failuresSoFar += statusCode >= 500 ? 1 : 0;
        lastStatusCode = statusCode;
    }

    public int failures() {
        return failuresSoFar;
    }
}
