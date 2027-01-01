package app.waylog.tracker;

import android.content.Context;
import android.content.Intent;
import android.location.Location;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityNodeInfo;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class DayExplorerDeviceTest {
    static final long START=1151280000000L;
    private static Location fix(long stamp,double lat){
        Location loc=new Location("synthetic");loc.setTime(stamp);loc.setLatitude(lat);loc.setLongitude(0);return loc;
    }
    @Test public void indexSeeksAcrossEmptyYearsAndFiltersStaleOrPrivateJournalAnchors() {
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();
        try (TrackStore store=new TrackStore(c,null)) {
            var signal=new CancellationSignal();
            long past=START-5L*365*86400000;
            store.save(1,fix(past,0));store.save(2,fix(START,.01));
            store.save(2,fix(START+5000,0));store.save(2,fix(START+10000,.01));
            List<Journey.Place> all=Arrays.asList(new Journey.Place("Home",0,0,25,true,false,"Synthetic street"),
                    new Journey.Place("Garden",.01,0,25,false));
            assertEquals(Long.valueOf(past),DayHistory.previousStamp(store,START,signal));
            assertNull(DayHistory.previousStamp(store,past,signal));
            assertFalse(DayHistory.visible(store,new DayHistory.Hit(2,START+5000,""),all,signal));
            assertFalse(DayHistory.visible(store,new DayHistory.Hit(3,START,""),all,signal));
            assertTrue(DayHistory.visible(store,new DayHistory.Hit(2,START,""),all,signal));
            var s=DayHistory.day(store,TimeRange.custom(START,START+20000),all,all,signal);
            assertEquals(2,s.samples);assertEquals(0,s.observed);assertEquals(2,s.places.get(0).episodes);
            assertEquals(0,s.places.get(0).dwell);
            store.delete(TimeRange.custom(START,START+1));
            assertFalse(DayHistory.visible(store,new DayHistory.Hit(2,START,""),all,signal));
        }
    }
    @Test public void dayRibbonPickerAndHistoricalSearchWorkOffline() {
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();
        var prefs=Prefs.prefs(c);
        WaylogApp app=(WaylogApp)c.getApplicationContext();
        Track.Fix inserted=app.store.save(723,fix(START,11));
        String key=Journal.key(new Journey.Leg(inserted,false),"name");
        String old=prefs.getString(key,null);boolean offline=prefs.getBoolean("offline",false);
        prefs.edit().putBoolean("offline",true).putString(key,"Synthetic Quartz Walk").commit();
        try {
            try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(
                    new Intent(c,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))) {
                scenario.onActivity(a->a.screen.more.performClick());tap("Day explorer");find("Jump to date");
                LocalDate today=LocalDate.now();tap(today.minusDays(1).toString());
                find(today.minusDays(1).format(java.time.format.DateTimeFormatter.ofPattern("EEEE, MMM d, yyyy")));
                tap("Jump to date");find("android:id/datePicker");
                InstrumentationRegistry.getInstrumentation().getUiAutomation().performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK);
                tap("Search history");
                var node=find("Place, trip name, note, category or corrected activity");
                Bundle args=new Bundle();args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,"quartz");
                assertTrue(node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT,args));
                tap("Find matches");tap("Synthetic Quartz Walk");
                LocalDate historic=DayHistory.date(START,ZoneId.systemDefault());
                find(historic.format(java.time.format.DateTimeFormatter.ofPattern("EEEE, MMM d, yyyy")));
                find("View day on map");scenario.onActivity(a->assertEquals(WaylogApp.Status.OFF,a.app.status));
            }
        } finally {
            app.store.getWritableDatabase().delete("fixes","id=? AND session=?",new String[]{Long.toString(inserted.id),"723"});
            prefs.edit().putString(key,old).putBoolean("offline",offline).commit();
        }
    }
    private static AccessibilityNodeInfo find(String text) {
        var automation=InstrumentationRegistry.getInstrumentation().getUiAutomation();
        for(int i=0;i<70;i++) {
            var root=automation.getRootInActiveWindow();
            if(root!=null) {
                if(text.equals("android:id/datePicker")) {
                    // DatePickerDialog has a standard positive button in all device themes.
                    for(var item:root.findAccessibilityNodeInfosByText("OK"))
                        if("OK".contentEquals(String.valueOf(item.getText())))return item;
                } else for(var item:root.findAccessibilityNodeInfosByText(text))
                    if(text.equals(String.valueOf(item.getText()))||text.equals(String.valueOf(item.getContentDescription())))return item;
            }
            SystemClock.sleep(120);
        }
        throw new AssertionError("Not found: "+text);
    }
    private static void tap(String text) {
        for(var item=find(text);item!=null;item=item.getParent())
            if(item.isClickable()&&item.performAction(AccessibilityNodeInfo.ACTION_CLICK))return;
        fail("Not clickable: "+text);
    }
}
