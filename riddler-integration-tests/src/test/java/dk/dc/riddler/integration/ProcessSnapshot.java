package dk.dc.riddler.integration;

import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;

/** Best-effort JVM process counters; PostgreSQL and kernel background work are excluded. */
record ProcessSnapshot(long cpuNanos, Map<String,Long> io) {
    static ProcessSnapshot capture() {
        var bean=ManagementFactory.getOperatingSystemMXBean();
        long cpu=bean instanceof com.sun.management.OperatingSystemMXBean extended
                ? extended.getProcessCpuTime() : -1;
        var counters=new LinkedHashMap<String,Long>();
        try {
            for(var line:Files.readAllLines(Path.of("/proc/self/io"))) {
                var parts=line.split(":",2);
                if(parts.length==2) counters.put(parts[0].trim(),Long.parseLong(parts[1].trim()));
            }
        } catch(IOException | RuntimeException e) {
            counters.clear();
        }
        return new ProcessSnapshot(cpu,Map.copyOf(counters));
    }

    Map<String,Long> delta(ProcessSnapshot before) {
        var result=new LinkedHashMap<String,Long>();
        if(cpuNanos>=0 && before.cpuNanos>=0 && cpuNanos>=before.cpuNanos)
            result.put("cpu_nanos",cpuNanos-before.cpuNanos);
        for(var key:java.util.List.of("rchar","wchar","syscr","syscw","read_bytes","write_bytes","cancelled_write_bytes")) {
            Long a=before.io.get(key), b=io.get(key);
            if(a!=null && b!=null && b>=a) result.put(key,b-a);
        }
        return result;
    }
}
