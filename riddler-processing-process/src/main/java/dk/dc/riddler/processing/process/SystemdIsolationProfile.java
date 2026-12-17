package dk.dc.riddler.processing.process;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Experimental systemd system-service policy. Values describe required
 * configuration, not proof that the host enforces containment.
 * No service creation or privileged command execution occurs here.
 */
final class SystemdIsolationProfile {
    private SystemdIsolationProfile(){}

    static Map<String,String> properties(IsolationPolicy policy){
        Objects.requireNonNull(policy);
        var properties=new LinkedHashMap<String,String>();
        properties.put("MemoryMax",Long.toString(policy.memoryBytes()));
        properties.put("MemorySwapMax","0");
        properties.put("CPUQuota",policy.cpuQuotaPercent()+"%");
        properties.put("TasksMax",Integer.toString(policy.maxTasks()));
        properties.put("RuntimeMaxSec",policy.runtimeLimit().toMillis()+"ms");
        properties.put("PrivateNetwork","yes");
        properties.put("PrivateDevices","yes");
        properties.put("PrivateTmp","yes");
        properties.put("ProtectSystem","strict");
        properties.put("ProtectHome","yes");
        properties.put("NoNewPrivileges","yes");
        properties.put("CapabilityBoundingSet","");
        properties.put("AmbientCapabilities","");
        properties.put("ProtectControlGroups","yes");
        properties.put("ProtectKernelTunables","yes");
        properties.put("ProtectKernelModules","yes");
        properties.put("ProtectKernelLogs","yes");
        properties.put("RestrictSUIDSGID","yes");
        properties.put("RestrictNamespaces","yes");
        properties.put("RestrictRealtime","yes");
        properties.put("RestrictAddressFamilies","AF_UNIX");
        properties.put("KillMode","control-group");
        properties.put("SendSIGKILL","yes");
        properties.put("TimeoutStopSec","2s");
        properties.put("UMask","0077");
        properties.put("DynamicUser","yes");
        return Collections.unmodifiableMap(properties);
    }
}
