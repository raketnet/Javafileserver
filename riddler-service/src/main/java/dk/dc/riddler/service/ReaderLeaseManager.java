package dk.dc.riddler.service;

import dk.dc.riddler.core.*;
import dk.dc.riddler.core.cas.*;
import java.io.*;
import java.util.*;

/** All lease state is guarded by the supplied coordinator monitor. */
final class ReaderLeaseManager {
    private final Object monitor;
    private final Map<BlobId,Integer> readers = new HashMap<>();
    ReaderLeaseManager(Object monitor) { this.monitor=monitor; }

    InputStream open(BlobStore blobs,BlobId blob) throws IOException {
        synchronized(monitor) {
            var input = blobs.open(blob);
            readers.merge(blob,1,Integer::sum);
            return new FilterInputStream(input) {
                private boolean released;
                @Override public synchronized void close() throws IOException {
                    if (released) return;
                    super.close();
                    released=true;
                    synchronized(monitor) {
                        readers.computeIfPresent(blob,(id,count)->count==1?null:count-1);
                        monitor.notifyAll();
                    }
                }
            };
        }
    }

    boolean containsKey(BlobId blob) {
        synchronized(monitor) { return readers.containsKey(blob); }
    }

    boolean isEmpty() {
        synchronized(monitor) { return readers.isEmpty(); }
    }
}
