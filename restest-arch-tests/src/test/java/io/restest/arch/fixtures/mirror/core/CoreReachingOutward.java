package io.restest.arch.fixtures.mirror.core;

import io.restest.arch.fixtures.mirror.spec.SpecType;

public final class CoreReachingOutward {

    public String delegate() {
        return new SpecType().parse();
    }
}
