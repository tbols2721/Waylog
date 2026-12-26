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

    @Test public void batteryRatesRequireBothTimeAndDischarge() {
        assertArrayEquals(new int[]{1, 5, 10, 15, 30, 60, 120, 300}, PowerLog.CHOICES);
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
}
