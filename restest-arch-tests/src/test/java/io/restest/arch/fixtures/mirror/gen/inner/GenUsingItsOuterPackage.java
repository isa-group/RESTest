package io.restest.arch.fixtures.mirror.gen.inner;

import io.restest.arch.fixtures.mirror.gen.GenUsingAnInnerPackage;

public final class GenUsingItsOuterPackage {

    public String name() {
        return "inner";
    }

    public String nameOfTheOther() {
        return new GenUsingAnInnerPackage().name();
    }
}
