package app.waylog.tracker;

import org.junit.Test;
import java.time.Instant;
import java.time.ZoneId;
import static org.junit.Assert.*;

public class TrackTest {
    private Track.Fix fix(long id, long session, long time, double lon) {
        return new Track.Fix(id, session, time, 0, lon, 3f);
    }

    @Test public void samplingAndGaps() {
        assertEquals(5000, Track.INTERVAL_MS);
        Track track = new Track();
        track.add(fix(1, 1, 5000, 0));
        track.add(fix(2, 1, 10000, .001));
        track.add(fix(3, 2, 15000, 5));
        track.add(fix(4, 2, 60000, 6));
        assertTrue(track.fixes.get(1).connected);
        assertFalse(track.fixes.get(2).connected);
        assertFalse(track.fixes.get(3).connected);
        assertEquals(111.2, track.distance, .1);
        assertEquals(5000, track.duration);
    }

    @Test public void liveUpdatesDuringLoadCannotDuplicateOrReorderHistory() {
        Track track = new Track();
        track.add(fix(2, 1, 1000, 0));
        track.add(fix(1, 1, 2000, .001)); // An imported row can have an older time and higher ID.
        track.throughId = 2;
        assertTrue(track.appendLive(fix(2, 1, 1000, 0)));
        assertTrue(track.appendLive(fix(3, 1, 2000, .002)));
        assertTrue(track.appendLive(fix(3, 1, 2000, .002)));
        assertFalse(track.appendLive(fix(4, 1, 1500, 0))); // Needs a sorted reload.
        assertEquals(3, track.count);
        assertEquals(3, track.last().id);
        assertEquals(1000, track.duration);
    }

    @Test public void dateLineUsesShortPath() {
        Track track = new Track();
        track.add(fix(1, 1, 5000, 179.999));
        track.add(fix(2, 1, 10000, -179.999));
        assertEquals(222.4, track.distance, .2);
        assertTrue(track.maxX - track.minX < .00001);
    }

    @Test public void onlyGapsLongerThanThirtySecondsBreakTheLine() {
        Track track = new Track();
        track.add(fix(1, 9, 1_000, 0));
        track.add(fix(2, 9, 31_000, 0));
        track.add(fix(3, 9, 61_001, 5));
        track.add(fix(4, 9, 66_001, 5));
        assertTrue(track.fixes.get(1).connected);
        assertFalse(track.fixes.get(2).connected);
        assertTrue(track.fixes.get(3).connected);
        assertEquals(35_000, track.duration);
        assertEquals(0, track.distance, 0);
    }

    @Test public void simplifiedHistoryRetainsBothSidesOfASessionBoundary() {
        Track track = new Track();
        int boundary = 27_103;
        for (int i = 0; i < Track.MAX_DRAW_POINTS + 10; i++) {
            boolean first = i < boundary;
            track.add(fix(i, first ? 1 : 2, i * 5000L, first ? -87 : 10));
        }
        assertTrue(track.count > track.fixes.size());
        int split = 0;
        while (track.fixes.get(split).session == 1) split++;
        assertEquals(boundary - 1, track.fixes.get(split - 1).id);
        assertEquals(boundary, track.fixes.get(split).id);
        assertFalse(track.fixes.get(split).connected);
        assertEquals(0, track.distance, 0);
        assertEquals((track.count - 2) * 5000, track.duration);
    }

    @Test public void fragmentedImportsStayBoundedWithoutDrawingAcrossGaps() {
        Track track = new Track();
        for (int i = 0; i < 140000; i++) {
            Track.Fix point = fix(i, i / 3, i * 5000L, i * 1e-6);
            point.breakBefore = i % 3 == 2;
            track.add(point);
        }
        assertEquals(140000, track.count);
        assertTrue(track.fixes.size() <= Track.MAX_DRAW_POINTS);
        assertEquals(0, track.fixes.get(0).id);
        assertEquals(139999, track.last().id);
        assertEquals(46667 * 5000L, track.duration);
        for (int i = 1; i < track.fixes.size(); i++) {
            Track.Fix point = track.fixes.get(i);
            if (point.connected) {
                assertEquals(1, point.id % 3);
                assertEquals(point.id - 1, track.fixes.get(i - 1).id);
            }
        }
    }

    @Test public void tapsMeasureSegmentsEndpointsAndStationaryTracks() {
        assertEquals(4, Track.distanceSquared(5, 2, 0, 0, 10, 0), .001);
        assertEquals(25, Track.distanceSquared(13, 4, 0, 0, 10, 0), .001);
        assertEquals(25, Track.distanceSquared(3, 4, 0, 0, 0, 0), .001);
    }

    @Test public void longHistoryPreservesTotalsAndLastSample() {
        Track track = new Track();
        int n = 250_000;
        for (int i = 0; i < n; i++) track.add(fix(i, 1, i * 5000L, i * 1e-6));
        assertTrue(track.fixes.size() <= Track.MAX_DRAW_POINTS);
        assertEquals(n, track.count);
        assertEquals(n - 1, track.last().id);
        assertEquals(0, track.fixes.get(0).id);
        assertEquals((n - 1) * 5000L, track.duration);
        assertEquals(27798.6, track.distance, 1.0);
    }

    @Test public void timeWindowsUseLocalDatesEvenAcrossDaylightSaving() {
        ZoneId zone = ZoneId.of("America/Chicago");
        long time = Instant.parse("2026-03-08T14:00:00Z").toEpochMilli();
        TimeRange today = TimeRange.preset(TimeRange.Kind.TODAY, time, zone);
        TimeRange yesterday = TimeRange.preset(TimeRange.Kind.YESTERDAY, time, zone);
        assertEquals(23 * 3600000L, today.end - today.start);
        assertEquals(yesterday.end, today.start);
        assertTrue(today.contains(today.start));
        assertFalse(today.contains(today.end));
        assertFalse(yesterday.contains(today.start));
        assertEquals(time - 3600000, TimeRange.preset(TimeRange.Kind.HOUR, time, zone).start);
        assertEquals(today.end, TimeRange.preset(TimeRange.Kind.WEEK, time, zone).end);
        assertTrue(TimeRange.custom(100, 101).contains(100));
        assertFalse(TimeRange.custom(100, 101).contains(101));
    }

    @Test(expected = IllegalArgumentException.class)
    public void rejectInvertedRange() {
        TimeRange.custom(11, 10);
    }

    @Test public void repeatedClockHourIsDistinctFromRollingHour() {
        ZoneId zone = ZoneId.of("America/Chicago");
        long first = Instant.parse("2026-11-01T06:30:00Z").toEpochMilli();
        long second = Instant.parse("2026-11-01T07:30:00Z").toEpochMilli();
        TimeRange today = TimeRange.preset(TimeRange.Kind.TODAY, second, zone);
        assertEquals(25 * 3_600_000L, today.end - today.start);
        assertTrue(today.contains(first));
        assertTrue(today.contains(second));
        TimeRange hour = TimeRange.preset(TimeRange.Kind.HOUR, second + 1, zone);
        assertFalse(hour.contains(first));
        assertTrue(hour.contains(second));
        TimeRange week = TimeRange.preset(TimeRange.Kind.WEEK, second, zone);
        assertEquals((7 * 24 + 1) * 3_600_000L, week.end - week.start);
    }
}
