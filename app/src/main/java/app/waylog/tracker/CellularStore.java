package app.waylog.tracker;

import android.content.Context;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import java.io.*;
import java.security.KeyStore;
import java.util.*;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;

/** Separate encrypted no-backup files; never part of GPS archives or automatic exports. */
final class CellularStore {
    static final long TOTAL_LIMIT=64L*1024*1024, SESSION_LIMIT=8L*1024*1024;
    static final int SESSION_COUNT=64;
    private static final String ALIAS="waylog.cellular-lab.v1";
    private final File dir;
    CellularStore(Context c){this(new File(c.getNoBackupFilesDir(),"cellular-lab"));}
    CellularStore(File dir){this.dir=dir;}
    static synchronized SecretKey key(boolean create)throws Exception{
        KeyStore ks=KeyStore.getInstance("AndroidKeyStore");ks.load(null);
        if(ks.containsAlias(ALIAS))return (SecretKey)ks.getKey(ALIAS,null);
        if(!create)throw new IOException("Cellular archive key unavailable");
        KeyGenerator generator=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build());
        return generator.generateKey();
    }
    synchronized File[] sessions(){
        File[] files=dir.listFiles(f->f.isFile()&&f.getName().matches("[0-9a-f-]{36}\\.(wlc|partial)"));
        if(files==null)return new File[0];
        Arrays.sort(files,Comparator.comparingLong(File::lastModified).reversed());return files;
    }
    synchronized long used(){long count=0;for(File f:sessions())count+=f.length();return count;}
    static String id(File f){return f.getName().substring(0,36);}
    synchronized File create()throws IOException{
        if(!dir.isDirectory()&&!dir.mkdirs())throw new IOException("Private store unavailable");
        if(sessions().length>=SESSION_COUNT||used()>TOTAL_LIMIT-2*SensorArchive.CHUNK)throw new IOException("Cellular archive quota. Export/delete a session.");
        File f=new File(dir,UUID.randomUUID()+".partial");
        if(!f.createNewFile())throw new IOException("Could not create archive");return f;
    }
    synchronized File complete(File partial)throws IOException{
        if(!partial.getParentFile().equals(dir))throw new IOException("Invalid archive");
        File f=new File(dir,id(partial)+".wlc");
        if(!partial.renameTo(f))throw new IOException("Could not finalize; partial retained");return f;
    }
    synchronized boolean delete(File f){return f.getParentFile().equals(dir)&&f.delete();}
    void export(File f,OutputStream target)throws Exception{
        if(!f.getParentFile().equals(dir))throw new IOException("Invalid archive");
        SecretKey key=key(false);SensorArchive.ReadResult first;
        try(InputStream in=new FileInputStream(f)){first=SensorArchive.read(in,null,key,id(f));}
        if(first.chunks==0||(!first.complete||first.truncated)&&f.getName().endsWith(".wlc"))throw new IOException("Missing authenticated data");
        try(InputStream in=new FileInputStream(f)){SensorArchive.read(in,target,key,id(f));}
        if(f.getName().endsWith(".partial"))target.write("{\"kind\":\"recovery\",\"warning\":\"Interrupted session; only authenticated chunks exported.\"}\n".getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }
}
