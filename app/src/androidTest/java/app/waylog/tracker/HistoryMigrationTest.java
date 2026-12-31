package app.waylog.tracker;

import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class HistoryMigrationTest {
    @Test public void upgradeV3PreservesExistingFix(){
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();
        String file="history-migration-test.db";
        c.deleteDatabase(file);
        try(SQLiteDatabase old=c.openOrCreateDatabase(file,Context.MODE_PRIVATE,null)){
            old.execSQL("CREATE TABLE fixes (id INTEGER PRIMARY KEY AUTOINCREMENT,session INTEGER NOT NULL,time_ms INTEGER NOT NULL,latitude REAL NOT NULL,longitude REAL NOT NULL,accuracy_m REAL,altitude_m REAL,speed_mps REAL,bearing_deg REAL,offset_seconds INTEGER NOT NULL,interval_s INTEGER NOT NULL DEFAULT 5,break_before INTEGER NOT NULL DEFAULT 0,walk_steps INTEGER)");
            old.execSQL("CREATE INDEX fixes_time ON fixes(time_ms)");
            old.execSQL("INSERT INTO fixes (session,time_ms,latitude,longitude,offset_seconds,walk_steps) VALUES(123,1800000000000,40,-90,0,3)");
            old.setVersion(3);
        }
        try(TrackStore store=new TrackStore(c,file)){
            Track track=store.load(TimeRange.preset(TimeRange.Kind.ALL),null);
            assertEquals(1,track.fixes.size());assertEquals(123,track.fixes.get(0).session);
            assertEquals(3,track.fixes.get(0).steps);assertTrue(HistoryEdit.batches(store).isEmpty());
            assertEquals(4,store.getWritableDatabase().getVersion());
        }finally{c.deleteDatabase(file);}
    }
}
