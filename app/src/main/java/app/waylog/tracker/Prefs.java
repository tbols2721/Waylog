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
    static int seconds(Context context) {
        SharedPreferences p = prefs(context);
        return p.getBoolean("adaptive",false) ? 5 :
                Math.max(p.getInt("seconds", 5), p.getBoolean("saver",false) ? 60 : 1);
    }
    static ArrayList<Journey.Place> places(Context context) {
        return parsePlaces(prefs(context).getString("places","[]"));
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
            for (Journey.Place p : places) list.put(new JSONObject().put("name",p.name)
                    .put("lat",p.lat).put("lon",p.lon).put("radius",p.radius).put("private",p.hidden).put("block",p.block));
        } catch (JSONException e) { throw new IllegalArgumentException(e); }
        return list.toString();
    }
}
