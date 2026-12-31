package app.waylog.tracker;

import android.content.Context;
import android.content.SharedPreferences;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;
@RunWith(AndroidJUnit4.class)
public class CoachDeviceTest {
    @Test public void deniedBluetoothConnectNeverAttemptsSelectedSensor(){
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();
        org.junit.Assume.assumeTrue(android.os.Build.VERSION.SDK_INT>=31&&!BleFitness.allowed(c));
        WaylogApp app=(WaylogApp)c.getApplicationContext();
        SharedPreferences p=Prefs.prefs(c);
        String existing=p.getString(BleFitness.ADDRESS,null);
        try{
            p.edit().putString(BleFitness.ADDRESS,"02:00:00:00:00:01").commit();
            InstrumentationRegistry.getInstrumentation().runOnMainSync(()->{
                BleFitness sensor=new BleFitness(app);
                assertTrue(sensor.selected());assertFalse(sensor.wanted());
                sensor.tick();
                assertTrue(app.fitnessLive.contains("Bluetooth permission unavailable"));
                assertTrue(app.fitnessLive.contains("Unavailable"));
                sensor.stop("Off");
            });
        }finally{
            SharedPreferences.Editor restore=p.edit();
            if(existing==null)restore.remove(BleFitness.ADDRESS);else restore.putString(BleFitness.ADDRESS,existing);
            restore.commit();
        }
    }
    @Test public void defaultsOffAndStopHasNoSensorData(){
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();
        WaylogApp app=(WaylogApp)c.getApplicationContext();
        SharedPreferences p=Prefs.prefs(c);
        p.edit().remove(ProgressCoach.VOICE).remove(ProgressCoach.HAPTIC).remove(BleFitness.ADDRESS).commit();
        InstrumentationRegistry.getInstrumentation().runOnMainSync(()->{
            ProgressCoach coach=new ProgressCoach(c);
            assertFalse(coach.enabled());
            BleFitness sensor=new BleFitness(app);
            assertFalse(sensor.selected());
            assertFalse(sensor.wanted());
            sensor.tick();
            assertTrue(app.fitnessLive.contains("Unavailable"));
            coach.stop();sensor.stop("Off");
            assertTrue(app.fitnessLive.startsWith("Off"));
        });
    }
}
