package dk.dc.riddler.processing.process;

import java.io.IOException;
import java.time.Duration;
import java.util.Objects;

/**
 * Experimental lifecycle adapter for an administrator-provisioned systemd unit.
 * The controller must authenticate the execution identity, stop the entire
 * cgroup and verify its removal. No concrete systemd controller exists yet.
 */
final class SystemdProcessSandbox implements ProcessSandbox {
    interface UnitController {
        void stopAndVerify(Duration budget)throws IOException;
    }

    private final Process transport;
    private final UnitController controller;
    private boolean terminated;

    SystemdProcessSandbox(Process transport,UnitController controller){
        this.transport=Objects.requireNonNull(transport);
        this.controller=Objects.requireNonNull(controller);
    }

    @Override public Process process(){return transport;}

    @Override public synchronized void terminate(Duration budget)throws IOException{
        Objects.requireNonNull(budget);
        if(budget.isZero()||budget.isNegative())
            throw new IllegalArgumentException("Invalid cleanup budget");
        if(terminated)return;
        long started=System.nanoTime();
        long nanos=budget.toNanos();
        // Always stop the unit, even if the transport has already exited.
        controller.stopAndVerify(budget);
        if(transport.isAlive())transport.destroyForcibly();
        long remaining=nanos-(System.nanoTime()-started);
        if(remaining<=0)throw new IOException("Sandbox cleanup deadline exceeded");
        try{
            if(!transport.waitFor(remaining,java.util.concurrent.TimeUnit.NANOSECONDS))
                throw new IOException("Sandbox transport cleanup incomplete");
        }catch(InterruptedException failure){
            Thread.currentThread().interrupt();
            throw new java.io.InterruptedIOException("Sandbox cleanup interrupted");
        }
        terminated=true;
    }
}
