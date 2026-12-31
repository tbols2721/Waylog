package app.waylog.tracker;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.List;

final class Prefs {
    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("waylog",Context.MODE_PRIVATE);
    }
    static final int DEFAULT_SECONDS = 5;
    static final int MAX_SECONDS = 300;

    static int parseInterval(String value) {
        try {
            int seconds = Integer.parseInt(value.trim());
            return seconds >= 1 && seconds <= MAX_SECONDS ? seconds : 0;
        } catch (NumberFormatException invalid) { return 0; }
    }

    static int fixedSeconds(SharedPreferences p) {
        int seconds = p.getInt("seconds", DEFAULT_SECONDS);
        return seconds >= 1 && seconds <= MAX_SECONDS ? seconds : DEFAULT_SECONDS;
    }

    static int seconds(Context context) {
        SharedPreferences p = prefs(context);
        if (p.getBoolean("adaptive", false)) return DEFAULT_SECONDS;
        return Math.max(fixedSeconds(p), p.getBoolean("saver", false) ? 60 : 1);
    }

    static void setInterval(SharedPreferences p, int seconds) {
        if (seconds < 1 || seconds > MAX_SECONDS) throw new IllegalArgumentException("Invalid GPS interval");
        p.edit().putBoolean("adaptive", false).putBoolean("saver", false).putInt("seconds", seconds).apply();
    }

    static ArrayList<Journey.Place> places(Context context) {
        return places(prefs(context));
    }
    static ArrayList<Journey.Place> places(SharedPreferences prefs) {
        ArrayList<Journey.Place> result=parsePlaces(prefs.getString("places","[]"));
        Journey.Place home=home(prefs);
        if (home!=null) result.add(0,home);
        return result;
    }
    static final String HOME="local.home";
    static Journey.Place home(SharedPreferences prefs) {
        String raw=prefs.getString(HOME,null);
        if (raw==null) return null;
        try {
            JSONObject p=new JSONObject(raw);
            double lat=p.getDouble("lat"),lon=p.getDouble("lon");
            int radius=p.getInt("radius");
            if (!(Math.abs(lat)<=90) || !(Math.abs(lon)<=180) || radius<10 || radius>100000)
                throw new JSONException("Invalid Home location");
            return new Journey.Place("Home",lat,lon,radius,p.getBoolean("private"),p.getBoolean("block"),p.getString("address"));
        } catch (JSONException e) { throw new IllegalStateException("Check Home before exporting",e); }
    }
    static boolean saveHome(SharedPreferences prefs,Journey.Place home) {
        if (home==null) return prefs.edit().remove(HOME).commit();
        if (!home.home()) throw new IllegalArgumentException("Not Home");
        try {
            JSONObject p=new JSONObject().put("lat",home.lat).put("lon",home.lon).put("radius",home.radius)
                    .put("private",home.hidden).put("block",home.block).put("address",home.address);
            return prefs.edit().putString(HOME,p.toString()).commit();
        } catch (JSONException e) { throw new IllegalArgumentException(e); }
    }
    static ArrayList<Journey.Place> parsePlaces(String value) {
        ArrayList<Journey.Place> result = new ArrayList<>();
        try {
            JSONArray list = new JSONArray(value);
            for (int i = 0; i < list.length(); i++) {
                JSONObject p = list.getJSONObject(i);
                result.add(new Journey.Place(p.getString("name"),p.getDouble("lat"),p.getDouble("lon"),
                        p.getInt("radius"),p.getBoolean("private"),p.optBoolean("block",false)));
            }
        } catch (JSONException e) {
            throw new IllegalStateException("Check saved places before exporting",e);
        }
        return result;
    }
    static void save(Context context, List<Journey.Place> places) {
        prefs(context).edit().putString("places",placeJson(places)).apply();
    }
    static String placeJson(List<Journey.Place> places) {
        JSONArray list = new JSONArray();
        try {
            for (Journey.Place p : places) if (!p.home()) list.put(new JSONObject().put("name",p.name)
                    .put("lat",p.lat).put("lon",p.lon).put("radius",p.radius).put("private",p.hidden).put("block",p.block));
        } catch (JSONException e) { throw new IllegalArgumentException(e); }
        return list.toString();
    }
}
