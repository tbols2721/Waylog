package app.waylog.tracker;

import android.content.Context;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.util.*;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class ExploreTest {
    private final Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();
    @Test @androidx.test.filters.SdkSuppress(minSdkVersion=34)
    public void healthDisplayUsesCorrectUnitsWithoutReadingHealthRecords() {
        assertEquals("—",HealthRead.format(android.health.connect.datatypes.StepsRecord.STEPS_COUNT_TOTAL,null));
        assertEquals("74 bpm",HealthRead.format(android.health.connect.datatypes.HeartRateRecord.BPM_AVG,74L));
        assertEquals("7h 30m",HealthRead.format(android.health.connect.datatypes.SleepSessionRecord.SLEEP_DURATION_TOTAL,27000000L));
        assertEquals("125 kcal",HealthRead.format(android.health.connect.datatypes.ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL,
                android.health.connect.datatypes.units.Energy.fromCalories(125000)));
        assertEquals("981 m",HealthRead.format(android.health.connect.datatypes.DistanceRecord.DISTANCE_TOTAL,
                android.health.connect.datatypes.units.Length.fromMeters(981)));
    }
    @Test public void parseHourlyConditionsPreservesMissingMeasurements() throws Exception {
        org.json.JSONObject data=new org.json.JSONObject();
        for(String key:new String[]{"time","temperature_2m","apparent_temperature","weather_code",
                "relative_humidity_2m","wind_speed_10m","precipitation"}) {
            org.json.JSONArray series=new org.json.JSONArray();
            for(int i=0;i<24;i++) series.put(key.equals("time")?i*3600:i);
            data.put(key,series);
        }
        data.getJSONArray("precipitation").put(1,org.json.JSONObject.NULL);
        var day=Weather.parse(new org.json.JSONObject().put("hourly",data).toString());
        assertEquals(3600000,day[1].time);
        assertEquals("Partly cloudy",day[2].conditions());
        assertTrue(Double.isNaN(day[1].rain));
        assertEquals(8,day[8].wind,0);
    }
    @Test public void offlineCityFirstVisitsAndHistoricalLayers() throws Exception {
        Track.Fix point=new Track.Fix(1,1,5000,41.883,-87.624,5);
        Discovery discovery=new Discovery(context,point,TimeRange.custom(0,10001));
        discovery.load(context);
        discovery.accept(point);
        discovery.accept(new Track.Fix(2,1,10000,point.lat,point.lon,5));
        assertEquals(1,discovery.additions);
        assertTrue(discovery.cities.keySet().iterator().next().startsWith("Chicago"));
        for(int year:HistoricalMap.YEARS){
            HistoricalMap map=new HistoricalMap(year);
            map.read(context);
            assertFalse(map.outlines.isEmpty());
            assertFalse(map.names.isEmpty());
            assertTrue(map.events.stream().anyMatch(event->event.year==1893&&event.title.contains("Chicago")));
        }
    }
    @Test public void remindersRespectBlockedPlacesAndCheckpointPersistence() throws Exception {
        var p=context.getSharedPreferences("waylog-test-alarms",0);
        Journey.Place allowed=new Journey.Place("Work",0,0,80,false);
        Journey.Place blocked=new Journey.Place("Home",1,1,80,true,true);
        var line=new Crossings.Gate("Finish",0,0,0,.003);
        try {
            p.edit().putString(Crossings.key(allowed),"BKeys").putString(Crossings.key(blocked),"A")
                    .putString(FieldAlerts.GATES,"["+line.json()+"]").apply();
            Crossings rules=FieldAlerts.load(p,Arrays.asList(allowed,blocked));
            assertEquals(1,rules.fences.size());
            assertTrue(rules.fences.get(0).arrival && rules.fences.get(0).departure);
            assertEquals("Keys",rules.fences.get(0).message);
            assertEquals("Finish",rules.lines.get(0).name);
        } finally {p.edit().clear().apply();}
    }
}
