package dk.dc.riddler.core.cas;

import java.util.Objects;
import java.util.UUID;

/** Internal tenant identity; supplied by trusted configuration or authorization. */
public record TenantId(UUID value) {
    public TenantId {
        Objects.requireNonNull(value, "value");
    }
}
