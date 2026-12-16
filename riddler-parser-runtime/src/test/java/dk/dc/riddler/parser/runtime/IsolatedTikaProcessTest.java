package dk.dc.riddler.parser.runtime;

import dk.dc.riddler.parser.protocol.ParserProtocol;
import dk.dc.riddler.parser.protocol.ParserResponse;

import dk.dc.riddler.processing.tika.IsolatedTikaProcessor;
import dk.dc.riddler.core.FileRecord;
import dk.dc.riddler.core.cas.TenantId;
import dk.dc.riddler.core.processing.*;
import dk.dc.riddler.processing.process.ProcessSupervisor;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class IsolatedTikaProcessTest {
    @TempDir Path directory;

    private IsolatedTikaProcessor processor(){
        String executable=System.getProperty("os.name").startsWith("Windows")?"java.exe":"java";
        String java=Path.of(System.getProperty("java.home"),"bin",executable).toString();
        String classpath=System.getProperty("surefire.test.class.path",System.getProperty("java.class.path"));
        String separator=System.getProperty("path.separator");
        classpath=Arrays.stream(classpath.split(Pattern.quote(separator),-1))
                .map(entry->Path.of(entry).toAbsolutePath().normalize().toString())
                .collect(Collectors.joining(separator));
        var supervisor=new ProcessSupervisor(List.of(java,"-Xmx128m","-cp",classpath,
                ParserChildMain.class.getName()),directory.toAbsolutePath(),
                Duration.ofSeconds(30),ParserProtocol.MAX_INPUT+12,ParserProtocol.MAX_RESPONSE+8);
        return new IsolatedTikaProcessor(supervisor);
    }

    private ProcessingResult extract(IsolatedTikaProcessor processor,String content)throws IOException{
        return extract(processor,content.getBytes(StandardCharsets.UTF_8));
    }

    private ProcessingResult extract(IsolatedTikaProcessor processor,byte[] bytes)throws IOException{
        UUID id=UUID.randomUUID();
        var job=new ProcessingJobId(new TenantId(UUID.randomUUID()),id,"tika","v1");
        var file=new FileRecord(id,"misleading.pdf","application/pdf",bytes.length,"",Instant.now());
        var result=processor.process(job,file,new ByteArrayInputStream(bytes));
        assertEquals(job,result.jobId());
        assertEquals(ProcessingResult.Verdict.NOT_APPLICABLE,result.verdict());
        return result;
    }

    @Test void extractsAndTruncatesThroughRealChildProcess()throws IOException{
        {
            var processor=processor();
            var result=extract(processor,"Hello world\n");
            assertEquals("text/plain",result.attributes().get("detectedMimeType"));
            assertEquals("Hello world\n",result.attributes().get("text"));
            assertEquals("false",result.attributes().get("truncated"));
            result=extract(processor,"hello ".repeat(1000));
            assertEquals(4096,result.attributes().get("text").length());
            assertEquals("true",result.attributes().get("truncated"));
        }
    }

    @Test void extractsPdfThroughRealChildProcess()throws IOException{
        var processor=processor();
        var result=extract(processor,PdfExtractorTest.pdf(2,false));
        assertEquals("application/pdf",result.attributes().get("detectedMimeType"));
        assertTrue(result.attributes().get("text").contains("Riddler PDF extraction test line"));
        assertEquals("false",result.attributes().get("truncated"));
        result=extract(processor,PdfExtractorTest.pdf(200,false));
        assertEquals(ParserResponse.MAX_TEXT_LENGTH,result.attributes().get("text").length());
        assertEquals("true",result.attributes().get("truncated"));
        assertThrows(IOException.class,()->extract(processor,PdfExtractorTest.pdf(1,true)));
        assertEquals("Hello world\n",extract(processor,"Hello world\n").attributes().get("text"));
    }

    @Test void extractsOfficeFormatsThroughRealChildProcess()throws IOException{
        var processor=processor();
        var word=extract(processor,DocxExtractorTest.docx("Riddler Word integration"));
        assertEquals(DocxExtractor.MIME,word.attributes().get("detectedMimeType"));
        assertTrue(word.attributes().get("text").contains("Riddler Word integration"));
        var excel=extract(processor,XlsxExtractorTest.workbook("Riddler Excel integration"));
        assertEquals(XlsxExtractor.MIME,excel.attributes().get("detectedMimeType"));
        assertTrue(excel.attributes().get("text").contains("Riddler Excel integration"));
        assertTrue(excel.attributes().get("text").contains("123.0"));
        var powerpoint=extract(processor,PptxExtractorTest.presentation("Riddler PowerPoint integration"));
        assertEquals(PptxExtractor.MIME,powerpoint.attributes().get("detectedMimeType"));
        assertTrue(powerpoint.attributes().get("text").contains("Riddler PowerPoint integration"));
        var longWord=extract(processor,DocxExtractorTest.docx("hello ".repeat(800)));
        assertEquals(ParserResponse.MAX_TEXT_LENGTH,longWord.attributes().get("text").length());
        assertEquals("true",longWord.attributes().get("truncated"));
        byte[] damaged=java.util.Arrays.copyOf(DocxExtractorTest.docx("damaged"),100);
        assertThrows(IOException.class,()->extract(processor,damaged));
        assertEquals("Hello world\n",extract(processor,"Hello world\n").attributes().get("text"));
    }

    @Test void rejectsUnsupportedContentAndRecovers()throws IOException{
        {
            var processor=processor();
            assertThrows(IOException.class,()->extract(processor,"%PDF-1.7\n"));
            assertEquals("Hello world\n",extract(processor,"Hello world\n").attributes().get("text"));
        }
    }
}
