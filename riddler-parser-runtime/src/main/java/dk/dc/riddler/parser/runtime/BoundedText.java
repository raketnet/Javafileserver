package dk.dc.riddler.parser.runtime;

import dk.dc.riddler.parser.protocol.ParserResponse;
import java.io.Writer;
import java.util.Objects;

/** Shared output bound in UTF-16 units. Retains a prefix and records omissions. */
final class BoundedText extends Writer {
    private final StringBuilder text=new StringBuilder(ParserResponse.MAX_TEXT_LENGTH);
    private boolean truncated;

    boolean append(String value){
        Objects.requireNonNull(value);
        int accepted=Math.min(value.length(),ParserResponse.MAX_TEXT_LENGTH-text.length());
        text.append(value,0,accepted);
        if(accepted<value.length())truncated=true;
        return !truncated;
    }

    void markTruncated(){truncated=true;}

    @Override public void write(char[] chars,int offset,int length){
        Objects.checkFromIndexSize(offset,length,chars.length);
        int accepted=Math.min(length,ParserResponse.MAX_TEXT_LENGTH-text.length());
        text.append(chars,offset,accepted);
        if(accepted<length)truncated=true;
    }

    @Override public void flush(){}
    @Override public void close(){}

    ParserResponse result(String mime){
        int end=text.length();
        boolean split=end>0&&Character.isHighSurrogate(text.charAt(end-1));
        return new ParserResponse(mime,text.substring(0,split?end-1:end),truncated||split);
    }
}
