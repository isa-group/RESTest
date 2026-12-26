package io.restest.arch.fixtures.mirror.exec;

public final class ExecTerminatingByProcessHandle {

    public void giveUp() {
        ProcessHandle.current().destroy();
    }
}
