package dk.dc.riddler.processing.clamav;

import dk.dc.riddler.core.FileRecord;
import dk.dc.riddler.core.cas.TenantId;
import dk.dc.riddler.core.processing.*;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named="RIDDLER_CLAMD_LIVE_PORT",matches="[0-9]+")
class ClamavLiveTest {
    @Test void scansBenignContent()throws Exception{
        byte[] bytes="Riddler benign scanner qualification".getBytes(StandardCharsets.US_ASCII);
        assertEquals(ProcessingResult.Verdict.CLEAN,scan(bytes));
    }

    @Test void recognizesStandardAntivirusTestFile()throws Exception{
        // EICAR is a harmless standard antivirus test string, not executable malware.
        byte[] bytes=("X5O!P%@AP[4"+(char)92+"PZX54(P^)7CC)7}$"+"EICAR-STANDARD-ANTIVIRUS-TEST-FILE!$H+H*")
                .getBytes(StandardCharsets.US_ASCII);
        assertEquals(68,bytes.length);
        assertEquals(ProcessingResult.Verdict.INFECTED,scan(bytes));
    }

    private static ProcessingResult.Verdict scan(byte[] bytes)throws Exception{
        int port=Integer.parseInt(System.getenv("RIDDLER_CLAMD_LIVE_PORT"));
        UUID id=UUID.randomUUID();
        var job=new ProcessingJobId(new TenantId(UUID.randomUUID()),id,"clamav","qualification");
        var file=new FileRecord(id,"qualification.txt","text/plain",bytes.length,"a".repeat(64),Instant.now());
        return new ClamavProcessor(port).process(job,file,new ByteArrayInputStream(bytes)).verdict();
    }
}
