package dk.dc.riddler.core.cas;

import dk.dc.riddler.core.BlobDescriptor;
import dk.dc.riddler.core.BlobId;
import org.junit.jupiter.api.Test;
import java.time.Instant;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class ContentIdentityTest {
    private static final String HASH = "a".repeat(64);
    private final TenantId tenant = new TenantId(UUID.randomUUID());

    @Test void contentAddressIsScopedAndIndependentOfPhysicalGeneration() {
        var first = new BlobDescriptor(BlobId.random(), 3, HASH);
        var second = new BlobDescriptor(BlobId.random(), 3, HASH);
        assertEquals(ContentKey.from(tenant, first), ContentKey.from(tenant, second));
        assertNotEquals(ContentKey.from(tenant, first), ContentKey.from(new TenantId(UUID.randomUUID()), first));
        assertNotEquals(ContentKey.from(tenant, first), new ContentKey(tenant, HASH, 4));
        assertNotEquals(new BlobReference(ContentKey.from(tenant, first), first),
                new BlobReference(ContentKey.from(tenant, second), second));
    }

    @Test void validatesIdentityAndSupportsEmptyContent() {
        assertEquals(0, new ContentKey(tenant, HASH, 0).size());
        assertThrows(IllegalArgumentException.class, () -> new ContentKey(tenant, HASH, -1));
        assertThrows(IllegalArgumentException.class, () -> new ContentKey(tenant, "A".repeat(64), 0));
        assertThrows(NullPointerException.class, () -> new TenantId(null));
        assertThrows(IllegalArgumentException.class, () -> new BlobReference(
                new ContentKey(tenant, HASH, 2), new BlobDescriptor(BlobId.random(), 3, HASH)));
    }

    @Test void candidateMayReferenceDifferentPhysicalGenerationButNotAnotherTenant() {
        var upload = new CandidateUpload(tenant, UUID.randomUUID(), UUID.randomUUID(),
                BlobId.random(), "file", "text/plain", Instant.now());
        var winner = new BlobDescriptor(BlobId.random(), 3, HASH);
        var published = upload.metadata(new BlobReference(ContentKey.from(tenant, winner), winner));
        assertEquals(upload.fileId(), published.toFileRecord().id());
        assertEquals(winner, published.reference().blob());
        assertNotEquals(upload.candidateId(), winner.id());
        assertThrows(IllegalArgumentException.class, () -> upload.metadata(new BlobReference(
                ContentKey.from(new TenantId(UUID.randomUUID()), winner), winner)));
    }
}
