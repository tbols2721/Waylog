package app.waylog.tracker;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.text.DateFormat;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Date;
import java.util.UUID;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Explicitly saved aggregate counts only, in app-private storage; not part of route archives. */
final class PrivacyMonitorReports {
    static final int MAX_REPORTS=30;
    record Sample(long elapsedSeconds,boolean bleAvailable,boolean wifiAvailable,int ble,int bleRepeated,
                  int wifi,int wifiRepeated,long bleAgo,long wifiAgo) {
        JSONObject json()throws JSONException{return new JSONObject().put("elapsedSeconds",elapsedSeconds)
                .put("bleAvailable",bleAvailable).put("wifiAvailable",wifiAvailable)
                .put("ble",bleAvailable&&bleAgo>=0&&bleAgo<45?ble:JSONObject.NULL)
                .put("bleRepeated",bleAvailable&&bleAgo>=0&&bleAgo<45?bleRepeated:JSONObject.NULL)
                .put("wifi",wifiAvailable&&wifiAgo>=0&&wifiAgo<45?wifi:JSONObject.NULL)
                .put("wifiRepeated",wifiAvailable&&wifiAgo>=0&&wifiAgo<45?wifiRepeated:JSONObject.NULL)
                .put("bleSecondsSinceFresh",bleAgo).put("wifiSecondsSinceFresh",wifiAgo);}
        static Sample parse(JSONObject o)throws JSONException{
            Sample s=new Sample(o.getLong("elapsedSeconds"),o.getBoolean("bleAvailable"),o.getBoolean("wifiAvailable"),
                    o.optInt("ble",0),o.optInt("bleRepeated",0),o.optInt("wifi",0),o.optInt("wifiRepeated",0),
                    o.getLong("bleSecondsSinceFresh"),o.getLong("wifiSecondsSinceFresh"));
            if(s.elapsedSeconds<0||s.elapsedSeconds>900||s.ble<0||s.ble>256||s.bleRepeated<0||s.bleRepeated>s.ble||
                    s.wifi<0||s.wifi>256||s.wifiRepeated<0||s.wifiRepeated>s.wifi||s.bleAgo< -1||s.wifiAgo< -1)
                throw new JSONException("Invalid window sample");
            return s;
        }
    }
    record Report(long durationSeconds, boolean bleAvailable, boolean wifiAvailable,
                  NearbyObservations.Counts ble, NearbyObservations.Counts wifi,long bleAgo,long wifiAgo,List<Sample> samples) {
        String summary(){return durationSeconds+" seconds of observation window\n"+describe("BLE",bleAvailable,ble,bleAgo)+"\n"+describe("Wi-Fi",wifiAvailable,wifi,wifiAgo);}
        String description() {
            String text=summary();
            if(!samples.isEmpty()){
                StringBuilder timeline=new StringBuilder("\n\nRelative aggregate windows (recent / repeated):");
                for(Sample sample:samples) timeline.append("\n").append(sample.elapsedSeconds()).append(" s · BLE ")
                        .append(sample.bleAvailable()&&sample.bleAgo()>=0&&sample.bleAgo()<45?sample.ble()+"/"+sample.bleRepeated():"unobserved")
                        .append(" · Wi-Fi ").append(sample.wifiAvailable()&&sample.wifiAgo()>=0&&sample.wifiAgo()<45?sample.wifi()+"/"+sample.wifiRepeated():"unobserved");
                text+=timeline;
            }
            return text;
        }
        static String describe(String label,boolean available,NearbyObservations.Counts c,long ago) {
            if(!available)return label+": observer unavailable or stopped by Android";
            if(ago<0)return label+": unobserved (no fresh delivery yet)";
            if(ago>=45)return label+": unobserved recently · historical peak "+c.peak();
            return label+": "+c.recent()+" recent; "+c.repeated()+" repeated; peak "+c.peak()+
                    "; peak repeated "+c.peakRepeated()+(c.capped()?" (limit reached)":"");
        }
        private static JSONObject encode(NearbyObservations.Counts c,boolean available,long ago) throws JSONException {
            boolean fresh=available&&ago>=0&&ago<45;
            return new JSONObject().put("recent",fresh?c.recent():JSONObject.NULL)
                    .put("repeated",fresh?c.repeated():JSONObject.NULL)
                    .put("peak",ago>=0?c.peak():JSONObject.NULL)
                    .put("peakRepeated",ago>=0?c.peakRepeated():JSONObject.NULL).put("capped",c.capped());
        }
        private static NearbyObservations.Counts decode(JSONObject o) throws JSONException {
            int recent=o.optInt("recent",0),repeated=o.optInt("repeated",0),peak=o.optInt("peak",0),pr=o.optInt("peakRepeated",0);
            if(recent<0||repeated<0||repeated>recent||peak<recent||peak>NearbyObservations.MAX_IDENTITIES
                    ||pr<repeated||pr>peak)throw new JSONException("Invalid report counts");
            return new NearbyObservations.Counts(recent,repeated,peak,pr,o.getBoolean("capped"));
        }
        JSONObject json() throws JSONException {
            JSONArray trend=new JSONArray();for(Sample sample:samples)trend.put(sample.json());
            return new JSONObject().put("schema",2).put("durationSeconds",durationSeconds)
                    .put("bleAvailable",bleAvailable).put("wifiAvailable",wifiAvailable)
                    .put("bleSecondsSinceFresh",bleAgo).put("wifiSecondsSinceFresh",wifiAgo)
                    .put("ble",encode(ble,bleAvailable,bleAgo)).put("wifi",encode(wifi,wifiAvailable,wifiAgo)).put("windowSamples",trend);
        }
        static Report parse(JSONObject o) throws JSONException {
            if(o.getInt("schema")!=2)throw new JSONException("Unsupported report");
            long duration=o.getLong("durationSeconds");
            if(duration<0||duration>NearbyObservations.CONTINUOUS_MS/1000)throw new JSONException("Invalid duration");
            JSONArray raw=o.getJSONArray("windowSamples");
            if(raw.length()>15)throw new JSONException("Too many window samples");
            ArrayList<Sample> samples=new ArrayList<>();
            for(int i=0;i<raw.length();i++)samples.add(Sample.parse(raw.getJSONObject(i)));
            return new Report(duration,o.getBoolean("bleAvailable"),o.getBoolean("wifiAvailable"),
                    decode(o.getJSONObject("ble")),decode(o.getJSONObject("wifi")),o.getLong("bleSecondsSinceFresh"),o.getLong("wifiSecondsSinceFresh"),samples);
        }
    }
    private final File dir;
    PrivacyMonitorReports(File files){dir=new File(files,"nearby-awareness-reports");}
    File[] list(){
        File[] reports=dir.listFiles((d,name)->name.matches("[0-9a-f-]{36}\\.json"));
        if(reports==null)return new File[0];
        Arrays.sort(reports,Comparator.comparingLong(File::lastModified).reversed());
        return reports;
    }
    void save(Report report)throws IOException,JSONException{
        if(list().length>=MAX_REPORTS)throw new IOException("Delete a saved report before saving more.");
        if(!dir.isDirectory()&&!dir.mkdirs())throw new IOException("Reports folder unavailable");
        File tmp=new File(dir,UUID.randomUUID()+".tmp");
        File dest=new File(dir,UUID.randomUUID()+".json");
        try{
            byte[] bytes=report.json().toString(2).getBytes(StandardCharsets.UTF_8);
            try(FileOutputStream out=new FileOutputStream(tmp)){
                out.write(bytes);out.getFD().sync();
            }
            if(!tmp.renameTo(dest))throw new IOException("Could not save report");
        }finally{if(tmp.exists())tmp.delete();}
    }
    Report read(File report)throws IOException,JSONException{
        if(!report.getParentFile().equals(dir)||!report.getName().matches("[0-9a-f-]{36}\\.json")
                ||report.length()>8192)throw new IOException("Invalid report");
        return Report.parse(new JSONObject(new String(Files.readAllBytes(report.toPath()),StandardCharsets.UTF_8)));
    }
    String label(File report){return DateFormat.getDateTimeInstance().format(new Date(report.lastModified()));}
    record Deletion(int deleted,int unconfirmed) {}
    Deletion deleteAll(File[] confirmed){
        int deleted=0,unconfirmed=0;
        for(File report:confirmed){if(delete(report))deleted++;else unconfirmed++;}
        return new Deletion(deleted,unconfirmed);
    }
    boolean delete(File report){
        return report.getParentFile().equals(dir)&&report.getName().matches("[0-9a-f-]{36}\\.json")&&report.delete();
    }
}
