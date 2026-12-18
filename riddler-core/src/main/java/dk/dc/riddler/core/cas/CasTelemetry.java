package dk.dc.riddler.core.cas;

/** Bounded, infrastructure-neutral observations. No identifiers or payloads. */
@FunctionalInterface
public interface CasTelemetry {
    enum Stage { CANDIDATE_WRITE, COMPARE, DB_READ, DB_MUTATE, DB_POOL_WAIT, DB_LOCK_WAIT, PUBLISH_NEW, ATTACH }
    enum Outcome { SUCCESS, FAILURE }
    CasTelemetry NONE = (stage,outcome,nanos) -> {};
    void record(Stage stage, Outcome outcome, long nanos);

    static void report(CasTelemetry sink, Stage stage, Outcome outcome, long start) {
        try { sink.record(stage,outcome,System.nanoTime()-start); }
        catch (RuntimeException ignored) {
            // Observability must not change the result of a storage operation.
        }
    }
}
