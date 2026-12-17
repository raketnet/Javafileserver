package dk.dc.riddler.processing.process;

import java.time.Duration;
import java.util.Objects;

/**
 * Mandatory resource limits for an isolated execution. Network access,
 * host filesystem writes, privilege escalation and residual descendants
 * must be prohibited independently of these numeric budgets.
 */
public record IsolationPolicy(long memoryBytes,int cpuQuotaPercent,
                              int maxTasks,Duration runtimeLimit){
    public IsolationPolicy{
        Objects.requireNonNull(runtimeLimit);
        if(memoryBytes<64L*1024*1024||memoryBytes>4L*1024*1024*1024
                ||cpuQuotaPercent<1||cpuQuotaPercent>100
                ||maxTasks<1||maxTasks>512
                ||runtimeLimit.compareTo(Duration.ofMillis(1))<0
                ||runtimeLimit.compareTo(Duration.ofMinutes(2))>0)
            throw new IllegalArgumentException("Invalid isolation policy");
    }

    public static IsolationPolicy parserDefaults(){
        return new IsolationPolicy(256L*1024*1024,100,64,Duration.ofSeconds(30));
    }
}
