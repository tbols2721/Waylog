package app.waylog.tracker;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

/** Half-open windows in epoch milliseconds. Calendar days follow the local zone, including DST. */
final class TimeRange {
    enum Kind {
        TODAY("Today"), HOUR("Last hour"), YESTERDAY("Yesterday"),
        WEEK("Last 7 days"), ALL("All time"), CUSTOM("Custom range");
        final String title;
        Kind(String title) { this.title = title; }
    }

    static final long OPEN_END = Long.MAX_VALUE;
    final Kind kind;
    final long start;
    final long end;

    private TimeRange(Kind kind, long start, long end) {
        if (start >= end) throw new IllegalArgumentException("Choose an end after the start.");
        this.kind = kind;
        this.start = start;
        this.end = end;
    }

    static TimeRange custom(long from, long until) {
        return new TimeRange(Kind.CUSTOM, from, until);
    }

    static TimeRange preset(Kind kind, long now, ZoneId zone) {
        LocalDate date = Instant.ofEpochMilli(now).atZone(zone).toLocalDate();
        long today = date.atStartOfDay(zone).toInstant().toEpochMilli();
        long tomorrow = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli();
        return switch (kind) {
            case TODAY -> new TimeRange(kind, today, tomorrow);
            case HOUR -> new TimeRange(kind, now - 3_600_000, OPEN_END);
            case YESTERDAY -> new TimeRange(kind, date.minusDays(1)
                    .atStartOfDay(zone).toInstant().toEpochMilli(), today);
            case WEEK -> new TimeRange(kind, date.minusDays(6)
                    .atStartOfDay(zone).toInstant().toEpochMilli(), tomorrow);
            case ALL -> new TimeRange(kind, 0, OPEN_END);
            case CUSTOM -> throw new IllegalArgumentException("Custom range needs dates");
        };
    }

    static TimeRange preset(Kind kind) {
        return preset(kind, System.currentTimeMillis(), ZoneId.systemDefault());
    }

    TimeRange refreshed() {
        return kind == Kind.CUSTOM ? this : preset(kind);
    }

    boolean contains(long timestamp) {
        return start <= timestamp && timestamp < end;
    }
}
