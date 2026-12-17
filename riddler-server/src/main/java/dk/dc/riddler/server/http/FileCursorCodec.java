package dk.dc.riddler.server.http;

import dk.dc.riddler.core.cas.FileCursor;
import java.nio.ByteBuffer;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;

/** Versioned, bounded position token; not an authorization credential. */
final class FileCursorCodec {
    private static final int SIZE=29;
    private FileCursorCodec() {}

    static String encode(FileCursor cursor) {
        var b=ByteBuffer.allocate(SIZE);
        b.put((byte)1).putLong(cursor.createdAt().getEpochSecond()).putInt(cursor.createdAt().getNano());
        b.putLong(cursor.fileId().getMostSignificantBits()).putLong(cursor.fileId().getLeastSignificantBits());
        return Base64.getUrlEncoder().withoutPadding().encodeToString(b.array());
    }

    static FileCursor decode(String value) {
        if(value==null || value.length()!=39) throw new IllegalArgumentException("Invalid cursor");
        try {
            var bytes=Base64.getUrlDecoder().decode(value);
            if(bytes.length!=SIZE) throw new IllegalArgumentException("Invalid cursor");
            var b=ByteBuffer.wrap(bytes);
            if(b.get()!=1) throw new IllegalArgumentException("Invalid cursor version");
            long seconds=b.getLong();
            int nanos=b.getInt();
            if(nanos<0 || nanos>=1000000000 || nanos%1000!=0)
                throw new IllegalArgumentException("Invalid cursor precision");
            var time=Instant.ofEpochSecond(seconds,nanos);
            if(time.isBefore(Instant.parse("0001-01-01T00:00:00Z")) ||
                    time.isAfter(Instant.parse("9999-12-31T23:59:59.999999Z")))
                throw new IllegalArgumentException("Invalid cursor timestamp");
            var cursor=new FileCursor(time,new UUID(b.getLong(),b.getLong()));
            if(!encode(cursor).equals(value)) throw new IllegalArgumentException("Noncanonical cursor");
            return cursor;
        } catch(java.time.DateTimeException e) {
            throw new IllegalArgumentException("Invalid cursor",e);
        }
    }
}
