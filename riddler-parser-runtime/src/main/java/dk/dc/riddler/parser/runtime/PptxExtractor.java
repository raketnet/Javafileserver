package dk.dc.riddler.parser.runtime;

import dk.dc.riddler.parser.protocol.ParserResponse;
import org.apache.poi.openxml4j.opc.OPCPackage;
import org.apache.poi.xslf.usermodel.XMLSlideShow;
import org.apache.poi.xslf.usermodel.XSLFTextShape;
import java.io.*;

/** Bounded extraction of top-level slide text; no rendering or embedded objects. */
final class PptxExtractor implements OoxmlDocumentExtractor {
    static final String MIME="application/vnd.openxmlformats-officedocument.presentationml.presentation";
    private static final int MAX_SLIDES=500;
    private static final int MAX_SHAPES=10000;

    @Override public boolean supports(String mime){return MIME.equals(mime);}

    @Override public ParserResponse extractPackage(String mime,OPCPackage pack)throws IOException{
        if(!supports(mime))throw new IOException("Unsupported extraction format");
        try(var presentation=new XMLSlideShow(pack)){
                if(presentation.getSlides().size()>MAX_SLIDES)
                    throw new IOException("Presentation slide limit exceeded");
                var text=new BoundedText();
                int shapes=0;
                outer:
                for(var slide:presentation.getSlides()){
                    for(var shape:slide.getShapes()){
                        if(++shapes>MAX_SHAPES){text.markTruncated();break outer;}
                        if(!(shape instanceof XSLFTextShape textShape))continue;
                        String value=textShape.getText();
                        if(value==null||value.isEmpty())continue;
                        value+="\n";
                        if(!text.append(value))break outer;
                    }
                }
                return text.result(mime);
            }
        }catch(IOException|RuntimeException failure){
            throw new IOException("PPTX extraction failed");
        }
    }
}
