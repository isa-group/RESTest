package io.restest.arch.fixtures.mirror.exec;

import java.io.IOException;

public final class ExecReapingAChildProcess {

    public void runHelper() throws IOException {
        Process helper = new ProcessBuilder("true").start();
        helper.toHandle().destroy();
    }
}
