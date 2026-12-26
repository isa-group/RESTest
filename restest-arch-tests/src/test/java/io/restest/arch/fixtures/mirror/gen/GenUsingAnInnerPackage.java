package io.restest.arch.fixtures.mirror.gen;

import io.restest.arch.fixtures.mirror.gen.inner.GenUsingItsOuterPackage;

public final class GenUsingAnInnerPackage {

    public String name() {
        return "outer";
    }

    public String nameOfTheOther() {
        return new GenUsingItsOuterPackage().name();
    }
}
