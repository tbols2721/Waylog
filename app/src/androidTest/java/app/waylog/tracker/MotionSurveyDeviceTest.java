package app.waylog.tracker;
import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.TextView;
import androidx.lifecycle.Lifecycle;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class MotionSurveyDeviceTest {
    private static TextView find(View v,String title){
        if(v instanceof TextView t&&title.contentEquals(t.getText()))return t;
        if(v instanceof ViewGroup g)for(int n=0;n<g.getChildCount();n++){TextView found=find(g.getChildAt(n),title);if(found!=null)return found;}
        return null;
    }
    @Test public void jsonContainsOnlyLocalGeometryAndExplicitSegments() throws Exception {
        MotionSurvey s=new MotionSurvey();assertTrue(s.start(.7,0,0));assertTrue(s.step(0));
        assertTrue(s.anchor(3,4,0,90));assertTrue(s.landmark("Synthetic room"));
        org.json.JSONObject doc=MotionSurveyActivity.document(s);
        assertEquals("waylog-spatial-estimate-v1",doc.getString("schema"));
        assertEquals("metres",doc.getString("units"));
        org.json.JSONArray points=doc.getJSONArray("points");
        assertEquals(3,points.length());assertTrue(points.getJSONObject(2).getBoolean("segmentStart"));
        assertEquals(3,points.getJSONObject(2).getDouble("x"),0);
        assertTrue(points.getJSONObject(2).isNull("relativeHeight"));
        assertEquals("Synthetic room",doc.getJSONArray("landmarks").getJSONObject(0).getString("label"));
        assertFalse(doc.toString().contains("latitude"));assertFalse(doc.toString().contains("timestamp"));
    }
    @Test public void neverStartsOnLaunchOrReopenAndDoesNotTouchGps() {
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();
        WaylogApp app=(WaylogApp)c.getApplicationContext();
        long before=app.store.lastId();
        Intent launch=new Intent(c,MotionSurveyActivity.class);
        try(ActivityScenario<MotionSurveyActivity> scenario=ActivityScenario.launch(launch)){
            scenario.onActivity(a->{
                assertFalse(a.capturing());assertEquals(0,a.draftPoints());assertEquals(WaylogApp.Status.OFF,app.status);
                assertTrue((a.getWindow().getAttributes().flags&WindowManager.LayoutParams.FLAG_SECURE)!=0);
                View root=a.getWindow().getDecorView();
                assertNotNull(find(root,"Prepare survey"));
                assertFalse(find(root,"Stop survey").isEnabled());
                assertFalse(find(root,"Export estimated local JSON").isEnabled());
                // An unsupported emulator must not fall back to GPS, BLE, or fabricated motion.
                if(!a.readyForMotion() && (a.getSystemService(android.hardware.SensorManager.class).getDefaultSensor(android.hardware.Sensor.TYPE_STEP_DETECTOR)==null ||
                        a.getSystemService(android.hardware.SensorManager.class).getDefaultSensor(android.hardware.Sensor.TYPE_GAME_ROTATION_VECTOR)==null)){
                    find(root,"Prepare survey").performClick();assertFalse(a.capturing());assertEquals(0,a.draftPoints());
                }
            });
            scenario.moveToState(Lifecycle.State.STARTED);
            scenario.onActivity(a->assertFalse(a.capturing()));
        }
        try(ActivityScenario<MotionSurveyActivity> scenario=ActivityScenario.launch(launch)){
            scenario.onActivity(a->{assertFalse(a.capturing());assertEquals(0,a.draftPoints());assertEquals(WaylogApp.Status.OFF,app.status);});
        }
        assertEquals(before,app.store.lastId());
    }
}
