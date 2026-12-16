package dk.dc.riddler.server.http;

import dk.dc.riddler.service.security.Permission;
import org.slf4j.LoggerFactory;

/** Fixed-cardinality security decisions; no request values or identity claims. */
@FunctionalInterface
public interface SecurityAudit {
    enum Outcome { GRANTED, INVALID_CREDENTIALS, DENIED, OVERLOADED }

    void record(Permission permission, Outcome outcome);

    static SecurityAudit logging() {
        var log=LoggerFactory.getLogger("riddler.security.audit");
        return (permission,outcome)->log.info("authorization permission={} outcome={}",permission,outcome);
    }
}
