package app.waylog.tracker;

import android.content.SharedPreferences;
import android.util.Base64;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/** Only advance a completed day after an acknowledged upload, or an empty filtered export. */
final class DailyExport {
    interface Destination {
        boolean alreadySaved(String path, long repoId, String digest) throws Exception;
        void upload(File file, String path, long repoId, BooleanSupplier enabled) throws Exception;
    }

    static String digest(InputStream in) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        byte[] buffer = new byte[32768];
        int count;
        while ((count = in.read(buffer)) != -1) md.update(buffer, 0, count);
        return Base64.encodeToString(md.digest(), Base64.NO_WRAP);
    }

    static String send(TrackStore store, SharedPreferences settings, File cache,
                       Supplier<List<Journey.Place>> places, LocalDate today, ZoneId zone,
                       Destination github, BooleanSupplier running, String passphrase) throws Exception {
        if (passphrase==null || passphrase.length()<12) throw new IOException("Missing passphrase");
        String folder = settings.getString("folder", "");
        long id = settings.getLong("repoId", 0);
        LocalDate date = LocalDate.parse(settings.getString("next", today.toString()));
        if (folder.isEmpty() || id <= 0) throw new IOException("Missing destination");
        BooleanSupplier enabled = () -> running.getAsBoolean() && folder.equals(settings.getString("folder", null));
        if (!date.isBefore(today)) return "Up to date. Next file after midnight.";
        for (int n=0; n<7 && date.isBefore(today); n++) {
            if (!enabled.getAsBoolean()) return "Daily export paused";
            String path = "waylog/" + folder + "/" + date + ".wlg";
            String pending = settings.getString("pending", null);
            if (pending == null || !github.alreadySaved(path, id, pending)) {
                TimeRange range = TimeRange.custom(date.atStartOfDay(zone).toInstant().toEpochMilli(),
                        date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli());
                // Avoid key derivation and a temporary encrypted file for a day
                // with no GPS rows. The normal export still applies privacy rules.
                if (store.hasFixes(range)) {
                    File file = File.createTempFile("daily-", ".tmp", cache);
                    try {
                        long count;
                        try (OutputStream out = new FileOutputStream(file); Writer w = DailyCipher.writer(out,passphrase)) {
                            count = Exchange.write(store, range, w, Exchange.Format.JSON, places.get(), settings);
                        }
                        if (!enabled.getAsBoolean()) return "Daily export paused";
                        if (count > 0) {
                            // Persist the fingerprint before PUT. A timeout can occur after GitHub commits.
                            try (InputStream in = new FileInputStream(file)) {
                                if (!settings.edit().putString("pending", digest(in)).commit()) throw new IOException();
                            }
                            github.upload(file, path, id, enabled);
                        }
                    } finally { file.delete(); }
                }
            }
            date = date.plusDays(1);
            if (!enabled.getAsBoolean()) return "Daily export paused";
            if (!settings.edit().putString("next", date.toString()).remove("pending").commit()) throw new IOException();
        }
        return "Processed through " + date.minusDays(1) + " · empty days skipped";
    }
}
