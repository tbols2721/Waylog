package app.waylog.tracker;

import android.content.Context;
import android.content.SharedPreferences;
import android.location.Location;
import android.database.sqlite.SQLiteDatabase;
import android.util.Xml;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.xmlpull.v1.XmlPullParser;
import java.io.*;
import java.net.URL;
import java.net.HttpURLConnection;
import android.util.Base64;
import java.util.Collections;
import java.util.function.BooleanSupplier;
import java.time.LocalDate;
import java.time.ZoneId;

import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class ExchangeTest {
    private static final String FILE = "exchange-test.db";
    private static final long START = 1_800_000_000_000L;
    private final TimeRange all = TimeRange.preset(TimeRange.Kind.ALL);
    private final Journey.Place home = new Journey.Place("Private", 41.882, -87, 30, true);
    private Context context;
    private TrackStore store;
    private SharedPreferences tags;

    @Before public void setup() {
        context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        context.deleteDatabase(FILE);
        store = new TrackStore(context, FILE);
        tags = context.getSharedPreferences("test-tags", Context.MODE_PRIVATE);
    }
    @After public void cleanup() {
        store.close();
        context.deleteDatabase(FILE);
        tags.edit().clear().commit();
    }
    private void save(int seconds, double latitude) {
        Location loc = new Location("gps");
        loc.setTime(START + seconds*1000L);
        loc.setLatitude(latitude);
        loc.setLongitude(-87);
        store.save(4, loc, 60);
    }
    private String export(Exchange.Format format, int expected) throws IOException {
        StringWriter doc = new StringWriter();
        assertEquals(expected, Exchange.write(store, all, doc, format, Collections.singletonList(home), tags));
        assertFalse(doc.toString().contains("41.882"));
        return doc.toString();
    }

    @Test public void homeIsLocalAndUsesExplicitRecordingPrivacy() throws Exception {
        Journey.Place ordinary=new Journey.Place("Existing",1,2,100,false);
        tags.edit().putString("places",Prefs.placeJson(java.util.List.of(ordinary))).commit();
        Journey.Place home=new Journey.Place("Home",41.882,-87,100,true,false,"123 Synthetic Test Street");
        assertTrue(Prefs.saveHome(tags,home));
        assertEquals("123 Synthetic Test Street",Prefs.home(tags).address);
        assertEquals(2,Prefs.places(tags).size());
        assertFalse(Sampling.blocked(home.lat,home.lon,Prefs.places(tags)));
        assertFalse(Prefs.placeJson(Prefs.places(tags)).contains("Home"));
        HistoryArchive backup=new HistoryArchive(tags,java.util.UUID.randomUUID().toString(),0,0);
        assertEquals(java.util.Set.of("places"),backup.metadata.keySet());
        assertFalse(backup.metadata.get("places").contains("Synthetic Test Street"));
        assertFalse(backup.metadata.get("places").contains("41.882"));
        assertFalse(HistoryArchive.portable(Prefs.HOME));
        save(0,41.882); save(60,41.890);
        for (Exchange.Format format:java.util.List.of(Exchange.Format.JSON,Exchange.Format.CSV,Exchange.Format.GPX,Exchange.Format.GEOJSON)) {
            StringWriter out=new StringWriter();
            assertEquals(1,Exchange.write(store,all,out,format,Prefs.places(tags),tags));
            assertFalse(out.toString().contains("Synthetic Test Street"));
            assertFalse(out.toString().contains("41.882"));
        }
        Journey.Place blocked=new Journey.Place("Home",41.882,-87,100,true,true,"Edited synthetic address");
        assertTrue(Prefs.saveHome(tags,blocked));
        assertEquals("Edited synthetic address",Prefs.home(tags).address);
        assertTrue(Sampling.blocked(home.lat,home.lon,Prefs.places(tags)));
        assertTrue(Prefs.saveHome(tags,null));
        assertNull(Prefs.home(tags));
        assertEquals(1,Prefs.places(tags).size());
        assertEquals("Existing",Prefs.places(tags).get(0).name);
    }

    @Test public void boundedReadsRespectTiesLateImportsAndPrivateGaps() throws Exception {
        SQLiteDatabase db = store.getWritableDatabase();
        // The first row inserted belongs at the end. Two other fixes share a
        // timestamp across the 4096-row page boundary. Hide the first of them.
        save(5000, 41.891);
        db.beginTransaction();
        try (android.database.sqlite.SQLiteStatement stmt = db.compileStatement(
                "INSERT INTO fixes (session,time_ms,latitude,longitude,offset_seconds,interval_s) " +
                "VALUES(4,?,?,-87,0,60)")) {
            for (int i = 0; i < 4097; i++) {
                stmt.bindLong(1, START + Math.min(i, 4095) * 1000L);
                stmt.bindDouble(2, i == 4095 ? home.lat : 41.880);
                stmt.executeInsert();
            }
            db.setTransactionSuccessful();
        } finally { db.endTransaction(); }

        try (TrackStore.Rows rows = store.exportRows(all, null)) {
            save(4100, 41.890);
            for (int pass = 0; pass < 2; pass++) {
                int count = 0;
                while (rows.next()) {
                    assertEquals(count == 4097 ? 1 : count + 2, rows.current().getLong(0));
                    count++;
                }
                assertEquals(4098, count);
                rows.rewind();
            }
        }
        Track loaded = store.load(all, null);
        assertEquals(4099, loaded.count);
        assertEquals(1, loaded.last().id);
        String json = export(Exchange.Format.JSON, 4098);
        JSONArray rows = new JSONObject(json).getJSONArray("points");
        assertEquals(4098, rows.getJSONObject(4095).getLong("id"));
        assertTrue(rows.getJSONObject(4095).getBoolean("breakBefore"));
        tags.edit().putInt("trim", 20).commit();
        export(Exchange.Format.JSON, 1);
        android.os.CancellationSignal cancel = new android.os.CancellationSignal();
        cancel.cancel();
        assertThrows(android.os.OperationCanceledException.class, () -> store.load(all, cancel));
    }

    @Test public void summaryMatchesSeparateRoutesAcrossBreaksAndWindowStarts() {
        save(0, 41.880);
        save(60, 41.882);
        save(120, 41.885);
        save(310, 41.886);
        Location end = new Location("gps");
        end.setLatitude(41.89);
        end.setLongitude(-87);
        end.setTime(START + 320000);
        store.save(4, end, 5, true);
        end.setTime(START + 325000);
        store.save(5, end, 5);
        long[] starts = {START + 60000, START, START + 90000, START + 326000};
        TrackStore.Summary totals = store.summarize(all, null, starts);
        for (int i = 0; i < starts.length; i++) {
            Track t = store.load(TimeRange.custom(starts[i], TimeRange.OPEN_END), null);
            assertEquals(t.distance, totals.meters[i], 0.00001);
            assertEquals(t.duration, totals.duration[i]);
        }
        TrackStore.Summary health = store.summarize(all, null);
        assertEquals(1, health.breaks);
        assertEquals(1, health.gaps);
        assertEquals(190000, health.longest);
        assertEquals(START + 120000, health.gapStart);
    }

    @Test public void privatePointsNeverAppearOrBridgeSegments() throws Exception {
        save(0, 41.880);
        save(60, 41.882);
        save(120, 41.885);
        String doc = export(Exchange.Format.JSON, 2);
        JSONObject second = new JSONObject(doc).getJSONArray("points").getJSONObject(1);
        assertTrue(second.getBoolean("segmentStart"));
        assertTrue(second.getBoolean("breakBefore"));
        assertEquals(60, second.getInt("intervalSeconds"));
        assertEquals(3, export(Exchange.Format.CSV, 2).split("\r\n").length);
        JSONArray features = new JSONObject(export(Exchange.Format.GEOJSON, 2)).getJSONArray("features");
        assertEquals(-87, features.getJSONObject(0).getJSONObject("geometry").getJSONArray("coordinates").getDouble(0), 0);
        assertEquals(2, features.length());
        String gpx = export(Exchange.Format.GPX, 2);
        XmlPullParser parser = Xml.newPullParser();
        parser.setInput(new StringReader(gpx));
        int segments = 0;
        while (parser.next()!=XmlPullParser.END_DOCUMENT)
            if (parser.getEventType()==XmlPullParser.START_TAG && "trkseg".equals(parser.getName())) segments++;
        assertEquals(2, segments);
        export(Exchange.Format.MILEAGE, 0);
        store.delete(all);
        assertEquals(2, Exchange.merge(store, new StringReader(doc)));
        assertEquals(0, Exchange.merge(store, new StringReader(doc)));
        assertEquals(0, store.load(all, null).duration);
    }

    @Test public void reportsUseTripPurpose() throws Exception {
        save(0, 41.88);
        save(60, 41.89);
        tags.edit().putString("trip.4."+START, "Business").commit();
        String estimated=export(Exchange.Format.MILEAGE, 1);
        assertTrue(estimated.startsWith("start_utc,end_utc,activity,purpose,miles,kilometers,duration_seconds"));
        assertTrue(estimated.contains(",Unknown,Business,"));
        tags.edit().putString("journal.trip.4."+START+".mode","Driving").commit();
        assertTrue(export(Exchange.Format.MILEAGE, 1).contains(",Driving,Business,"));
    }

    @Test public void invalidFilesRollBackAllInserts() throws Exception {
        save(0, 41.8);
        save(60, 41.9);
        JSONObject data = new JSONObject(export(Exchange.Format.JSON, 2));
        store.delete(all);
        data.put("pointCount", 3);
        assertThrows(IOException.class, () -> Exchange.merge(store, new StringReader(data.toString())));
        assertEquals(0, store.load(all, null).count);
        data.put("pointCount", 2);
        data.getJSONArray("points").getJSONObject(1).put("latitude", 91);
        assertThrows(IOException.class, () -> Exchange.merge(store, new StringReader(data.toString())));
        assertEquals(0, store.load(all, null).count);
    }

    @Test public void backupProtectsFullHistoryAndRejectsCorruption() throws Exception {
        for (int i=0; i<250; i++) save(i, 41.882);
        String password = "demo passphrase for this test";
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (Writer writer = Vault.encrypt(out, password)) { store.export(all, writer); }
        byte[] bytes = out.toByteArray();
        assertTrue(bytes.length>65536);
        assertFalse(out.toString("ISO-8859-1").contains("41.882"));
        store.delete(all);
        assertThrows(IOException.class, () -> restore(bytes, "wrong passphrase"));
        assertEquals(250, restore(bytes, password));
        store.delete(all);
        bytes[bytes.length-1] ^= 1;
        assertThrows(IOException.class, () -> restore(bytes, password));
        assertEquals(0, store.load(all, null).count);
    }
    private long restore(byte[] bytes, String password) throws Exception {
        try (Reader r = Vault.decrypt(new ByteArrayInputStream(bytes), password)) {
            return Exchange.merge(store, r);
        }
    }

    @Test public void androidKeystoreRoundTrip() throws Exception {
        String purpose = "exchange-test-secret";
        String plain = "synthetic credential for testing";
        String sealed = Vault.seal(purpose, plain);
        assertFalse(sealed.contains(plain));
        Prefs.prefs(context).edit().putString(purpose, sealed).commit();
        try { assertEquals(plain, Vault.open(context, purpose)); }
        finally { Prefs.prefs(context).edit().remove(purpose).commit(); }
    }

    @Test public void upgradeRetainsOriginalCadenceAndFixes() {
        try (SQLiteDatabase db = context.openOrCreateDatabase(FILE, 0, null)) {
            db.execSQL("CREATE TABLE fixes(id INTEGER PRIMARY KEY,session INTEGER,time_ms INTEGER,latitude REAL,longitude REAL,"+
                    "accuracy_m REAL,altitude_m REAL,speed_mps REAL,bearing_deg REAL,offset_seconds INTEGER)");
            db.execSQL("INSERT INTO fixes VALUES(1,4,1000,42,-87,3,NULL,NULL,NULL,0)");
            db.setVersion(1);
        }
        Track t = store.load(all, null);
        assertEquals(1, t.count);
        assertEquals(5, t.last().interval);
        assertFalse(t.last().breakBefore);
    }

    @Test public void dailyUploadRetriesLostReplySkipsPrivateAndEmptyDaysAndWaitsForMidnight() throws Exception {
        ZoneId zone = ZoneId.of("America/Chicago");
        LocalDate day = LocalDate.of(2026, 3, 8); // 23-hour day
        long start = day.atStartOfDay(zone).toInstant().toEpochMilli();
        tags.edit().putString("folder", "abc").putLong("repoId", 7).putString("next", day.toString()).commit();
        for (int hour : new int[]{-1, 0, 1, 22, 23, 96}) {
            Location loc = new Location("gps");
            loc.setLatitude(hour == 1 || hour == 23 ? 41.882 : 41.9);
            loc.setLongitude(-87);
            loc.setTime(start + hour*3600000L);
            store.save(4, loc, 5);
        }
        class Server implements DailyExport.Destination {
            String saved;
            int attempts;
            @Override public boolean alreadySaved(String path, long id, String digest) {
                assertEquals("waylog/abc/2026-03-08.wlg", path);
                return digest.equals(saved);
            }
            @Override public void upload(File file, String path, long id, BooleanSupplier active) throws Exception {
                assertEquals(7, id);
                assertEquals("waylog/abc/2026-03-08.wlg", path);
                assertTrue(active.getAsBoolean());
                String json = new String(java.nio.file.Files.readAllBytes(file.toPath()), "UTF-8");
                assertFalse(json.contains("41.882"));
                assertFalse(json.contains("latitude"));
                try (BufferedReader r=new BufferedReader(DailyCipher.reader(new FileInputStream(file),"test passphrase"))) {
                    json=r.readLine();
                }
                assertFalse(json.contains("41.882"));
                assertEquals(2, new JSONObject(json).getInt("pointCount"));
                try (InputStream in = new FileInputStream(file)) { saved = DailyExport.digest(in); }
                attempts++;
                throw new IOException("Connection dropped after commit");
            }
            void runUntil(LocalDate today, boolean active) throws Exception {
                DailyExport.send(store, tags, context.getCacheDir(), () -> Collections.singletonList(home),
                        today, zone, this, () -> active,"test passphrase");
            }
        }
        Server server = new Server();
        server.runUntil(day, true);
        server.runUntil(day.plusDays(4), false);
        assertEquals(0, server.attempts);
        assertThrows(IOException.class, () -> server.runUntil(day.plusDays(4), true));
        assertEquals(day.toString(), tags.getString("next", ""));
        assertNotNull(tags.getString("pending", null));
        server.runUntil(day.plusDays(4), true);
        assertEquals(1, server.attempts);
        assertEquals(day.plusDays(4).toString(), tags.getString("next", ""));
        assertFalse(tags.contains("pending"));
    }
    @Test public void githubSendsOnlyVerifiedPrivateFilesAndDoesNotFollowRedirects() throws Exception {
        class Server extends HttpURLConnection {
            final ByteArrayOutputStream sent = new ByteArrayOutputStream();
            final boolean privateRepo;
            Server(URL url, boolean privateRepo) { super(url); this.privateRepo = privateRepo; }
            public void connect() {}
            public void disconnect() {}
            public boolean usingProxy() { return false; }
            public int getResponseCode() {
                assertFalse(getInstanceFollowRedirects());
                assertEquals("https", getURL().getProtocol());
                assertEquals("api.github.com", getURL().getHost());
                if (getRequestMethod().equals("PUT")) {
                    assertEquals("/repos/test/private/contents/waylog/abc/2026-12-01.wlg", getURL().getPath());
                    assertEquals(sent.size(), fixedContentLengthLong);
                    return 201;
                }
                return 200;
            }
            public OutputStream getOutputStream() { return sent; }
            public InputStream getInputStream() throws IOException {
                String reply = "{\"full_name\":\"test/private\",\"id\":42,\"visibility\":\"private\",\"private\":"+privateRepo+"}";
                return new ByteArrayInputStream(reply.getBytes("UTF-8"));
            }
        }
        java.util.List<Server> calls = new java.util.ArrayList<>();
        String path = "waylog/abc/2026-12-01.wlg";
        File file = File.createTempFile("test", ".json", context.getCacheDir());
        try {
            byte[] payload = new byte[90001];
            new java.util.Random(43).nextBytes(payload);
            try (FileOutputStream out = new FileOutputStream(file)) { out.write(payload); }
            GithubExport github = new GithubExport("test/private", "synthetic_test_credential", url -> {
                Server s = new Server(url, calls.isEmpty());
                calls.add(s);
                return s;
            });
            github.upload(file, path, 42, () -> true);
            assertEquals(2, calls.size());
            JSONObject body = new JSONObject(calls.get(1).sent.toString("UTF-8"));
            assertArrayEquals(payload, Base64.decode(body.getString("content"), Base64.DEFAULT));
            assertThrows(GithubExport.Rejected.class, () -> github.upload(file, path, 42, () -> true));
            assertEquals(3, calls.size());
            assertEquals(0, calls.get(2).sent.size());
        } finally { file.delete(); }
    }

    @Test public void batteryRankingIgnoresUnlearnedSettings() {
        SharedPreferences data = context.getSharedPreferences("battery-test", Context.MODE_PRIVATE);
        data.edit().clear().putLong("time5", 3600000).putInt("drop5", 6)
                .putLong("time1", 60000).putInt("drop1", 3).commit();
        PowerLog log = new PowerLog(context, data);
        assertEquals(0, log.fastest());
        data.edit().putLong("time60", 3600000).putInt("drop60", 4).commit();
        assertEquals(5, log.fastest());
        data.edit().putLong("time1", 1800000).putInt("drop1", 4).commit();
        assertEquals(1, log.fastest());
        log.clear();
        assertEquals(0, log.fastest());
    }
    @Test public void incrementalRecoveryRequiresItsBaseAndRestoresOnlyPortableData() throws Exception {
        String chain=java.util.UUID.randomUUID().toString();
        tags.edit().putString("githubToken","should-never-export").putString("journal.example","test note").commit();
        save(0,41.8);
        long base=store.lastId();
        StringWriter full=new StringWriter();
        HistoryArchive archive=new HistoryArchive(tags,chain,0,base);
        String manifest=archive.changes("{}",0);
        assertEquals(1,Exchange.write(store,all,full,Exchange.Format.JSON,Collections.emptyList(),null,archive));
        assertFalse(full.toString().contains("should-never-export"));
        assertEquals(1,HistoryArchive.verify(new StringReader(full.toString())));
        save(5,41.9);
        StringWriter delta=new StringWriter();
        HistoryArchive changes=new HistoryArchive(tags,chain,base,store.lastId());
        changes.changes(manifest,1);
        assertEquals(1,Exchange.write(store,all,delta,Exchange.Format.JSON,Collections.emptyList(),null,changes));
        assertFalse(delta.toString().contains("test note"));
        store.delete(all);
        tags.edit().clear().commit();
        assertThrows(HistoryArchive.MissingBase.class,()->Exchange.merge(store,new StringReader(delta.toString()),new HistoryArchive.Recovery(tags)));
        assertEquals(0,store.load(all,null).count);
        assertEquals(1,Exchange.merge(store,new StringReader(full.toString()),new HistoryArchive.Recovery(tags)));
        assertEquals("test note",tags.getString("journal.example",""));
        assertEquals(1,Exchange.merge(store,new StringReader(delta.toString()),new HistoryArchive.Recovery(tags)));
        assertEquals(2,store.load(all,null).count);
        assertEquals(0,Exchange.merge(store,new StringReader(delta.toString()),new HistoryArchive.Recovery(tags)));
    }

    @Test public void maskEndpointsOnEverySessionButKeepSource() throws Exception {
        save(0,41.8);
        save(5,41.81);
        save(10,41.82);
        tags.edit().putInt("trim",200).commit();
        String doc=export(Exchange.Format.JSON,1);
        assertEquals(41.81,new JSONObject(doc).getJSONArray("points").getJSONObject(0).getDouble("latitude"),.00001);
        export(Exchange.Format.CSV,1);
        export(Exchange.Format.GPX,1);
        export(Exchange.Format.MILEAGE,0);
        assertEquals(3,store.load(all,null).count);
    }

    @Test public void editingBoundariesKeepsEveryFixAndDoesNotInventLinks() {
        save(0,41);
        save(5,41.01);
        save(10,41.02);
        Track data=store.load(all,null);
        tags.edit().putString(Journal.mark(data.fixes.get(1)),"1").commit();
        Journey j=new Journey(null,tags);
        for (Track.Fix f:data.fixes) j.accept(f);
        j.finish();
        assertEquals(2,j.legs.size());
        tags.edit().putString("join."+j.legs.get(0).key(),"1").commit();
        Journal.join(j.legs,tags);
        assertEquals(1,j.legs.size());
        assertEquals(data.distance,j.legs.get(0).meters,.1);
        assertEquals(3,store.load(all,null).count);
    }
    @Test public void timelineReadsTakeoutAndOnDevicePathsIdempotently() throws Exception {
        String records="{\"locations\":[{\"timestampMs\":\"1800000000000\",\"latitudeE7\":420000000,\"longitudeE7\":-870000000}]}";
        String path="{\"semanticSegments\":[{\"startTime\":\"2025-01-01T01:00:00Z\",\"timelinePath\":["+
                "{\"point\":\"41.80°, -87.62°\",\"time\":\"2025-01-01T01:00:05Z\"},"+
                "{\"point\":\"geo:41.81,-87.63\",\"durationMinutesOffsetFromStartTime\":\"1\"}]}]}";
        assertEquals(1,TimelineImport.merge(store,new StringReader(records)));
        assertEquals(2,TimelineImport.merge(store,new StringReader(path)));
        assertEquals(0,TimelineImport.merge(store,new StringReader(path)));
        Track result=store.load(all,null);
        assertEquals(3,result.count);
        assertEquals(55000,result.duration);
        assertEquals(-87.62,result.fixes.get(0).lon,.0001);
        assertEquals(-87,result.last().lon,.0001);
    }

    @Test public void timelineBudgetRollsBackAndSkipsUnknownFields() throws Exception {
        String row="{\"timestampMs\":\"1800000000000\",\"latitudeE7\":420000000,\"longitudeE7\":-870000000}";
        String row2=row.replace("1800000000000","1800000001000");
        String good="{\"locations\":["+row+","+row2+"]}";
        try {TimelineImport.merge(store,new StringReader(good),good.length()-1,128);fail();}
        catch(IOException expected) {assertEquals(0,store.load(all,null).count);}
        String extra="{\"locations\":["+row+",{\"unknown\":\""+"x".repeat(100)+"\"}]}";
        try {TimelineImport.merge(store,new StringReader(extra),1000,64);fail();}
        catch(IOException expected) {assertEquals(0,store.load(all,null).count);}
        assertEquals(2,TimelineImport.merge(store,new StringReader(good),good.length(),128));
        String future="{\"locations\":[{\"notSupportedYet\":[1,2,3],"+row.substring(1)+"]}";
        assertEquals(0,TimelineImport.merge(store,new StringReader(future)));
        assertEquals(2,store.load(all,null).count);
    }

    @Test public void timelineWorkBudgetCountsDuplicatesAndRollsBackToExistingHistory() throws Exception {
        String row="{\"timestampMs\":\"1800000000000\",\"latitudeE7\":420000000,\"longitudeE7\":-870000000}";
        String row2=row.replace("1800000000000","1800000001000");
        String good="{\"locations\":["+row+","+row2+"]}";
        assertEquals(2,TimelineImport.merge(store,new StringReader(good),good.length(),128,2));
        String row3=row.replace("1800000000000","1800000002000");
        String tooMany="{\"locations\":["+row3+","+row+","+row+"]}";
        try {TimelineImport.merge(store,new StringReader(tooMany),tooMany.length(),128,2);fail();}
        catch(IOException expected){assertEquals(2,store.load(all,null).count);}
        String invalid="{\"locations\":["+row3+",{\"timestampMs\":\"0\",\"latitudeE7\":420000000}]}";
        try {TimelineImport.merge(store,new StringReader(invalid),invalid.length(),128,1);fail();}
        catch(IOException expected){assertEquals(2,store.load(all,null).count);}
        assertEquals(1,TimelineImport.merge(store,new StringReader("{\"locations\":["+row3+"]}")));
        assertEquals(3,store.load(all,null).count);
    }

    @Test public void timelineAcceptsTwoThousandOrdinaryRecords() throws Exception {
        StringBuilder input=new StringBuilder("{\"locations\":[");
        for(int i=0;i<2000;i++){
            if(i>0)input.append(',');
            input.append("{\"timestampMs\":").append(1801000000000L+i*1000L)
                .append(",\"latitudeE7\":420000000,\"longitudeE7\":-870000000}");
        }
        input.append("]}");
        assertEquals(2000,TimelineImport.merge(store,new StringReader(input.toString())));
        assertEquals(2000,store.load(all,null).count);
    }

    @Test public void dailyCipherAuthenticatesAndroidPayload() throws Exception {
        String password="synthetic daily pass";
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        save(0,41);
        try(Writer out=DailyCipher.writer(bytes,password)){store.export(all,out);}
        store.delete(all);
        byte[] payload=bytes.toByteArray();
        payload[payload.length-1]^=1;
        assertThrows(Exception.class,()->{
            try(Reader in=DailyCipher.reader(new ByteArrayInputStream(payload),password)){
                Exchange.merge(store,in);
            }
        });
        assertEquals(0,store.load(all,null).count);
    }
}
