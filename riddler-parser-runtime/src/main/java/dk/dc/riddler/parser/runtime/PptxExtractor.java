package dk.dc.riddler.parser.runtime;

import dk.dc.riddler.parser.protocol.ParserResponse;
import org.apache.poi.openxml4j.opc.OPCPackage;
import org.apache.poi.openxml4j.exceptions.InvalidFormatException;
import org.apache.poi.xslf.usermodel.XMLSlideShow;
import org.apache.poi.xslf.usermodel.XSLFTextShape;
import java.io.*;

/** Bounded extraction of top-level slide text; no rendering or embedded objects. */
final class PptxExtractor implements DocumentExtractor {
    static final String MIME="application/vnd.openxmlformats-officedocument.presentationml.presentation";
    private static final int MAX_SLIDES=500;
    private static final int MAX_SHAPES=10000;

    @Override public boolean supports(String mime){return MIME.equals(mime);}

    @Override public ParserResponse extract(String mime,byte[] content)throws IOException{
        if(!supports(mime))throw new IOException("Unsupported extraction format");
        OoxmlPackageGuard.configure();
        try(var pack=OPCPackage.open(new ByteArrayInputStream(content))){
            if(!MIME.equals(OoxmlPackageGuard.detectFormat(pack)))
                throw new IOException("Unsupported presentation package");
            try(var presentation=new XMLSlideShow(pack)){
                if(presentation.getSlides().size()>MAX_SLIDES)
                    throw new IOException("Presentation slide limit exceeded");
                var text=new StringBuilder(ParserResponse.MAX_TEXT_LENGTH);
                boolean truncated=false;
                int shapes=0;
                outer:
                for(var slide:presentation.getSlides()){
                    for(var shape:slide.getShapes()){
                        if(++shapes>MAX_SHAPES){truncated=true;break outer;}
                        if(!(shape instanceof XSLFTextShape textShape))continue;
                        String value=textShape.getText();
                        if(value==null||value.isEmpty())continue;
                        value+="\n";
                        int accepted=Math.min(value.length(),ParserResponse.MAX_TEXT_LENGTH-text.length());
                        text.append(value,0,accepted);
                        if(accepted<value.length()){truncated=true;break outer;}
                    }
                }
                if(!text.isEmpty()&&Character.isHighSurrogate(text.charAt(text.length()-1))){
                    text.setLength(text.length()-1);
                    truncated=true;
                }
                return new ParserResponse(mime,text.toString(),truncated);
            }
        }catch(IOException|InvalidFormatException|RuntimeException failure){
            throw new IOException("PPTX extraction failed");
        }
    }
}
