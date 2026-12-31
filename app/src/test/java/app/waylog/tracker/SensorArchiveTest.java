package app.waylog.tracker;
import org.junit.Test;
import java.io.*;
import java.nio.charset.StandardCharsets;
import javax.crypto.spec.SecretKeySpec;
import static org.junit.Assert.*;

public class SensorArchiveTest {
    private static final SecretKeySpec KEY=new SecretKeySpec(new byte[32],"AES");
    private byte[] fixture()throws Exception{
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        try(SensorArchive.Writer w=new SensorArchive.Writer(out,KEY,"fixture",SensorArchive.SESSION_LIMIT)){
            assertTrue(w.line("{\"kind\":\"session\"}",false));w.flushChunk();
            assertTrue(w.line("{\"kind\":\"sample\",\"eventElapsedRealtimeNs\":1234567890123,\"values\":[1.25,-9.81,0]}",false));w.flushChunk();
            assertTrue(w.line("{\"kind\":\"summary\",\"sampleCount\":1}",true));
        }
        return out.toByteArray();
    }
    @Test public void preservesRawNanosAndValuesAcrossAuthenticatedChunks()throws Exception{
        byte[] sealed=fixture();assertFalse(new String(sealed,StandardCharsets.UTF_8).contains("1234567890123"));
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        SensorArchive.ReadResult read=SensorArchive.read(new ByteArrayInputStream(sealed),out,KEY,"fixture");
        assertEquals(3,read.chunks);assertFalse(read.truncated);assertTrue(read.complete);
        assertEquals("{\"kind\":\"session\"}\n{\"kind\":\"sample\",\"eventElapsedRealtimeNs\":1234567890123,\"values\":[1.25,-9.81,0]}\n{\"kind\":\"summary\",\"sampleCount\":1}\n",out.toString("UTF-8"));
    }
    @Test public void tamperingAndWrongSessionIdFailAuthentication()throws Exception{
        byte[] sealed=fixture();sealed[sealed.length-3]^=1;
        try{SensorArchive.read(new ByteArrayInputStream(sealed),null,KEY,"fixture");fail();}catch(java.security.GeneralSecurityException expected){}
        try{SensorArchive.read(new ByteArrayInputStream(fixture()),null,KEY,"wrong");fail();}catch(java.security.GeneralSecurityException expected){}
    }
    @Test public void interruptedTailExportsOnlyCompleteAuthenticatedChunks()throws Exception{
        byte[] sealed=fixture();ByteArrayOutputStream out=new ByteArrayOutputStream();
        SensorArchive.ReadResult r=SensorArchive.read(new ByteArrayInputStream(java.util.Arrays.copyOf(sealed,sealed.length-8)),out,KEY,"fixture");
        assertTrue(r.truncated);assertFalse(r.complete);assertEquals(2,r.chunks);assertFalse(out.toString("UTF-8").contains("summary"));
    }
    @Test public void exactBoundaryTruncationAndTrailingDataDetected()throws Exception{
        ByteArrayOutputStream file=new ByteArrayOutputStream();
        int prior;
        try(SensorArchive.Writer w=new SensorArchive.Writer(file,KEY,"fixture",SensorArchive.SESSION_LIMIT)){
            assertTrue(w.line("header",false));w.flushChunk();prior=file.size();
            assertTrue(w.line("summary",true));
        }
        byte[] bytes=file.toByteArray();
        SensorArchive.ReadResult missing=SensorArchive.read(new ByteArrayInputStream(java.util.Arrays.copyOf(bytes,prior)),null,KEY,"fixture");
        assertFalse(missing.truncated);assertFalse(missing.complete);
        try{SensorArchive.read(new ByteArrayInputStream(java.util.Arrays.copyOf(bytes,bytes.length+1)),null,KEY,"fixture");fail();}catch(IOException expected){}
    }
    @Test public void quotaReservesFinalSummaryAndNeverExceedsBudget()throws Exception{
        long budget=SensorArchive.CHUNK*3L;ByteArrayOutputStream out=new ByteArrayOutputStream();
        try(SensorArchive.Writer w=new SensorArchive.Writer(out,KEY,"fixture",budget)){
            String sample="x".repeat(1024);int count=0;
            while(w.line(sample,false)){assertTrue(++count<200);}
            assertTrue(w.line("{\"kind\":\"summary\"}",true));
            w.flushChunk();
        }
        assertTrue(out.size()<=budget);
    }
}
