CREATE TABLE riddler_cas_namespace (
    singleton BOOLEAN PRIMARY KEY DEFAULT TRUE CHECK (singleton),
    namespace_id UUID NOT NULL UNIQUE,
    tenant_id UUID NOT NULL
);
