package dk.dc.riddler.processing.process;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

/**
 * Experimental Linux adapter for one administrator-provisioned workload.
 * A trusted launcher must establish and verify containment before execution.
 * No general systemd command execution or fallback is provided here.
 */
final class LinuxProcessIsolation implements ProcessIsolation {
    @FunctionalInterface
    interface VerifiedLauncher {
        ProcessSandbox start(IsolationPolicy policy)throws IOException;
    }

    private final List<String> expectedCommand;
    private final Path expectedDirectory;
    private final IsolationPolicy expectedPolicy;
    private final VerifiedLauncher launcher;

    LinuxProcessIsolation(List<String> expectedCommand,Path expectedDirectory,
                          IsolationPolicy expectedPolicy,VerifiedLauncher launcher){
        this.expectedCommand=List.copyOf(expectedCommand);
        this.expectedDirectory=Objects.requireNonNull(expectedDirectory);
        this.expectedPolicy=Objects.requireNonNull(expectedPolicy);
        this.launcher=Objects.requireNonNull(launcher);
        if(this.expectedCommand.isEmpty()
                ||!Path.of(this.expectedCommand.getFirst()).isAbsolute()
                ||!expectedDirectory.isAbsolute())
            throw new IllegalArgumentException("Invalid fixed workload configuration");
    }

    @Override public ProcessSandbox start(List<String> command,Path directory,
                                          IsolationPolicy policy)throws IOException{
        if(!"Linux".equals(System.getProperty("os.name")))
            throw new IOException("Linux isolation unavailable");
        if(!expectedCommand.equals(command)||!expectedDirectory.equals(directory)
                ||!expectedPolicy.equals(policy))
            throw new IOException("Workload not permitted by isolation configuration");
        ProcessSandbox sandbox=launcher.start(expectedPolicy);
        if(sandbox==null)throw new IOException("Isolation launcher returned no sandbox");
        return sandbox;
    }
}
