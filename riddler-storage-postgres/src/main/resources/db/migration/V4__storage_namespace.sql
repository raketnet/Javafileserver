CREATE TABLE riddler_storage_namespace (
    singleton BOOLEAN PRIMARY KEY DEFAULT TRUE CHECK (singleton),
    namespace_id UUID NOT NULL UNIQUE
);
