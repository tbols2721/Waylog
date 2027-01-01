package app.waylog.tracker;

import android.content.ContentValues;
import android.database.sqlite.SQLiteDatabase;
import android.util.JsonReader;
import android.util.JsonToken;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.IOException;
import java.io.Reader;
import java.time.OffsetDateTime;

/** Read one Timeline record or semantic segment at a time, never invent intermediate GPS fixes. */
final class TimelineImport {
    private final Exchange.Inserter inserter;
    private static final int MAX_ROWS=250_000;
    private final int maxRows;
    private long valid,added,segments,attempts;
    private TimelineImport(Exchange.Inserter inserter,int maxRows) { this.inserter = inserter; this.maxRows=maxRows; }
    static long merge(TrackStore store,Reader input) throws Exception {
        return merge(store,input,TimelineJsonBudget.MAX_CHARS,TimelineJsonBudget.TOKEN_LIMIT,MAX_ROWS);
    }
    static long merge(TrackStore store,Reader input,long maxChars,int maxToken)throws Exception {
        return merge(store,input,maxChars,maxToken,MAX_ROWS);
    }
    static long merge(TrackStore store,Reader input,long maxChars,int maxToken,int maxRows)throws Exception {
        if(maxRows<1)throw TimelineJsonBudget.limit();
        JsonReader r=new JsonReader(new TimelineJsonBudget(input,maxChars,maxToken));
        SQLiteDatabase db=store.getWritableDatabase();
        db.beginTransactionNonExclusive();
        try (Exchange.Inserter inserter = new Exchange.Inserter(db)) {
            TimelineImport importer = new TimelineImport(inserter,maxRows);
            if (r.peek()==JsonToken.BEGIN_ARRAY) importer.array(r);
            else {
                r.beginObject();
                while (r.hasNext()) {
                    String name=r.nextName();
                    if (importer.valid==0 && (name.equals("semanticSegments")||name.equals("locations")||
                            name.equals("timelineObjects")||name.equals("rawSignals"))) importer.array(r);
                    else r.skipValue();
                }
                r.endObject();
            }
            if (r.peek()!=JsonToken.END_DOCUMENT || importer.valid==0) throw new IOException();
            db.setTransactionSuccessful();
            return importer.added;
        } finally {db.endTransaction();}
    }
    private void array(JsonReader r) throws Exception {
        r.beginArray();
        while(r.hasNext()) {
            if(++segments>maxRows)throw TimelineJsonBudget.limit();
            Object value=value(r,0,new SegmentBudget());
            if (value instanceof JSONObject) segment((JSONObject)value);
        }
        r.endArray();
    }
    private static final class SegmentBudget {
        int nodes,chars;
        void node()throws IOException{if(++nodes>64_000)throw TimelineJsonBudget.limit();}
        void text(int size)throws IOException{if((chars+=size)>2*1024*1024)throw TimelineJsonBudget.limit();}
    }
    private static boolean used(String key){
        return switch(key){
            case "placeVisit","activitySegment","position","latitudeE7","latE7","longitudeE7","lngE7",
                 "timestamp","timestampMs","time","duration","startTime","endTime","startTimestamp",
                 "startTimestampMs","endTimestamp","endTimestampMs","timelinePath","simplifiedRawPath",
                 "points","durationMinutesOffsetFromStartTime","point","visit","topCandidate","location",
                 "placeLocation","activity","start","end","startLocation","endLocation","latLng" -> true;
            default -> false;
        };
    }
    private static Object value(JsonReader r,int depth,SegmentBudget budget) throws Exception {
        budget.node();
        if (depth>32) throw new IOException();
        return switch (r.peek()) {
            case BEGIN_OBJECT -> {
                JSONObject item=new JSONObject();
                r.beginObject();
                while (r.hasNext()) {
                    String key=r.nextName();
                    if(!used(key)){r.skipValue();continue;}
                    budget.text(key.length());item.put(key,value(r,depth+1,budget));
                }
                r.endObject();yield item;
            }
            case BEGIN_ARRAY -> {
                JSONArray items=new JSONArray();
                r.beginArray();
                while(r.hasNext()) items.put(value(r,depth+1,budget));
                r.endArray();yield items;
            }
            case STRING,NUMBER -> {String text=r.nextString();budget.text(text.length());yield text;}
            default -> {r.skipValue(); yield JSONObject.NULL;}
        };
    }
    private static long when(JSONObject o,String... keys) {
        if (o!=null) for(String key:keys) {
            String v=o.optString(key,"");
            if(v.isEmpty()) continue;
            try { return Long.parseLong(v); } catch(NumberFormatException ignored){}
            try { return OffsetDateTime.parse(v).toInstant().toEpochMilli(); } catch(RuntimeException ignored){}
        }
        return 0;
    }
    private void segment(JSONObject raw) throws IOException {
        JSONObject r=raw.optJSONObject("placeVisit");
        if (r==null) r=raw.optJSONObject("activitySegment");
        if (r==null) r=raw;
        JSONObject pos=r.optJSONObject("position");
        if(pos!=null || r.has("latitudeE7")) {
            long stamp=when(pos,"timestamp","timestampMs","time");
            record(pos==null?r:pos,stamp>0?stamp:when(r,"timestamp","timestampMs","time"),1);
            return;
        }
        JSONObject duration=r.optJSONObject("duration");
        long start=when(r,"startTime"),end=when(r,"endTime");
        if(start==0) start=when(duration,"startTimestamp","startTimestampMs");
        if(end==0) end=when(duration,"endTimestamp","endTimestampMs");
        long before=valid;
        JSONArray path=r.optJSONArray("timelinePath");
        if(path==null && r.optJSONObject("simplifiedRawPath")!=null)
            path=r.optJSONObject("simplifiedRawPath").optJSONArray("points");
        if(path!=null) for(int i=0;i<path.length();i++) {
            JSONObject p=path.optJSONObject(i);
            if(p==null) continue;
            long time=when(p,"time","timestamp","timestampMs");
            if(time==0 && start>0 && p.has("durationMinutesOffsetFromStartTime"))
                time=start+Math.round(p.optDouble("durationMinutesOffsetFromStartTime",0)*60000);
            record(p.has("point")?p.opt("point"):p,time,start>0?start:1);
        }
        if (valid!=before) return;
        JSONObject visit=r.optJSONObject("visit");
        JSONObject top=visit==null?null:visit.optJSONObject("topCandidate");
        Object place=top==null?r.opt("location"):top.opt("placeLocation");
        JSONObject act=r.optJSONObject("activity");
        record(place!=null?place:act!=null?act.opt("start"):r.opt("startLocation"),start,start);
        record(place!=null?place:act!=null?act.opt("end"):r.opt("endLocation"),end,start);
    }
    private void record(Object raw,long time,long session) throws IOException {
        if(++attempts>maxRows)throw TimelineJsonBudget.limit();
        if (time<=0 || time>253402300799999L || raw==null) return;
        double lat,lon;
        if(raw instanceof JSONObject obj && obj.has("latLng")) raw=obj.opt("latLng");
        if(raw instanceof JSONObject p) {
            lat=p.optDouble("latitudeE7",p.optDouble("latE7"))/1e7;
            lon=p.optDouble("longitudeE7",p.optDouble("lngE7"))/1e7;
            if(lat>180) lat-=429.4967296;
            if(lon>180) lon-=429.4967296;
        } else {
            String[] pair=raw.toString().replace("geo:","").replace("°","").split(",");
            if(pair.length<2)return;
            try {lat=Double.parseDouble(pair[0].trim());lon=Double.parseDouble(pair[1].trim());}
            catch(NumberFormatException invalid){return;}
        }
        if(!(Math.abs(lat)<=90) || !(Math.abs(lon)<=180)) return;
        ContentValues v=new ContentValues();
        v.put("latitude",lat);v.put("longitude",lon);v.put("session",session);
        v.put("time_ms",time);v.put("interval_s",60);v.put("offset_seconds",0);
        valid++;
        if (inserter.insert(v)) added++;
    }
}
