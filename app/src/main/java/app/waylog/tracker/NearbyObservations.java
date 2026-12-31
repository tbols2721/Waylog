package app.waylog.tracker;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** Ephemeral anonymous aggregate observations; no radio, location, or storage APIs. */
final class NearbyObservations {
    static final long SESSION_MS=120_000, CONTINUOUS_MS=900_000, WINDOW_MS=20_000, TTL_MS=45_000, MIN_REPEAT_MS=10_000;
    static final int MAX_IDENTITIES=256;
    enum Source { BLE, WIFI }

    record Counts(int recent,int repeated,int peak,int peakRepeated,boolean capped) {}
    private static final class Entry {
        long first,last;
        boolean repeated;
        Entry(long timestamp){first=last=timestamp;}
    }
    private static final class Bucket {
        final Map<Long,Entry> entries=new HashMap<>();
        int peak,peakRepeated;
        boolean capped;
    }
    private static final java.util.regex.Pattern ADDRESS=java.util.regex.Pattern.compile("(?i)([0-9a-f]{2}:){5}[0-9a-f]{2}");
    private final long start,duration;
    private final byte[] secret=new byte[32];
    private Mac mac;
    private final Bucket ble=new Bucket(), wifi=new Bucket();
    private boolean closed;

    NearbyObservations(long start){this(start,SESSION_MS);}
    NearbyObservations(long start,long duration) {
        if(duration!=SESSION_MS&&duration!=CONTINUOUS_MS)throw new IllegalArgumentException("Unsupported duration");
        this.start=start;this.duration=duration;
        new SecureRandom().nextBytes(secret);
        try {
            mac=Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret,"HmacSHA256"));
        }catch(java.security.GeneralSecurityException impossible){
            Arrays.fill(secret,(byte)0);
            throw new IllegalStateException("Session key unavailable");
        }
    }
    boolean active(long now){return !closed && now>=start && now-start<duration;}
    long elapsed(long now){return Math.max(0,Math.min(duration,now-start));}
    private Bucket bucket(Source source){return source==Source.BLE?ble:wifi;}

    // Address is used transiently. A session-specific key separates the two sources.
    // Only a keyed token is held briefly; neither tokens nor addresses are reported.
    private long token(Source source,String address){
        mac.update((byte)source.ordinal());
        byte[] encoded=address.toUpperCase(Locale.ROOT).getBytes(StandardCharsets.US_ASCII);
        byte[] digest;
        try {digest=mac.doFinal(encoded);} finally {Arrays.fill(encoded,(byte)0);}
        try{return ByteBuffer.wrap(digest).getLong();}
        finally{Arrays.fill(digest,(byte)0);}
    }
    private static void expire(Bucket b,long now){
        b.entries.values().removeIf(e->now-e.last>TTL_MS);
    }
    boolean observe(Source source,String address,long timestamp,long now) {
        if(!active(now)||address==null||!ADDRESS.matcher(address).matches()
                ||timestamp<start||timestamp>now||now-timestamp>TTL_MS)return false;
        Bucket b=bucket(source);
        expire(b,now);
        long key=token(source,address);
        Entry e=b.entries.get(key);
        if(e==null){
            if(b.entries.size()>=MAX_IDENTITIES){b.capped=true;return false;}
            e=new Entry(timestamp);b.entries.put(key,e);
        }else{
            if(timestamp<=e.last)return false; // cached/reordered callbacks are not new sightings
            e.last=timestamp;
            if(timestamp-e.first>=MIN_REPEAT_MS
                    &&(timestamp-start)/WINDOW_MS>(e.first-start)/WINDOW_MS)e.repeated=true;
        }
        updatePeaks(b);
        return true;
    }
    private static int repeated(Bucket b) {
        int n=0;for(Entry e:b.entries.values())if(e.repeated)n++;
        return n;
    }
    private static void updatePeaks(Bucket b){
        b.peak=Math.max(b.peak,b.entries.size());
        b.peakRepeated=Math.max(b.peakRepeated,repeated(b));
    }
    Counts counts(Source source,long now){
        if(closed)return new Counts(0,0,0,0,false);
        Bucket b=bucket(source);expire(b,now);
        return new Counts(b.entries.size(),repeated(b),b.peak,b.peakRepeated,b.capped);
    }
    void clear(){
        closed=true;
        ble.entries.clear();wifi.entries.clear();
        ble.peak=ble.peakRepeated=wifi.peak=wifi.peakRepeated=0;ble.capped=wifi.capped=false;
        Arrays.fill(secret,(byte)0);mac=null;
    }
}
