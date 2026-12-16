package dk.dc.riddler.parser.runtime;

import dk.dc.riddler.parser.protocol.ParserResponse;
import org.apache.poi.openxml4j.opc.OPCPackage;
import org.apache.poi.openxml4j.exceptions.InvalidFormatException;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import java.io.*;

/** Bounded spreadsheet extraction. Formula cells use stored cached values only. */
final class XlsxExtractor implements DocumentExtractor {
    static final String MIME="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
    private static final int MAX_CELLS=10000;
    private static final int MAX_SHEETS=100;

    @Override public boolean supports(String mime){return MIME.equals(mime);}

    @Override public ParserResponse extract(String mime,byte[] content)throws IOException{
        if(!supports(mime))throw new IOException("Unsupported extraction format");
        OoxmlPackageGuard.configure();
        try(var pack=OPCPackage.open(new ByteArrayInputStream(content))){
            if(!MIME.equals(OoxmlPackageGuard.detectFormat(pack)))
                throw new IOException("Unsupported spreadsheet package");
            try(var workbook=new XSSFWorkbook(pack)){
                if(workbook.getNumberOfSheets()>MAX_SHEETS)
                    throw new IOException("Spreadsheet sheet limit exceeded");
                var text=new StringBuilder(ParserResponse.MAX_TEXT_LENGTH);
                boolean truncated=false;
                int cells=0;
                outer:
                for(var sheet:workbook){
                    for(var row:sheet){
                        for(var cell:row){
                            if(++cells>MAX_CELLS){truncated=true;break outer;}
                            String value=value(cell);
                            if(value.isEmpty())continue;
                            value+="\n";
                            int accepted=Math.min(value.length(),ParserResponse.MAX_TEXT_LENGTH-text.length());
                            text.append(value,0,accepted);
                            if(accepted<value.length()){truncated=true;break outer;}
                        }
                    }
                }
                if(!text.isEmpty()&&Character.isHighSurrogate(text.charAt(text.length()-1))){
                    text.setLength(text.length()-1);
                    truncated=true;
                }
                return new ParserResponse(mime,text.toString(),truncated);
            }
        }catch(IOException|InvalidFormatException|RuntimeException failure){
            throw new IOException("XLSX extraction failed");
        }
    }

    private static String value(Cell cell){
        var type=cell.getCellType();
        if(type==CellType.FORMULA)type=cell.getCachedFormulaResultType();
        return switch(type){
            case STRING -> cell.getStringCellValue();
            case NUMERIC -> Double.toString(cell.getNumericCellValue());
            case BOOLEAN -> Boolean.toString(cell.getBooleanCellValue());
            default -> "";
        };
    }
}
