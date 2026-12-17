package dk.dc.riddler.processing.process;

import java.time.Duration;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SystemdIsolationProfileTest {
    @Test void rendersDefaultResourceLimits(){
        var values=SystemdIsolationProfile.properties(IsolationPolicy.parserDefaults());
        assertEquals("268435456",values.get("MemoryMax"));
        assertEquals("0",values.get("MemorySwapMax"));
        assertEquals("100%",values.get("CPUQuota"));
        assertEquals("64",values.get("TasksMax"));
        assertEquals("30000ms",values.get("RuntimeMaxSec"));
    }

    @Test void preservesMandatorySecuritySettings(){
        var values=SystemdIsolationProfile.properties(
                new IsolationPolicy(512L*1024*1024,50,128,Duration.ofSeconds(15)));
        assertEquals("536870912",values.get("MemoryMax"));
        assertEquals("50%",values.get("CPUQuota"));
        assertEquals("128",values.get("TasksMax"));
        assertEquals("15000ms",values.get("RuntimeMaxSec"));
        assertEquals("yes",values.get("PrivateNetwork"));
        assertEquals("yes",values.get("NoNewPrivileges"));
        assertEquals("strict",values.get("ProtectSystem"));
        assertEquals("control-group",values.get("KillMode"));
        assertEquals("",values.get("CapabilityBoundingSet"));
        assertEquals("yes",values.get("DynamicUser"));
        assertEquals("AF_UNIX",values.get("RestrictAddressFamilies"));
        assertThrows(UnsupportedOperationException.class,()->values.put("PrivateNetwork","no"));
    }
}
