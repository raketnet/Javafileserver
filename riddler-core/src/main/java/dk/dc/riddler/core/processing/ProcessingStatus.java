package dk.dc.riddler.core.processing;

public enum ProcessingStatus {
    PENDING, RUNNING, RETRY, COMPLETED, FAILED, CANCELLED;

    public boolean terminal() {
        return this==COMPLETED || this==FAILED || this==CANCELLED;
    }
}
