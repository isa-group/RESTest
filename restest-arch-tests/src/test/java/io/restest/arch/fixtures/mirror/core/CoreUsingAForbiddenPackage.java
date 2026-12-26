package io.restest.arch.fixtures.mirror.core;

import java.sql.Date;

public final class CoreUsingAForbiddenPackage {

    public Date today() {
        return new Date(0L);
    }
}
