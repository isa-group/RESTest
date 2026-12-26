package io.restest.arch.fixtures.mirror.gen;

public final class GenReadingTheEnvironment {

    private GenReadingTheEnvironment() {
    }

    public static String howManyRequestsAtOnce() {
        return System.getenv("RESTEST_ENGINE_MAX_CONCURRENCY");
    }

    public static String howLongToWait() {
        return System.getProperty("restest.engine.readTimeout");
    }

    public static Object everything() {
        return System.getProperties();
    }
}
