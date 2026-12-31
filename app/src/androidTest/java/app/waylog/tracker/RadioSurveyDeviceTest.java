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
    private android.view.View find(android.view.View v,String text){
        if(v instanceof TextView t&&text.contentEquals(t.getText()))return t;
        if(v instanceof android.view.ViewGroup g)for(int i=0;i<g.getChildCount();i++){android.view.View result=find(g.getChildAt(i),text);if(result!=null)return result;}
        return null;
    }
}
