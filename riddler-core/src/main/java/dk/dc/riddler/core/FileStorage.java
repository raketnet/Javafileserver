package dk.dc.riddler.core;
import java.io.*;
import java.util.*;
public interface FileStorage extends AutoCloseable  {
    /** Saves content up to the configured limit. Caller owns the input stream. */
    FileRecord save(String name, String contentType, InputStream input) throws IOException;
    Optional<FileRecord> find(UUID id) throws IOException;
    List<FileRecord> list(int limit, int offset) throws IOException;
    /** Caller must close the returned stream, including on failure. */
    InputStream open(UUID id) throws IOException;
    boolean delete(UUID id) throws IOException;
    default void close() throws Exception  {
    }
}
