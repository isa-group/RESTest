package io.restest.arch.fixtures.mirror.gen;

public final class GenSwitchingOverAnEnum {

    public String describe(GenPhase phase) {
        return switch (phase) {
            case PLANNING -> "planning";
            case SENDING -> "sending";
            case JUDGING -> "judging";
        };
    }
}
