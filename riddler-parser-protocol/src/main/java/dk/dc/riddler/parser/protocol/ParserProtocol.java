package dk.dc.riddler.parser.protocol;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;

/** RDP1 framing. Streams remain owned by the caller; deadlines belong to the supervisor. */
public final class ParserProtocol {
    public static final int MAX_INPUT=25*1024*1024;
    public static final int MAX_RESPONSE=32*1024;
    public static final int REQUEST_HEADER_SIZE=12;
    public static final int RESPONSE_HEADER_SIZE=8;
    private static final int MAGIC=0x52445031;

    private ParserProtocol(){}

    public static void validateLength(long length,long maximum)throws IOException{
        if(length<0||length>maximum)throw new IOException("Invalid frame length");
    }

    /** Allocate exactly one bounded frame; never close caller-owned content. */
    public static byte[] encodeRequest(InputStream content,long length)throws IOException{
        validateLength(length,MAX_INPUT);
        byte[] frame=new byte[(int)length+REQUEST_HEADER_SIZE];
        ByteBuffer.wrap(frame).putInt(MAGIC).putLong(length);
        var in=new DataInputStream(content);
        in.readFully(frame,REQUEST_HEADER_SIZE,(int)length);
        requireEof(in);
        return frame;
    }

    /** Read one complete frame without duplicating the document buffer. */
    public static byte[] decodeRequest(InputStream source)throws IOException{
        var in=new DataInputStream(source);
        requireMagic(in);
        long length=in.readLong();
        validateLength(length,MAX_INPUT);
        byte[] content=new byte[(int)length];
        in.readFully(content);
        requireEof(in);
        return content;
    }

    public static void writeRequest(OutputStream target,InputStream content,long length)throws IOException{
        validateLength(length,MAX_INPUT);
        var out=new DataOutputStream(target);
        out.writeInt(MAGIC);
        out.writeLong(length);
        copyExact(content,out,length);
        requireEof(content);
        out.flush();
    }

    public static void readRequest(InputStream source,OutputStream target)throws IOException{
        var in=new DataInputStream(source);
        requireMagic(in);
        long length=in.readLong();
        validateLength(length,MAX_INPUT);
        copyExact(in,target,length);
        requireEof(in);
    }

    public static void writeResponse(OutputStream target,String json)throws IOException{
        if(json.length()>MAX_RESPONSE)throw new IOException("Invalid frame length");
        var encoded=StandardCharsets.UTF_8.newEncoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .encode(java.nio.CharBuffer.wrap(json));
        validateLength(encoded.remaining(),MAX_RESPONSE);
        var out=new DataOutputStream(target);
        out.writeInt(MAGIC);
        out.writeInt(encoded.remaining());
        byte[] bytes=new byte[encoded.remaining()];
        encoded.get(bytes);
        out.write(bytes);
        out.flush();
    }

    public static String readResponse(InputStream source)throws IOException{
        var in=new DataInputStream(source);
        requireMagic(in);
        int length=in.readInt();
        validateLength(length,MAX_RESPONSE);
        byte[] bytes=new byte[length];
        in.readFully(bytes);
        requireEof(in);
        return StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes)).toString();
    }

    private static void requireMagic(DataInputStream in)throws IOException{
        if(in.readInt()!=MAGIC)throw new IOException("Invalid frame header");
    }

    private static void requireEof(InputStream in)throws IOException{
        if(in.read()!=-1)throw new IOException("Trailing frame data");
    }

    private static void copyExact(InputStream in,OutputStream out,long remaining)throws IOException{
        byte[] buffer=new byte[8192];
        while(remaining>0){
            int count=in.read(buffer,0,(int)Math.min(buffer.length,remaining));
            if(count<0)throw new EOFException("Truncated frame");
            if(count==0)throw new IOException("Input made no progress");
            out.write(buffer,0,count);
            remaining-=count;
        }
    }
}
