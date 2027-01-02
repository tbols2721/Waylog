package app.waylog.tracker;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityNodeInfo;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class HelpGuideDeviceTest {
    @Test public void bundledCatalogIsSearchableAndPlatformSpecific() throws Exception {
        Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();
        var entries=HelpGuide.load(context);
        assertEquals(29,entries.size());
        for (String shared:new String[]{"start","history","trouble","reference","places","checkpoints","day-search","appearance","privacy","viewer","github","health"})
            assertTrue(shared,entries.stream().anyMatch(a->a.id().equals(shared)));
        assertTrue(entries.stream().anyMatch(a->a.id().equals("sensor") && a.matches("SENSOR jsonl")));
        assertTrue(entries.stream().anyMatch(a->a.id().equals("smart")));
        assertFalse(entries.stream().anyMatch(a->a.id().equals("gps-ios")));
        assertFalse(entries.stream().anyMatch(a->a.matches("zzzznoresults")));
    }

    @Test public void bundledChangelogMatchesInstalledVersion() throws Exception {
        Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();
        var releases=Changelog.load(context);
        assertEquals(context.getPackageManager().getPackageInfo(context.getPackageName(),0).versionName,releases.get(0).version());
        assertTrue(releases.stream().anyMatch(r->"2.3.3".equals(r.version()) && r.changes().stream().anyMatch(v->v.contains("What's new"))));
        assertTrue(releases.stream().anyMatch(r->"2.3.2".equals(r.version()) &&
                r.changes().stream().anyMatch(c->c.contains("Data & privacy"))));
        assertFalse(releases.stream().flatMap(r->r.changes().stream()).anyMatch(c->c.contains("Open Help & guide from Explore")));
    }

    private static AccessibilityNodeInfo find(AccessibilityNodeInfo node,String text) {
        if(node==null)return null;
        if(text.contentEquals(node.getText()==null?"":node.getText()) ||
           text.contentEquals(node.getContentDescription()==null?"":node.getContentDescription()))return node;
        for(int i=0;i<node.getChildCount();i++){
            var found=find(node.getChild(i),text);if(found!=null)return found;
        }
        return null;
    }
    private static AccessibilityNodeInfo waitFor(String text) {
        var ui=InstrumentationRegistry.getInstrumentation().getUiAutomation();
        long deadline=SystemClock.elapsedRealtime()+12000;
        do {
            var n=find(ui.getRootInActiveWindow(),text);
            if(n!=null)return n;
            SystemClock.sleep(100);
        } while(SystemClock.elapsedRealtime()<deadline);
        throw new AssertionError("Missing help UI: "+text);
    }
    private static AccessibilityNodeInfo scrollable(AccessibilityNodeInfo n) {
        if(n==null)return null;
        if(n.isScrollable())return n;
        for(int i=0;i<n.getChildCount();i++){
            var found=scrollable(n.getChild(i));if(found!=null)return found;
        }
        return null;
    }
    private static void click(String text) {
        var ui=InstrumentationRegistry.getInstrumentation().getUiAutomation();
        AccessibilityNodeInfo n=null;
        for(int i=0;i<6;i++){
            n=find(ui.getRootInActiveWindow(),text);
            if(n!=null && n.isVisibleToUser())break;
            var scroll=scrollable(ui.getRootInActiveWindow());
            if(scroll!=null)scroll.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD);
            SystemClock.sleep(250);
        }
        if(n==null || !n.isVisibleToUser())n=waitFor(text);
        while(n!=null && !n.isClickable())n=n.getParent();
        assertNotNull(text,n);
        assertTrue(text,n.performAction(AccessibilityNodeInfo.ACTION_CLICK));
    }
    private static String shell(String command) throws Exception {
        try(var fd=InstrumentationRegistry.getInstrumentation().getUiAutomation().executeShellCommand(command);
            var in=new java.io.FileInputStream(fd.getFileDescriptor())) {
            return new String(in.readAllBytes(),java.nio.charset.StandardCharsets.UTF_8).trim();
        }
    }
    @Test public void actualMoreSearchAndBackWithCachedMaps() throws Exception {
        org.junit.Assume.assumeTrue(shell("getprop ro.kernel.qemu").equals("1"));
        String font=shell("settings get system font_scale");
        try {
            checkMoreSearchAndBack(false);
            shell("settings put system font_scale 2.0");
            SystemClock.sleep(1200);
            checkMoreSearchAndBack(true);
        } finally {
            shell(font.matches("[0-9]+(\\.[0-9]+)?")?"settings put system font_scale "+font:"settings delete system font_scale");
            SystemClock.sleep(1000);
        }
    }
    private static void checkMoreSearchAndBack(boolean largeText) {
        var inst=InstrumentationRegistry.getInstrumentation();
        Context context=inst.getTargetContext();
        var prefs=Prefs.prefs(context);
        boolean offline=prefs.getBoolean("offline",false);
        try {
            prefs.edit().putBoolean("offline",true).commit();
            try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(new Intent(context,MainActivity.class))) {
                if(largeText)scenario.onActivity(a->assertTrue(a.getResources().getConfiguration().fontScale>=1.9f));
                click("More options");
                click("What's new");
                waitFor("What's new");
                waitFor("Changes in this Android build. Works offline. Dates record changes, not the publication time.");
                click("Back");
                waitFor("Waylog");
                click("Help & guide");
                var input=waitFor("Search help");
                Bundle args=new Bundle();
                args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,"sensor jsonl");
                assertTrue(input.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT,args));
                click("Sensor Lab quick start");
                waitFor("Where to find it");
                waitFor("Sensor Lab quick start");
                click("Back");
                waitFor("sensor jsonl");
                waitFor("Sensor Lab quick start");
                click("Back");
                waitFor("Waylog");
                click("Close");
                waitFor("Start tracking");
                scenario.onActivity(a->assertEquals(WaylogApp.Status.OFF,a.app.status));
            }
        } finally {
            prefs.edit().putBoolean("offline",offline).commit();
        }
    }
}
