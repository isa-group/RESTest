package io.restest.arch.fixtures.mirror.exec;

import java.util.function.IntConsumer;

public final class ExecTerminatingByMethodReference {

    public IntConsumer fatalErrorHandler() {
        return System::exit;
    }
}
