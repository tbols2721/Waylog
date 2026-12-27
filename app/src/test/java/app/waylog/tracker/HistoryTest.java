package app.waylog.tracker;

import org.junit.Test;
import static org.junit.Assert.*;

public class HistoryTest {
    private Track.Fix point(int seconds, double lon) {
        return new Track.Fix(seconds, 1, seconds * 1000L, 0, lon, 3, Float.NaN, 60);
    }

    @Test public void longerIntervalsStillJoinAndRespectPrivacyBreaks() {
        Track data = new Track();
        data.add(point(0, 0));
        data.add(point(60, .001));
        data.add(point(211, .002));
        Track.Fix redacted = point(271, .003);
        redacted.breakBefore = true;
        data.add(redacted);
        assertEquals(60000, data.duration);
        assertEquals(111.2, data.distance, .1);
        assertEquals(1.85, data.maxSpeed, .01);
        assertFalse(redacted.connected);
        Track.Fix sparse = new Track.Fix(5, 1, 571000, 0, 0, 3, Float.NaN, 300);
        assertTrue(Track.joins(redacted, sparse));
    }

    @Test public void threeMinuteDwellSeparatesTwoTrips() {
        Journey j = new Journey(null);
        j.accept(point(0, -.005));
        j.accept(point(60, 0));
        j.accept(point(120, .00001));
        j.accept(point(180, 0));
        j.accept(point(240, 0));
        j.accept(point(300, .001));
        j.finish();
        assertEquals(3, j.legs.size());
        assertEquals("Driving", j.legs.get(0).mode());
        assertTrue(j.legs.get(1).stop);
        assertEquals(180000, j.legs.get(1).duration());
        assertEquals("Stationary", j.legs.get(1).mode());
        assertEquals("Walking", j.legs.get(2).mode());
    }

    @Test public void visitsSplitOnDepartureOrGpsOutage() {
        Journey j = new Journey(new Journey.Place("Park", 0, 0, 60, false));
        j.accept(point(0, 0));
        j.accept(point(60, .0001));
        j.accept(point(120, .003));
        j.accept(point(180, 0));
        j.accept(point(360, 0));
        j.finish();
        assertEquals(3, j.visits.size());
        assertEquals(60000, j.visits.get(0).duration());
        assertEquals(2, j.legs.size());
        assertFalse(j.legs.get(0).stop);
        assertEquals("Cycling", j.legs.get(0).mode());
    }

    @Test public void customIntervalsKeepExactSecondsAndRespectFileFormatLimits() {
        assertEquals(5, Prefs.DEFAULT_SECONDS);
        for (int seconds = 1; seconds <= 300; seconds++)
            assertEquals(seconds, Prefs.parseInterval(" " + seconds + " "));
        for (String invalid : new String[]{"", "0", "-7", "3.5", "301", "999999999999", "five"})
            assertEquals(0, Prefs.parseInterval(invalid));
        assertEquals("7 s", PowerLog.label(7));
        assertEquals("90 s", PowerLog.label(90));
        assertEquals("2 min", PowerLog.label(120));
        assertEquals("299 s", PowerLog.label(299));
    }

    @Test public void batteryRatesRequireBothTimeAndDischarge() {
        assertArrayEquals(new int[]{1, 3, 5, 10, 15, 30, 60, 120, 300}, PowerLog.CHOICES);
        assertTrue(Double.isNaN(PowerLog.rate(1, 7200000L)));
        assertTrue(Double.isNaN(PowerLog.rate(3, 1799999L)));
        assertEquals(4, PowerLog.rate(2, 1800000L), 0);
        assertEquals(3.5, PowerLog.rate(7, 7200000L), 0);
    }

    @Test public void githubRequiresTheSamePrivateRepositoryEveryTime() throws Exception {
        String repo = "test-owner/private-data";
        GithubExport.requirePrivate(repo, repo.toUpperCase(java.util.Locale.ROOT), true, 0, 17);
        GithubExport.requirePrivate(repo, repo, true, 17, 17);
        assertThrows(GithubExport.Rejected.class, () -> GithubExport.requirePrivate(repo, repo, false, 17, 17));
        assertThrows(GithubExport.Rejected.class, () -> GithubExport.requirePrivate(repo, repo, true, 17, 18));
        assertThrows(GithubExport.Rejected.class, () -> GithubExport.requirePrivate(repo, "other/data", true, 17, 17));
        assertThrows(GithubExport.Rejected.class, () -> GithubExport.requirePrivate(repo, repo, true, 0, 0));
        assertThrows(GithubExport.Rejected.class, () -> new GithubExport("owner/../../other", "a".repeat(40)));
        assertThrows(GithubExport.Rejected.class, () -> new GithubExport(repo, "a".repeat(40)+"\n"));
    }
    @Test public void adaptiveRateWaitsBeforeSlowingButSpeedsUpImmediately() {
        Sampling motion=new Sampling();
        assertEquals(5,motion.recommend(5,0,0));
        assertEquals(5,motion.recommend(5,0,59999));
        assertEquals(60,motion.recommend(5,0,60000));
        assertEquals(15,motion.recommend(60,1,61000));
        assertEquals(5,motion.recommend(15,4,62000));
        assertEquals(3,motion.recommend(5,12,63000));
        assertEquals(3,motion.recommend(3,4,65000));
        assertEquals(5,motion.recommend(3,4,87000));
    }

    @Test public void qualityChecksAndNoRecordingAreDistinctFromExportPrivacy() {
        assertEquals(Sampling.Quality.INACCURATE,Sampling.quality(90,0,10,1,0));
        assertEquals(Sampling.Quality.JUMP,Sampling.quality(5,5,2,500,0));
        assertEquals(Sampling.Quality.DRIFT,Sampling.quality(5,5,2,5,.1));
        assertEquals(Sampling.Quality.GOOD,Sampling.quality(5,5,2,5,1));
        Journey.Place hidden=new Journey.Place("home",0,0,100,true);
        Journey.Place block=new Journey.Place("work",0,1,100,false,true);
        assertTrue(block.hidden);
        assertFalse(Sampling.blocked(0,0,java.util.List.of(hidden,block)));
        assertTrue(Sampling.blocked(0,1,java.util.List.of(hidden,block)));
        assertFalse(Sampling.blocked(0,1.003,java.util.List.of(hidden,block)));
    }

    @Test public void dailyFileRequiresCorrectPassphraseAndCompleteCiphertext() throws Exception {
        String pass="example passphrase";
        java.io.ByteArrayOutputStream bytes=new java.io.ByteArrayOutputStream();
        try(java.io.Writer w=DailyCipher.writer(bytes,pass)) { w.write("private coordinates"); }
        try(java.io.BufferedReader in=new java.io.BufferedReader(DailyCipher.reader(new java.io.ByteArrayInputStream(bytes.toByteArray()),pass))) {
            assertEquals("private coordinates", in.readLine());
        }
        assertThrows(java.io.IOException.class,()->DailyCipher.reader(new java.io.ByteArrayInputStream(bytes.toByteArray()),"wrong password").read());
        byte[] raw=bytes.toByteArray();
        raw[raw.length-1]^=1;
        assertThrows(java.io.IOException.class,()->DailyCipher.reader(new java.io.ByteArrayInputStream(raw),pass).read());
    }
}
