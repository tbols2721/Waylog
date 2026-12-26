package app.waylog.tracker;

import android.content.SharedPreferences;
import android.util.JsonReader;
import android.util.JsonToken;
import android.util.JsonWriter;
import java.io.*;
import java.util.*;

/** Export only portable user content. Credentials, app lock, schedules and device flags never travel. */
final class HistoryArchive {
    final String chain;
    int sequence;
    final List<String> removed=new ArrayList<>();
    final long after, through;
    final Map<String,String> metadata=new TreeMap<>();

    HistoryArchive(SharedPreferences p,String chain,long after,long through) {
        this.chain=chain;
        this.after=after;
        this.through=through;
        for (Map.Entry<String,?> entry:p.getAll().entrySet())
            if (portable(entry.getKey()) && entry.getValue() instanceof String)
                metadata.put(entry.getKey(),(String)entry.getValue());
    }
    // Record only changed metadata. The local manifest contains fingerprints, never the photos themselves.
    String changes(String manifest,int sequence) throws Exception {
        this.sequence=sequence;
        org.json.JSONObject old=new org.json.JSONObject(manifest);
        org.json.JSONObject next=new org.json.JSONObject();
        for (String k:new ArrayList<>(metadata.keySet())) {
            String fingerprint=DailyExport.digest(new ByteArrayInputStream(metadata.get(k).getBytes(java.nio.charset.StandardCharsets.UTF_8)));
            next.put(k,fingerprint);
            if (fingerprint.equals(old.optString(k))) metadata.remove(k);
            old.remove(k);
        }
        for(Iterator<String> keys=old.keys();keys.hasNext();) removed.add(keys.next());
        return next.toString();
    }
    static boolean portable(String k) {
        return k.equals("places") || k.startsWith("trip.") || k.startsWith("journal.") ||
                k.startsWith("split.") || k.startsWith("join.");
    }
    void write(JsonWriter out) throws IOException {
        out.name("archive").beginObject().name("chain").value(chain)
                .name("after").value(after).name("through").value(through).name("sequence").value(sequence)
                .name("removed").beginArray();
        for(String k:removed) out.value(k);
        out.endArray().name("metadata").beginObject();
        for (Map.Entry<String,String> e:metadata.entrySet()) out.name(e.getKey()).value(e.getValue());
        out.endObject().endObject();
    }
    static final class Recovery {
        private final SharedPreferences prefs;
        private String chain;
        private long after,through;
        private int sequence;
        private final List<String> deleted=new ArrayList<>();
        private final Map<String,String> values=new HashMap<>();
        Recovery(SharedPreferences prefs) { this.prefs=prefs; }
        void read(JsonReader r) throws IOException {
            if (chain!=null) throw new IOException("Repeated archive");
            r.beginObject();
            while (r.hasNext()) switch (r.nextName()) {
                case "chain" -> chain=r.nextString();
                case "after" -> after=r.nextLong();
                case "through" -> through=r.nextLong();
                case "sequence" -> sequence=r.nextInt();
                case "removed" -> {
                    r.beginArray();
                    while(r.hasNext()) {
                        String k=r.nextString();
                        if (!portable(k)) throw new IOException();
                        deleted.add(k);
                    }
                    r.endArray();
                }
                case "metadata" -> {
                    r.beginObject();
                    while (r.hasNext()) {
                        String k=r.nextName();
                        if (!portable(k)) throw new IOException("Unsupported field");
                        String value=r.nextString();
                        if (k.equals("places")) Prefs.parsePlaces(value);
                        values.put(k,value);
                    }
                    r.endObject();
                }
                default -> r.skipValue();
            }
            r.endObject();
            if (chain==null || !chain.matches("[a-f0-9-]{36}") || after<0 || through<after) throw new IOException();
        }
        void check() throws IOException {
            if (chain!=null && (after>prefs.getLong("restored."+chain,0) ||
                    sequence>prefs.getInt("sequence."+chain,-1)+1)) throw new MissingBase();
        }
        void finish() throws IOException {
            if (chain==null) return;
            long last=prefs.getLong("restored."+chain,0);
            if (last>through || prefs.getInt("sequence."+chain,-1)>sequence) return;
            SharedPreferences.Editor edit=prefs.edit().putInt("sequence."+chain,sequence);
            for (String k:deleted) if(!k.equals("places")) edit.remove(k);
            for (Map.Entry<String,String> e:values.entrySet()) {
                if (e.getKey().equals("places")) {
                    ArrayList<Journey.Place> all=Prefs.parsePlaces(prefs.getString("places","[]"));
                    for (Journey.Place place:Prefs.parsePlaces(e.getValue())) {
                        boolean exists=false;
                        for (Journey.Place old:all) if (old.name.equals(place.name) && old.lat==place.lat && old.lon==place.lon &&
                                old.radius==place.radius && old.hidden==place.hidden && old.block==place.block) exists=true;
                        if (!exists) all.add(place);
                    }
                    edit.putString("places",Prefs.placeJson(all));
                } else edit.putString(e.getKey(),e.getValue());
            }
            if (!edit.putLong("restored."+chain,through).commit()) throw new IOException();
        }
    }
    static final class MissingBase extends IOException {}

    /** Authenticate the complete stream and check point count without changing the database. */
    static long verify(Reader stream) throws IOException {
        JsonReader r=new JsonReader(stream);
        int version=-1;
        long total=-1,expected=-1;
        r.beginObject();
        while (r.hasNext()) switch (r.nextName()) {
            case "schemaVersion" -> version=r.nextInt();
            case "pointCount" -> expected=r.nextLong();
            case "points" -> {
                total=0;
                r.beginArray();
                while (r.hasNext()) { Exchange.readPoint(r);total++; }
                r.endArray();
            }
            default -> r.skipValue();
        }
        r.endObject();
        if (r.peek()!=JsonToken.END_DOCUMENT || version!=1 || total<0 || expected!=total) throw new IOException();
        return total;
    }
}
