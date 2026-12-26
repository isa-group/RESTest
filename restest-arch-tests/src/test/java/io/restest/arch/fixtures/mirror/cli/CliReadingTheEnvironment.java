package io.restest.arch.fixtures.mirror.cli;

public final class CliReadingTheEnvironment {

    private CliReadingTheEnvironment() {
    }

    public static String howManyRequestsAtOnce() {
        return System.getenv("RESTEST_ENGINE_MAX_CONCURRENCY");
    }
}
