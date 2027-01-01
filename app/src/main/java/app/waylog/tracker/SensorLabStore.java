package app.waylog.tracker;
import android.content.Context;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import java.io.*;
import java.security.KeyStore;
import java.util.*;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;

/** Dedicated private encrypted area: never part of GPS backups, reports or history. */
final class SensorLabStore {
    private static final String ALIAS="waylog.sensor-lab.v1";
    private final File dir;
    SensorLabStore(Context c) {this(new File(c.getNoBackupFilesDir(),"sensor-lab"));}
    SensorLabStore(File dir) {this.dir=dir;}
    static synchronized SecretKey key(boolean create)throws Exception {
        KeyStore ks=KeyStore.getInstance("AndroidKeyStore");ks.load(null);
        if(ks.containsAlias(ALIAS))return (SecretKey)ks.getKey(ALIAS,null);
        if(!create)throw new IOException("Sensor archive key unavailable");
        KeyGenerator gen=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");
        gen.init(new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256).build());
        return gen.generateKey();
    }
    synchronized File[] sessions() {
        File[] files=dir.listFiles(f->f.isFile()&&f.getName().matches("[0-9a-f-]{36}\\.(wls|partial)"));
        if(files==null)return new File[0];
        Arrays.sort(files,Comparator.comparingLong(File::lastModified).reversed());return files;
    }
    synchronized long used() {long n=0;for(File f:sessions())n+=f.length();return n;}
    static String id(File f){return f.getName().substring(0,36);}
    synchronized File create()throws IOException {
        if(!dir.isDirectory()&&!dir.mkdirs())throw new IOException("Private store unavailable");
        if(sessions().length>=256)throw new IOException("Sensor session count limit. Export/delete a session.");
        if(used()>SensorArchive.TOTAL_LIMIT-2*SensorArchive.CHUNK)throw new IOException("Sensor archive quota. Export/delete a session.");
        File f=new File(dir,UUID.randomUUID()+".partial");
        if(!f.createNewFile())throw new IOException("Could not create sensor session");
        return f;
    }
    synchronized File complete(File partial)throws IOException {
        File f=new File(dir,id(partial)+".wls");
        if(!partial.renameTo(f))throw new IOException("Could not finalize file; partial retained");
        return f;
    }
    synchronized boolean delete(File f) {return f.getParentFile().equals(dir)&&f.delete();}
    /** Authenticated metadata preview. Reads one bounded chunk at a time, never stores raw values. */
    String preview(File f)throws Exception {
        final class Metadata extends OutputStream {
            org.json.JSONObject header,summary;
            long samples;
            @Override public void write(int b)throws IOException{throw new IOException("Expected framed chunk");}
            @Override public void write(byte[] b,int off,int len)throws IOException{
                String chunk=new String(b,off,len,java.nio.charset.StandardCharsets.UTF_8);
                for(String line:chunk.split("\\n")){
                    if(line.startsWith("{\"kind\":\"sample\"")){samples++;continue;}
                    if(line.isEmpty())continue;
                    try{
                        org.json.JSONObject object=new org.json.JSONObject(line);
                        if("session".equals(object.optString("kind")))header=object;
                        else if("summary".equals(object.optString("kind")))summary=object;
                    }catch(org.json.JSONException e){throw new IOException("Invalid session metadata",e);}
                }
            }
        }
        Metadata m=new Metadata();SensorArchive.ReadResult check;
        try(InputStream in=new FileInputStream(f)){check=SensorArchive.read(in,m,key(false),id(f));}
        if(m.header==null||check.chunks==0)throw new IOException("Missing authenticated metadata");
        if(f.getName().endsWith(".wls")&&(!check.complete||check.truncated||m.summary==null))throw new IOException("Saved session incomplete");
        if(check.complete&&m.summary!=null&&m.summary.getLong("sampleCount")!=m.samples)throw new IOException("Sample count does not match authenticated summary");
        StringBuilder result=new StringBuilder(f.getName().endsWith(".partial")?"Interrupted archive · authenticated chunks only":"Saved encrypted recording");
        result.append("\n").append(m.samples).append(" authenticated sample rows");
        result.append("\nRequested rate: ").append(m.header.getInt("requestedHz")).append(" Hz");
        if(m.summary!=null&&check.complete){
            long seconds=Math.max(0,(m.summary.getLong("stopElapsedRealtimeNs")-m.header.getLong("anchorElapsedRealtimeNs"))/1_000_000_000L);
            result.append(String.format(java.util.Locale.US,"\nDuration: %d:%02d",seconds/60,seconds%60));
            result.append("\nEnd: ").append(m.summary.optString("reason","Unknown"));
        }else result.append("\nDuration unavailable (no authenticated final summary)");
        org.json.JSONArray catalog=m.header.getJSONArray("sensorCatalog");
        result.append("\n\nSelected sensors");
        for(int i=0;i<catalog.length();i++){
            org.json.JSONObject item=catalog.getJSONObject(i);
            result.append("\n").append(SensorCatalog.label(item.getInt("type")));
            if(m.summary!=null&&check.complete){
                org.json.JSONArray stats=m.summary.optJSONArray("stats");
                if(stats!=null)for(int j=0;j<stats.length();j++){
                    org.json.JSONObject row=stats.getJSONObject(j);
                    if(row.getInt("sensorId")==item.getInt("sensorId")){
                        result.append(" · ").append(row.optLong("sampleCount")).append(" readings");
                        if(!row.optBoolean("registered"))result.append(" (unavailable)");
                        break;
                    }
                }
            }
        }
        return result.toString();
    }
    void export(File f,OutputStream target)throws Exception {
        SecretKey k=key(false);
        // First verify every complete chunk before sending data to a provider.
        SensorArchive.ReadResult first;
        try(InputStream in=new FileInputStream(f)){first=SensorArchive.read(in,null,k,id(f));}
        if(first.chunks==0)throw new IOException("No complete authenticated samples");
        if((first.truncated||!first.complete)&&f.getName().endsWith(".wls"))throw new IOException("Saved session missing authenticated final marker");
        try(InputStream in=new FileInputStream(f)){SensorArchive.read(in,target,k,id(f));}
        if(f.getName().endsWith(".partial"))target.write("{\"kind\":\"recovery\",\"warning\":\"Interrupted archive; only authenticated complete chunks exported. Final counts may be unavailable.\"}\n".getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }
}
