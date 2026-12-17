package dk.dc.riddler.core;

/** HTTP observations contain only bounded categories, never request data. */
public interface HttpTelemetry {
    enum Operation { UPLOAD, LIST, PAGE, METADATA, DOWNLOAD, DELETE, PROCESSING, HEALTH, DOCUMENTATION, OTHER }
    enum Status { INFORMATIONAL, SUCCESS, REDIRECTION, CLIENT_ERROR, SERVER_ERROR, UNKNOWN;
        public static Status fromCode(int code) {
            return switch (code / 100) {
                case 1 -> INFORMATIONAL;
                case 2 -> SUCCESS;
                case 3 -> REDIRECTION;
                case 4 -> CLIENT_ERROR;
                case 5 -> SERVER_ERROR;
                default -> UNKNOWN;
            };
        }
    }

    HttpTelemetry NONE = new HttpTelemetry() {
        public void started() {}
        public void completed(Operation operation, Status status, long nanos) {}
    };

    void started();
    void completed(Operation operation, Status status, long nanos);
}
