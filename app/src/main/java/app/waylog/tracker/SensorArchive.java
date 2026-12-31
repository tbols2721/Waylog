package app.waylog.tracker;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Arrays;
import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** Bounded independently authenticated chunks. No plaintext sensor samples on disk. */
final class SensorArchive {
    static final int CHUNK=64*1024;
    static final long SESSION_LIMIT=64L*1024*1024, TOTAL_LIMIT=512L*1024*1024;
    private static final byte[] MAGIC="WLSENS01".getBytes(StandardCharsets.US_ASCII);
    private static byte[] aad(String id,long sequence) {
        byte[] name=id.getBytes(StandardCharsets.US_ASCII);
        return ByteBuffer.allocate(MAGIC.length+name.length+8).put(MAGIC).put(name).putLong(sequence).array();
    }
    static final class Writer implements Closeable {
        private final DataOutputStream out;
        private final SecretKey key;
        private final String id;
        private final long limit;
        private final ByteArrayOutputStream chunk=new ByteArrayOutputStream(CHUNK);
        private long seq,bytes=MAGIC.length;
        Writer(OutputStream target, SecretKey key,String id,long limit)throws IOException {
            this.out=new DataOutputStream(new BufferedOutputStream(target));this.key=key;this.id=id;this.limit=limit;
            out.write(MAGIC);
        }
        /** Reserve one chunk for final summary, not just space for current raw sample. */
        boolean line(String text,boolean finalLine)throws IOException,GeneralSecurityException {
            byte[] b=(text+"\n").getBytes(StandardCharsets.UTF_8);
            if(b.length>CHUNK)throw new IOException("Record too large");
            long reserve=finalLine?0:CHUNK+32;
            if(bytes+chunk.size()+b.length+64+reserve>limit)return false;
            if(chunk.size()+b.length>CHUNK)flushChunk();
            chunk.write(b);return true;
        }
        void flushChunk()throws IOException,GeneralSecurityException {
            if(chunk.size()==0)return;
            Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.ENCRYPT_MODE,key);
            byte[] iv=c.getIV();if(iv.length!=12)throw new IOException("Unexpected IV");
            c.updateAAD(aad(id,seq));byte[] encrypted=c.doFinal(chunk.toByteArray());
            if(bytes+4L+iv.length+encrypted.length>limit)throw new IOException("Storage limit");
            out.writeInt(encrypted.length);out.write(iv);out.write(encrypted);out.flush();
            bytes+=4L+iv.length+encrypted.length;seq++;chunk.reset();
        }
        long bytes(){return bytes+chunk.size();}
        @Override public void close()throws IOException {
            try {flushChunk();}catch(GeneralSecurityException e){throw new IOException(e);}
            finally{out.close();}
        }
    }
    private static byte[] boundedRead(InputStream in,int size)throws IOException {
        byte[] b=new byte[size];int n=0;
        while(n<size){int count=in.read(b,n,size-n);if(count<0)break;if(count>0)n+=count;}
        return n==size?b:Arrays.copyOf(b,n);
    }
    static final class ReadResult {
        long chunks,bytes;
        boolean truncated;
    }
    /** An interrupted last chunk may be missing. Never return unauthenticated bytes. */
    static ReadResult read(InputStream source,OutputStream export,SecretKey key,String id)throws IOException,GeneralSecurityException {
        ReadResult result=new ReadResult();
        DataInputStream in=new DataInputStream(new BufferedInputStream(source));
        byte[] magic=boundedRead(in,MAGIC.length);
        if(!Arrays.equals(MAGIC,magic))throw new IOException("Invalid sensor archive");
        while(true){
            int first=in.read();if(first<0)break;
            byte[] tail=boundedRead(in,3);if(tail.length!=3){result.truncated=true;break;}
            int size=ByteBuffer.wrap(new byte[]{(byte)first,tail[0],tail[1],tail[2]}).getInt();
            if(size<16||size>CHUNK+16)throw new IOException("Invalid chunk length");
            byte[] iv=boundedRead(in,12),ciphertext=boundedRead(in,size);
            if(iv.length!=12||ciphertext.length!=size){result.truncated=true;break;}
            Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.DECRYPT_MODE,key,new GCMParameterSpec(128,iv));
            c.updateAAD(aad(id,result.chunks));byte[] plain=c.doFinal(ciphertext);
            if(result.bytes+plain.length>SESSION_LIMIT)throw new IOException("Archive exceeds limit");
            if(export!=null)export.write(plain);
            result.chunks++;result.bytes+=plain.length;
        }
        return result;
    }
}
