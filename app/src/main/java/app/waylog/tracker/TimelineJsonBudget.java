package app.waylog.tracker;
import java.io.FilterReader;
import java.io.IOException;
import java.io.Reader;

/** Validate resource budgets before JsonReader can grow a token or nesting stack.
 * Count raw JSON characters (not decoded code points); independent of provider metadata.
 * File input uses a UTF-8 byte budget as well. */
final class TimelineJsonBudget extends FilterReader {
    static final long MAX_BYTES=512L*1024*1024;
    static final long MAX_CHARS=MAX_BYTES;
    static final int TOKEN_LIMIT=64*1024, DEPTH_LIMIT=40;
    private final long max;private final int tokenLimit;
    private long total;
    private int token,depth;
    private boolean string,slash;
    TimelineJsonBudget(Reader r,long max,int tokenLimit){super(r);this.max=max;this.tokenLimit=tokenLimit;}
    private void check(int c)throws IOException{
        if(++total>max)throw limit();
        if(string){
            if(++token>tokenLimit)throw limit();
            if(slash){slash=false;return;}
            if(c=='\\'){slash=true;return;}
            if(c=='"'){string=false;token=0;}
        }else if(c=='"'){string=true;token=0;}
        else if(c=='{'||c=='['){token=0;if(++depth>DEPTH_LIMIT)throw limit();}
        else if(c=='}'||c==']'){token=0;if(--depth<0)throw limit();}
        else if(c==','||c==':'||c==' '||c=='\t'||c=='\n'||c=='\r'){token=0;}
        else if(++token>tokenLimit)throw limit();
    }
    static IOException limit(){return new IOException("Timeline import exceeds its resource limits");}
    @Override public int read()throws IOException{int c=super.read();if(c>=0)check(c);return c;}
    @Override public int read(char[] b,int off,int len)throws IOException{
        int n=super.read(b,off,len);for(int i=0;i<n;i++)check(b[off+i]);return n;
    }
    static java.io.InputStream bounded(java.io.InputStream input,long max){
        return new java.io.FilterInputStream(input) {
            long used;
            @Override public int read()throws IOException{
                int b=super.read();if(b>=0&&++used>max)throw limit();return b;
            }
            @Override public int read(byte[] b,int off,int len)throws IOException{
                int n=super.read(b,off,len);if(n>0&&(used+=n)>max)throw limit();return n;
            }
        };
    }
}
