package app.waylog.tracker;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.*;
import android.graphics.Bitmap;
import android.graphics.pdf.PdfRenderer;
import android.location.Location;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityNodeInfo;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.io.*;
import java.util.*;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class TripReportDeviceTest {
    private final Instrumentation instrumentation=InstrumentationRegistry.getInstrumentation();
    private final Context context=instrumentation.getTargetContext();
    private ArrayList<Track.Fix> points(long start){
        ArrayList<Track.Fix> points=new ArrayList<>();
        for(int i=0;i<=20;i++)points.add(new Track.Fix(i+1,9876,start+5000*i,0,i*.001,5));
        return points;
    }

    @Test public void maskedRouteNeverBridgesHomeAndProducesActualPdfPng() throws Exception {
        Journey.Place home=new Journey.Place("Home",0,.010,150,false,false,"Synthetic address");
        assertThrows(IllegalArgumentException.class,()->TripReport.model(points(1700000000000L),
                Collections.singletonList(new Journey.Place("Invalid private zone",Double.NaN,0,50,true)),250));
        var model=TripReport.model(points(1700000000000L),Collections.singletonList(home),250);
        assertEquals(12,model.points().size());assertTrue(model.meters()>0);assertTrue(model.duration()>0);
        boolean seenEast=false;
        for(TripReport.Point p:model.points()){
            double lon=p.x()*360-180;
            assertTrue(lon>.002&&lon<.018&&Math.abs(lon-.010)>.0013);
            if(lon>.010&&!seenEast){assertFalse(p.join());seenEast=true;}
        }
        assertTrue(seenEast);
        Bitmap poster=TripReport.render(model,Units.STANDARD);
        try{
            assertEquals(1530,poster.getWidth());assertEquals(1980,poster.getHeight());
            assertEquals(0xff123b39,poster.getPixel(20,20));
            ByteArrayOutputStream png=new ByteArrayOutputStream();
            TripReport.write(poster,png,TripReport.PNG);
            assertArrayEquals(new byte[]{(byte)0x89,80,78,71},Arrays.copyOf(png.toByteArray(),4));
            File file=File.createTempFile("synthetic-report-",".pdf",context.getCacheDir());
            try {
                try(OutputStream out=new FileOutputStream(file)){TripReport.write(poster,out,TripReport.PDF);}
                try(DataInputStream in=new DataInputStream(new FileInputStream(file))){
                    byte[] header=new byte[4];in.readFully(header);
                    assertEquals("%PDF",new String(header,java.nio.charset.StandardCharsets.US_ASCII));
                }
                try(PdfRenderer renderer=new PdfRenderer(ParcelFileDescriptor.open(file,ParcelFileDescriptor.MODE_READ_ONLY))){
                    assertEquals(1,renderer.getPageCount());
                    try(PdfRenderer.Page page=renderer.openPage(0)){
                        assertEquals(612,page.getWidth());assertEquals(792,page.getHeight());
                    }
                }
            }finally{assertTrue(file.delete());}
        }finally{poster.recycle();}
    }

    @Test public void exportMenuRequiresPreviewApprovalBeforeOpeningLocalFilePicker() throws Exception {
        WaylogApp app=(WaylogApp)context.getApplicationContext();
        var prefs=Prefs.prefs(context);
        String originalPlaces=prefs.getString("places",null),originalHome=prefs.getString(Prefs.HOME,null);
        int originalTrim=prefs.getInt("trim",0);
        boolean offline=prefs.getBoolean("offline",false);
        long start=System.currentTimeMillis()-200000;
        TimeRange range=TimeRange.custom(start,start+100001);
        try{
            prefs.edit().putString("places","[]").remove(Prefs.HOME).putInt("trim",0).putBoolean("offline",true).commit();
            for(Track.Fix p:points(start)){
                Location loc=new Location("gps");loc.setTime(p.time);loc.setLatitude(p.lat);loc.setLongitude(p.lon);
                app.store.save(p.session,loc,5);
            }
            try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(
                    new Intent(context,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))){
                scenario.onActivity(a->{a.changeRange(range);a.screen.export.performClick();});
                tap("Selected period");tap("Trip report & map poster");
                assertNotNull(find("Privacy-masked trip report preview",true));
                assertFalse(find("Save PDF report",true).isEnabled());
                tap("I reviewed this masked preview");
                assertTrue(find("Save PDF report",true).isEnabled());
                IntentFilter filter=new IntentFilter(Intent.ACTION_CREATE_DOCUMENT);
                filter.addCategory(Intent.CATEGORY_OPENABLE);filter.addDataType("application/pdf");
                Instrumentation.ActivityMonitor monitor=instrumentation.addMonitor(filter,
                        new Instrumentation.ActivityResult(Activity.RESULT_CANCELED,null),true);
                try{
                    tap("Save PDF report");
                    for(int i=0;i<40&&monitor.getHits()==0;i++)SystemClock.sleep(250);
                    assertEquals("Only approved preview may launch picker",1,monitor.getHits());
                }finally{instrumentation.removeMonitor(monitor);}
            }
        }finally{
            app.store.delete(range);
            prefs.edit().putString("places",originalPlaces).putString(Prefs.HOME,originalHome)
                    .putInt("trim",originalTrim).putBoolean("offline",offline).commit();
            if(app.reportPending!=null){app.reportPending.image().recycle();app.reportPending=null;}
        }
    }

    private AccessibilityNodeInfo find(String label,boolean scroll){
        var automation=instrumentation.getUiAutomation();
        for(int i=0;i<60;i++){
            AccessibilityNodeInfo root=automation.getRootInActiveWindow();
            if(root!=null){
                AccessibilityNodeInfo match=findNode(root,label);
                if(match!=null&&match.isVisibleToUser())return match;
                if(scroll&&i%5==4)scroll(root);
            }
            SystemClock.sleep(250);
        }
        fail("Missing "+label);return null;
    }
    private AccessibilityNodeInfo findNode(AccessibilityNodeInfo root,String label){
        if(label.contentEquals(root.getText()==null?"":root.getText())||
                label.contentEquals(root.getContentDescription()==null?"":root.getContentDescription()))return root;
        for(int i=0;i<root.getChildCount();i++){
            AccessibilityNodeInfo child=root.getChild(i);if(child==null)continue;
            AccessibilityNodeInfo found=findNode(child,label);if(found!=null)return found;
        }
        return null;
    }
    private boolean scroll(AccessibilityNodeInfo root){
        if(root.isScrollable()&&root.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD))return true;
        for(int i=0;i<root.getChildCount();i++){
            AccessibilityNodeInfo child=root.getChild(i);if(child!=null&&scroll(child))return true;
        }
        return false;
    }
    private void tap(String label){
        for(AccessibilityNodeInfo node=find(label,true);node!=null;node=node.getParent())
            if(node.isClickable()&&node.performAction(AccessibilityNodeInfo.ACTION_CLICK))return;
        fail("Unable to click "+label);
    }
}
