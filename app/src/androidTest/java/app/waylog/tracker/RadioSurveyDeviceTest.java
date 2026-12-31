package app.waylog.tracker;
import android.content.Intent;
import android.content.Context;
import android.widget.*;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;
@RunWith(AndroidJUnit4.class)
public class RadioSurveyDeviceTest {
    @Test public void opensWithoutScanningAndClearsOnExplicitAction(){
        Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();
        try(ActivityScenario<RadioSurveyActivity> activity=ActivityScenario.launch(
                new Intent(context,RadioSurveyActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))){
            activity.onActivity(a->{
                Button discover=(Button)find(a.getWindow().getDecorView(),"Discover authorized fixed device");
                Button measure=(Button)find(a.getWindow().getDecorView(),"Measure at this station");
                Button export=(Button)find(a.getWindow().getDecorView(),"Save pseudonymous survey JSON");
                assertNotNull(discover);assertFalse(discover.isEnabled());assertFalse(measure.isEnabled());assertFalse(export.isEnabled());
                assertFalse(find(a.getWindow().getDecorView(),"Save 3D observations JSON").isEnabled());
                assertFalse(find(a.getWindow().getDecorView(),"Save observation cloud PLY").isEnabled());
                assertNotNull(find(a.getWindow().getDecorView(),"No selected fixed device."));
                Button clear=(Button)find(a.getWindow().getDecorView(),"Clear session");assertNotNull(clear);clear.performClick();
                assertNotNull(find(a.getWindow().getDecorView(),"Session erased."));
            });
            activity.recreate();
            activity.onActivity(a->{
                assertFalse(find(a.getWindow().getDecorView(),"Measure at this station").isEnabled());
                assertNotNull(find(a.getWindow().getDecorView(),"No selected fixed device."));
            });
        }
    }
    @Test public void deniedPrecisePermissionCannotStartMeasurements(){
        Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();
        org.junit.Assume.assumeTrue(context.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION)!=android.content.pm.PackageManager.PERMISSION_GRANTED);
        var instrumentation=InstrumentationRegistry.getInstrumentation();
        try(ActivityScenario<RadioSurveyActivity> activity=ActivityScenario.launch(
                new Intent(context,RadioSurveyActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))){
            // Exercise the real permission-result handler without initiating a
            // radio scan or asking a user to grant location.
            activity.onActivity(a->{
                CheckBox authorized=(CheckBox)find(a.getWindow().getDecorView(),"I am authorized to survey this fixed device");
                authorized.setChecked(true);
                a.onRequestPermissionsResult(190,new String[]{android.Manifest.permission.ACCESS_FINE_LOCATION},
                        new int[]{android.content.pm.PackageManager.PERMISSION_DENIED});
                assertNotNull(find(a.getWindow().getDecorView(),"Permission denied or approximate only. No scans or measurements."));
                assertFalse(find(a.getWindow().getDecorView(),"Measure at this station").isEnabled());
                assertFalse(find(a.getWindow().getDecorView(),"Save pseudonymous survey JSON").isEnabled());
                assertFalse(find(a.getWindow().getDecorView(),"Save 3D observations JSON").isEnabled());
                assertFalse(find(a.getWindow().getDecorView(),"Save observation cloud PLY").isEnabled());
            });
            activity.moveToState(androidx.lifecycle.Lifecycle.State.CREATED);
            activity.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED);
            activity.onActivity(a->assertFalse(find(a.getWindow().getDecorView(),"Measure at this station").isEnabled()));
        }
    }
    @Test public void exportContainsOnlyPseudonymousLocalCoordinates() throws Exception {
        RadioSurvey r=new RadioSurvey(RadioSurvey.Method.WIFI_RSSI,5000);
        assertTrue(r.record(1,2,-55,0,5001,5000,5001));
        org.json.JSONObject j=RadioSurveyActivity.document(r,5002);
        assertEquals("Anchor 1",j.getString("anchor"));assertEquals("manual-local-xy",j.getString("coordinateSpace"));
        assertTrue(j.isNull("estimate"));assertFalse(j.has("referenceDbm"));
        org.json.JSONObject row=j.getJSONArray("stations").getJSONObject(0);
        assertEquals(1,row.getInt("freshSamples"));assertEquals(-55,row.getDouble("medianRssiDbm"),0);
        assertFalse(row.has("rangeM"));assertFalse(row.has("timestamp"));assertFalse(j.has("address"));assertFalse(j.has("SSID"));
    }
    @Test public void threeDimensionalExportHasRelativeTimesAndQualityAndKeepsLegacyXY(){
        try{
            RadioSurvey r=new RadioSurvey(RadioSurvey.Method.WIFI_RTT,5000);
            assertTrue(r.record(1,2,3,1,4,RadioSurvey.rttDeviationMeters(40),5001,5000,5001));
            assertTrue(r.record(1,2,3,1,4,RadioSurvey.rttDeviationMeters(0),5002,5000,5002));
            assertTrue(r.record(1,2,3,1,4,RadioSurvey.rttDeviationMeters(20),5003,5000,5003));
            org.json.JSONObject j=RadioSurveyActivity.document3(r,5004);
            assertEquals(2,j.getInt("schemaVersion"));assertEquals("manual-local-xyz",j.getString("coordinateSpace"));
            assertEquals("Anchor 1",j.getString("anchor"));assertTrue(j.isNull("estimate3"));
            var row=j.getJSONArray("stations").getJSONObject(0);
            assertEquals(3,row.getDouble("z"),0);assertEquals(1,row.getInt("floor"));
            var sample=row.getJSONArray("samples").getJSONObject(0);
            assertEquals(1,sample.getLong("elapsedMs"));assertEquals(.04,sample.getDouble("distanceStdDevM"),0);
            assertEquals(0,row.getJSONArray("samples").getJSONObject(1).getDouble("distanceStdDevM"),0);
            assertEquals(.02,row.getJSONArray("samples").getJSONObject(2).getDouble("distanceStdDevM"),0);
            assertEquals(4,row.getDouble("rangeM"),0);assertEquals(.35,row.getDouble("rangeUncertaintyM"),0);
            assertFalse(sample.has("rangeUncertaintyM"));
            assertEquals(4,sample.getDouble("distanceM"),0);
            for(String key:new String[]{"address","BSSID","SSID","latitude","longitude","timestamp","measuredMs"}){
                assertFalse(j.has(key));assertFalse(row.has(key));assertFalse(sample.has(key));
            }
            assertThrows(IllegalArgumentException.class,()->RadioSurveyActivity.document(r,5004));
            assertTrue(r.ply(5004).contains("property double median_distance_m"));
            RadioSurvey xy=new RadioSurvey(RadioSurvey.Method.WIFI_RSSI,6000);
            assertTrue(xy.record(1,2,-50,0,6001,6000,6001));
            assertEquals(1,RadioSurveyActivity.document(xy,6002).getInt("schemaVersion"));
            var legacy=RadioSurveyActivity.document(xy,6002).getJSONArray("stations").getJSONObject(0);
            assertFalse(legacy.has("z"));assertFalse(legacy.has("samples"));assertFalse(legacy.has("floor"));
        }catch(org.json.JSONException invalid){throw new AssertionError(invalid);}
    }

    @Test public void emulatorRendersSyntheticObservationsInBothViewsWithoutRadioPermission(){
        var instrumentation=InstrumentationRegistry.getInstrumentation();
        Context context=instrumentation.getTargetContext();
        try(ActivityScenario<RadioSurveyActivity> activity=ActivityScenario.launch(
                new Intent(context,RadioSurveyActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))){
            instrumentation.waitForIdleSync();
            activity.onActivity(a->{
                var root=a.getWindow().getDecorView();
                assertNotNull(byDescription(root,"Station Z • height (m)"));
                assertNotNull(byDescription(root,"Relative floor number"));
                long now=android.os.SystemClock.elapsedRealtime();
                RadioSurvey synthetic=new RadioSurvey(RadioSurvey.Method.WIFI_RSSI,now-100);
                assertTrue(synthetic.record(0,0,0,0,-50,0,now-3,now-10,now));
                assertTrue(synthetic.record(0,0,3,1,-85,0,now-2,now-10,now));
                // Test-only fixture injection; no production bypass, no radio
                // permission grant, no actual scans or fabricated GPS input.
                try{
                    var field=RadioSurveyActivity.class.getDeclaredField("survey");field.setAccessible(true);field.set(a,synthetic);
                    var refresh=RadioSurveyActivity.class.getDeclaredMethod("refresh");refresh.setAccessible(true);refresh.invoke(a);
                }catch(ReflectiveOperationException failure){throw new AssertionError(failure);}
                var top=byDescription(root,"Top-down local radio observations");
                assertNotNull(top);assertTrue(top.getWidth()>0&&top.getHeight()>0);
                render(top,RadioSurvey.color(synthetic.method,-85));
                CheckBox angled=(CheckBox)find(root,"Angled 3D observation view");
                assertNotNull(angled);angled.performClick();
                var oblique=byDescription(root,"Angled 3D local radio observations");
                assertSame(top,oblique);
                render(oblique,RadioSurvey.color(synthetic.method,-50));
                render(oblique,RadioSurvey.color(synthetic.method,-85));
                assertFalse(find(root,"Measure at this station").isEnabled());
                assertFalse(find(root,"Save pseudonymous survey JSON").isEnabled());
                assertFalse(find(root,"Save 3D observations JSON").isEnabled());
                assertFalse(find(root,"Save observation cloud PLY").isEnabled());
                ((Button)find(root,"Clear session")).performClick();
                assertNotNull(find(root,"Session erased."));
                assertNotNull(find(root,"No selected fixed device."));
            });
        }
    }
    private void render(android.view.View view,int[] rgb){
        var bitmap=android.graphics.Bitmap.createBitmap(view.getWidth(),view.getHeight(),android.graphics.Bitmap.Config.ARGB_8888);
        view.draw(new android.graphics.Canvas(bitmap));
        int expected=android.graphics.Color.rgb(rgb[0],rgb[1],rgb[2]);
        boolean found=false;
        for(int y=0;y<bitmap.getHeight()&&!found;y++)for(int x=0;x<bitmap.getWidth();x++)
            if(bitmap.getPixel(x,y)==expected){found=true;break;}
        bitmap.recycle();assertTrue("Measured observation color visible",found);
    }
    private android.view.View byDescription(android.view.View v,String wanted){
        if(wanted.equals(v.getContentDescription()))return v;
        if(v instanceof android.view.ViewGroup g)for(int i=0;i<g.getChildCount();i++){var result=byDescription(g.getChildAt(i),wanted);if(result!=null)return result;}
        return null;
    }
    private android.view.View find(android.view.View v,String text){
        if(v instanceof TextView t&&text.contentEquals(t.getText()))return t;
        if(v instanceof android.view.ViewGroup g)for(int i=0;i<g.getChildCount();i++){android.view.View result=find(g.getChildAt(i),text);if(result!=null)return result;}
        return null;
    }
}
