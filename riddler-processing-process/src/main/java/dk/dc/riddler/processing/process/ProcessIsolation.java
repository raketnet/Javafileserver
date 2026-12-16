package dk.dc.riddler.processing.process;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

/**
 * Trusted deployment infrastructure, not an extension point for document input.
 * A provider must establish containment before the workload executes and must
 * never fall back to an unrestricted process. No qualified provider exists yet.
 */
public interface ProcessIsolation {
    /**
     * Starts one contained execution. On failure the provider must clean up
     * all partially allocated resources before returning, or report failure.
     * Command and directory originate exclusively from trusted configuration.
     */
    ProcessSandbox start(List<String> command,Path directory,IsolationPolicy policy)
            throws IOException;
}
