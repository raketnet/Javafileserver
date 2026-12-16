package dk.dc.riddler.server.http;

import dk.dc.riddler.service.security.Permission;
import org.slf4j.LoggerFactory;

/** Fixed-cardinality security decisions; no request values or identity claims. */
@FunctionalInterface
public interface SecurityAudit {
    enum Outcome { GRANTED, INVALID_CREDENTIALS, DENIED, OVERLOADED, RATE_LIMITED }

    void record(Permission permission, Outcome outcome);

    static SecurityAudit logging() {
        var log=LoggerFactory.getLogger("riddler.security.audit");
        return new RateLimitedSecurityAudit(
                (permission,outcome)->log.info("authorization permission={} outcome={}",permission,outcome),
                (permission,outcome,count)->log.info("authorization permission={} outcome={} suppressed={}",permission,outcome,count),
                System::nanoTime);
    }
}
