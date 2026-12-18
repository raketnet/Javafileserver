package dk.dc.riddler.server.http;

import dk.dc.riddler.core.FileRecord;
import dk.dc.riddler.core.cas.FileCursor;
import java.util.List;

/** A forward page; a full page may lead to one final empty page. */
public record FilePageResponse(List<FileRecord> files,String nextCursor) {
    static FilePageResponse of(List<FileRecord> records,int limit) {
        String next=null;
        if(records.size()==limit) {
            var last=records.getLast();
            next=FileCursorCodec.encode(new FileCursor(last.createdAt(),last.id()));
        }
        return new FilePageResponse(List.copyOf(records),next);
    }
}
