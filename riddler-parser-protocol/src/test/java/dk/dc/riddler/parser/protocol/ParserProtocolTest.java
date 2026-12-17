package dk.dc.riddler.parser.protocol;

import java.io.*;
import java.util.Arrays;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ParserProtocolTest {
    @Test void exactAllocationCodecMatchesStreamCodec()throws IOException{
        byte[] data={1,2,3};
        byte[] frame=ParserProtocol.encodeRequest(new ByteArrayInputStream(data),data.length);
        var expected=new ByteArrayOutputStream();
        ParserProtocol.writeRequest(expected,new ByteArrayInputStream(data),data.length);
        assertArrayEquals(expected.toByteArray(),frame);
        assertArrayEquals(data,ParserProtocol.decodeRequest(new ByteArrayInputStream(frame)));
        assertThrows(IOException.class,()->ParserProtocol.decodeRequest(new ByteArrayInputStream(Arrays.copyOf(frame,frame.length+1))));
        assertThrows(IOException.class,()->ParserProtocol.encodeRequest(new ByteArrayInputStream(data),2));
        assertThrows(IOException.class,()->ParserProtocol.encodeRequest(new ByteArrayInputStream(data),4));
    }

    @Test void requestRoundTrip()throws IOException{
        byte[] content={1,2,3};
        var frame=new ByteArrayOutputStream();
        ParserProtocol.writeRequest(frame,new ByteArrayInputStream(content),content.length);
        var decoded=new ByteArrayOutputStream();
        ParserProtocol.readRequest(new ByteArrayInputStream(frame.toByteArray()),decoded);
        assertArrayEquals(content,decoded.toByteArray());
    }

    @Test void responseRoundTrip()throws IOException{
        String json="{\"text\":\"æøå\"}";
        var frame=new ByteArrayOutputStream();
        ParserProtocol.writeResponse(frame,json);
        assertEquals(json,ParserProtocol.readResponse(new ByteArrayInputStream(frame.toByteArray())));
    }

    @Test void rejectsInvalidRequestLengthsAndContent()throws IOException{
        for(long length:new long[]{-1,ParserProtocol.MAX_INPUT+1L}){
            var frame=new ByteArrayOutputStream();
            assertThrows(IOException.class,()->ParserProtocol.writeRequest(frame,
                    InputStream.nullInputStream(),length));
            assertEquals(0,frame.size());
            var out=new DataOutputStream(frame);
            out.writeInt(0x52445031);
            out.writeLong(length);
            assertThrows(IOException.class,()->ParserProtocol.readRequest(
                    new ByteArrayInputStream(frame.toByteArray()),OutputStream.nullOutputStream()));
        }
        assertThrows(IOException.class,()->ParserProtocol.writeRequest(OutputStream.nullOutputStream(),
                new ByteArrayInputStream(new byte[1]),2));
        assertThrows(IOException.class,()->ParserProtocol.writeRequest(OutputStream.nullOutputStream(),
                new ByteArrayInputStream(new byte[2]),1));
    }

    @Test void rejectsMalformedResponses()throws IOException{
        var frame=new ByteArrayOutputStream();
        ParserProtocol.writeResponse(frame,"{}");
        byte[] valid=frame.toByteArray();
        byte[] wrong=valid.clone();
        wrong[0]=0;
        for(byte[] invalid:new byte[][]{wrong,Arrays.copyOf(valid,valid.length-1),
                Arrays.copyOf(valid,valid.length+1),response(1,new byte[]{(byte)0xff}),
                response(-1,new byte[0]),response(ParserProtocol.MAX_RESPONSE+1,new byte[0])}){
            assertThrows(IOException.class,()->ParserProtocol.readResponse(new ByteArrayInputStream(invalid)));
        }
        assertThrows(IOException.class,()->ParserProtocol.writeResponse(OutputStream.nullOutputStream(),
                "æ".repeat(ParserProtocol.MAX_RESPONSE)));
        assertThrows(IOException.class,()->ParserProtocol.writeResponse(OutputStream.nullOutputStream(),
                String.valueOf((char)0xd800)));
    }

    @Test void acceptsExactResponseLimitAndPreservesOwnership()throws IOException{
        var frame=new ByteArrayOutputStream(){
            @Override public void close(){fail("Caller owns output");}
        };
        String payload="x".repeat(ParserProtocol.MAX_RESPONSE);
        ParserProtocol.writeResponse(frame,payload);
        var input=new ByteArrayInputStream(frame.toByteArray()){
            @Override public void close(){fail("Caller owns input");}
        };
        assertEquals(payload,ParserProtocol.readResponse(input));
    }

    private static byte[] response(int length,byte[] payload)throws IOException{
        var bytes=new ByteArrayOutputStream();
        var out=new DataOutputStream(bytes);
        out.writeInt(0x52445031);
        out.writeInt(length);
        out.write(payload);
        return bytes.toByteArray();
    }
}
