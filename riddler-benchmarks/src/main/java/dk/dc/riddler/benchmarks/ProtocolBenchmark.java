package dk.dc.riddler.benchmarks;

import dk.dc.riddler.parser.protocol.ParserProtocol;
import dk.dc.riddler.parser.protocol.ParserResponse;
import org.openjdk.jmh.annotations.*;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.security.MessageDigest;
import java.util.Random;
import java.util.concurrent.TimeUnit;

@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MICROSECONDS)
@Warmup(iterations=3,time=1)
@Measurement(iterations=5,time=1)
@Fork(value=2,jvmArgsAppend={"-Xms512m","-Xmx512m"})
public class ProtocolBenchmark {
    @State(Scope.Thread)
    public static class Payload {
        @Param({"4096","1048576","10485760"})
        public int bytes;
        private byte[] content,frame;
        private MessageDigest digest;

        @Setup(Level.Trial)
        public void setup()throws Exception{
            content=new byte[bytes];
            new Random(42).nextBytes(content);
            frame=ParserProtocol.encodeRequest(new ByteArrayInputStream(content),content.length);
            digest=MessageDigest.getInstance("SHA-256");
        }
    }

    @State(Scope.Thread)
    public static class Response {
        @Param({"128","4096"})
        public int characters;
        private String json;
        private ParserResponse response;

        @Setup(Level.Trial)
        public void setup()throws IOException{
            response=new ParserResponse("text/plain","x".repeat(characters),false);
            json=response.toJson();
        }
    }

    @Benchmark public byte[] encodeRequest(Payload p)throws IOException{
        return ParserProtocol.encodeRequest(new ByteArrayInputStream(p.content),p.content.length);
    }

    @Benchmark public byte[] decodeRequest(Payload p)throws IOException{
        return ParserProtocol.decodeRequest(new ByteArrayInputStream(p.frame));
    }

    @Benchmark public byte[] sha256(Payload p){
        return p.digest.digest(p.content);
    }

    @Benchmark public ParserResponse parseResponse(Response r)throws IOException{
        return ParserResponse.parse(r.json);
    }

    @Benchmark public String encodeResponse(Response r)throws IOException{
        return r.response.toJson();
    }
}
