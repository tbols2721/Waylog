package app.waylog.tracker;

import android.hardware.Sensor;
import android.hardware.SensorManager;
import org.json.*;
import java.util.*;

final class SensorCatalog {
    static boolean step(int t){return t==Sensor.TYPE_STEP_COUNTER||t==Sensor.TYPE_STEP_DETECTOR;}
    static boolean supported(int t) {
        switch(t){
            case Sensor.TYPE_ACCELEROMETER:case Sensor.TYPE_ACCELEROMETER_UNCALIBRATED:
            case Sensor.TYPE_GYROSCOPE:case Sensor.TYPE_GYROSCOPE_UNCALIBRATED:
            case Sensor.TYPE_MAGNETIC_FIELD:case Sensor.TYPE_MAGNETIC_FIELD_UNCALIBRATED:
            case Sensor.TYPE_ROTATION_VECTOR:case Sensor.TYPE_GAME_ROTATION_VECTOR:case Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR:
            case Sensor.TYPE_GRAVITY:case Sensor.TYPE_LINEAR_ACCELERATION:
            case Sensor.TYPE_PRESSURE:case Sensor.TYPE_LIGHT:case Sensor.TYPE_PROXIMITY:
            case Sensor.TYPE_AMBIENT_TEMPERATURE:case Sensor.TYPE_RELATIVE_HUMIDITY:
            case Sensor.TYPE_STEP_COUNTER:case Sensor.TYPE_STEP_DETECTOR:return true;
            default:return false;
        }
    }
    static List<Sensor> available(SensorManager manager) {
        ArrayList<Sensor> list=new ArrayList<>();
        // Prefer the OS default for each type; avoid duplicate virtual/wakeup sensors.
        Set<Integer> types=new TreeSet<>();for(Sensor s:manager.getSensorList(Sensor.TYPE_ALL))if(supported(s.getType()))types.add(s.getType());
        for(int t:types){Sensor s=manager.getDefaultSensor(t);if(s!=null)list.add(s);}
        return list;
    }
    static String meaning(int type) {
        switch(type) {
            case Sensor.TYPE_ACCELEROMETER:case Sensor.TYPE_GRAVITY:case Sensor.TYPE_LINEAR_ACCELERATION:return "device X,Y,Z in m/s^2";
            case Sensor.TYPE_ACCELEROMETER_UNCALIBRATED:return "device X,Y,Z in m/s^2; estimated bias X,Y,Z";
            case Sensor.TYPE_GYROSCOPE:return "device-axis angular rates X,Y,Z rad/s";
            case Sensor.TYPE_GYROSCOPE_UNCALIBRATED:return "device-axis angular rates X,Y,Z rad/s; estimated drift X,Y,Z";
            case Sensor.TYPE_MAGNETIC_FIELD:return "device-axis field X,Y,Z microtesla";
            case Sensor.TYPE_MAGNETIC_FIELD_UNCALIBRATED:return "device-axis field X,Y,Z microtesla; estimated hard-iron bias X,Y,Z";
            case Sensor.TYPE_ROTATION_VECTOR:case Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR:return "rotation vector X,Y,Z; optional scalar W and estimated heading accuracy radians";
            case Sensor.TYPE_GAME_ROTATION_VECTOR:return "relative rotation vector X,Y,Z; optional scalar W";
            case Sensor.TYPE_PRESSURE:return "hectopascals";
            case Sensor.TYPE_LIGHT:return "lux";
            case Sensor.TYPE_PROXIMITY:return "centimetres; hardware may report near/far only";
            case Sensor.TYPE_AMBIENT_TEMPERATURE:return "degrees Celsius";
            case Sensor.TYPE_RELATIVE_HUMIDITY:return "percent relative humidity";
            case Sensor.TYPE_STEP_COUNTER:return "cumulative OS sensor step count since reboot";
            case Sensor.TYPE_STEP_DETECTOR:return "step event (normally 1.0)";
            default:return "platform raw values";
        }
    }
    /** Labels are display-only; the exported catalog and raw value meanings remain unchanged. */
    static String label(int t){
        switch(t){
            case Sensor.TYPE_ACCELEROMETER:return "Accelerometer";
            case Sensor.TYPE_ACCELEROMETER_UNCALIBRATED:return "Accelerometer (uncalibrated)";
            case Sensor.TYPE_GYROSCOPE:return "Gyroscope";
            case Sensor.TYPE_GYROSCOPE_UNCALIBRATED:return "Gyroscope (uncalibrated)";
            case Sensor.TYPE_MAGNETIC_FIELD:return "Magnetic field";
            case Sensor.TYPE_MAGNETIC_FIELD_UNCALIBRATED:return "Magnetic field (uncalibrated)";
            case Sensor.TYPE_ROTATION_VECTOR:return "Orientation";
            case Sensor.TYPE_GAME_ROTATION_VECTOR:return "Relative orientation";
            case Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR:return "Magnetic orientation";
            case Sensor.TYPE_GRAVITY:return "Gravity";
            case Sensor.TYPE_LINEAR_ACCELERATION:return "Linear acceleration";
            case Sensor.TYPE_PRESSURE:return "Air pressure";
            case Sensor.TYPE_LIGHT:return "Ambient light";
            case Sensor.TYPE_PROXIMITY:return "Proximity";
            case Sensor.TYPE_AMBIENT_TEMPERATURE:return "Air temperature";
            case Sensor.TYPE_RELATIVE_HUMIDITY:return "Humidity";
            case Sensor.TYPE_STEP_COUNTER:return "Step count";
            case Sensor.TYPE_STEP_DETECTOR:return "Step events";
            default:return "Sensor";
        }
    }
    static String purpose(int t){
        switch(t){
            case Sensor.TYPE_ACCELEROMETER:case Sensor.TYPE_ACCELEROMETER_UNCALIBRATED:return "Motion and gravity along three phone axes";
            case Sensor.TYPE_GYROSCOPE:case Sensor.TYPE_GYROSCOPE_UNCALIBRATED:return "How fast the phone turns around its axes";
            case Sensor.TYPE_MAGNETIC_FIELD:case Sensor.TYPE_MAGNETIC_FIELD_UNCALIBRATED:return "Local magnetic field, affected by nearby metal";
            case Sensor.TYPE_ROTATION_VECTOR:case Sensor.TYPE_GAME_ROTATION_VECTOR:case Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR:return "Estimated phone orientation, not position";
            case Sensor.TYPE_GRAVITY:return "Estimated direction and strength of gravity";
            case Sensor.TYPE_LINEAR_ACCELERATION:return "Estimated motion without gravity";
            case Sensor.TYPE_PRESSURE:return "Atmospheric pressure, not altitude";
            case Sensor.TYPE_LIGHT:return "Light level at the sensor";
            case Sensor.TYPE_PROXIMITY:return "Near or far from the front of the phone";
            case Sensor.TYPE_AMBIENT_TEMPERATURE:return "Ambient temperature if exposed by hardware";
            case Sensor.TYPE_RELATIVE_HUMIDITY:return "Ambient humidity if exposed by hardware";
            case Sensor.TYPE_STEP_COUNTER:case Sensor.TYPE_STEP_DETECTOR:return "Android step sensor; requires Motion permission";
            default:return "Platform reading";
        }
    }
    static JSONObject describe(Sensor s,int id,int rate)throws JSONException {
        return new JSONObject().put("sensorId",id).put("type",s.getType()).put("stringType",s.getStringType())
            .put("name",s.getName()).put("vendor",s.getVendor()).put("version",s.getVersion())
            .put("values",meaning(s.getType())).put("reportingMode",s.getReportingMode()).put("wakeUp",s.isWakeUpSensor())
            .put("resolution",finite(s.getResolution())).put("maximumRange",finite(s.getMaximumRange())).put("powerMa",finite(s.getPower()))
            .put("minDelayUs",s.getMinDelay()).put("maxDelayUs",s.getMaxDelay()).put("requestedHz",rate);
    }
    static Object finite(float f){return Float.isFinite(f)?f:JSONObject.NULL;}
}
