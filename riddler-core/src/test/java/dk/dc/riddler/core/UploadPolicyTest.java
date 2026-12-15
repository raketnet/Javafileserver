package dk.dc.riddler.core;

import org.junit.jupiter.api.Test;
import java.io.ByteArrayInputStream;
import static org.junit.jupiter.api.Assertions.*;

class UploadPolicyTest {
    @Test void acceptsExactLimitAndEmptyInput() throws Exception {
        var policy = new UploadPolicy(3);
        assertArrayEquals(new byte[3], policy.limit(new ByteArrayInputStream(new byte[3])).readAllBytes());
        assertEquals(-1, policy.limit(new ByteArrayInputStream(new byte[0])).read());
    }

    @Test void rejectsOversizeBulkAndSingleByteReads() throws Exception {
        var policy = new UploadPolicy(2);
        assertThrows(UploadTooLargeException.class,
                () -> policy.limit(new ByteArrayInputStream(new byte[3])).readAllBytes());
        var stream = policy.limit(new ByteArrayInputStream(new byte[3]));
        assertEquals(0, stream.read());
        assertEquals(0, stream.read());
        assertThrows(UploadTooLargeException.class, stream::read);
        assertThrows(UploadTooLargeException.class, stream::read);
    }

    @Test void rejectsInvalidLimits() {
        assertThrows(IllegalArgumentException.class, () -> new UploadPolicy(0));
        assertThrows(IllegalArgumentException.class, () -> new UploadPolicy(Long.MAX_VALUE));
    }
}
