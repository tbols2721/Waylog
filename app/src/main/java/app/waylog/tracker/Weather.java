package app.waylog.tracker;

import java.io.*;
import java.net.URL;
import java.time.*;
import java.util.Locale;
import javax.net.ssl.HttpsURLConnection;
import org.json.*;

final class Weather {
    final String area,day;
    final boolean archive;
    final long start;
    Weather(Track.Fix p,long when,long now) {
        area=String.format(Locale.US,"latitude=%.1f&longitude=%.1f",p.lat,p.lon);
        LocalDate date=Instant.ofEpochMilli(when).atZone(ZoneOffset.UTC).toLocalDate();
        day=date.toString();start=date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli();
        archive=date.isBefore(Instant.ofEpochMilli(now).atZone(ZoneOffset.UTC).toLocalDate().minusDays(7));
    }
    String url() {
        return (archive?"https://archive-api.open-meteo.com/v1/archive?":"https://api.open-meteo.com/v1/forecast?")+
                area+"&start_date="+day+"&end_date="+day+"&timezone=GMT&timeformat=unixtime"+
                "&hourly=temperature_2m,apparent_temperature,weather_code,relative_humidity_2m,precipitation,wind_speed_10m";
    }
    static final class Hour {
        long time;
        int code;
        double temp,feels,rain,humidity,wind;
        String conditions() {
            return switch(code) {
                case 0 -> "Clear";
                case 1 -> "Mainly clear";
                case 2 -> "Partly cloudy";
                case 3 -> "Overcast";
                case 45,48 -> "Fog";
                case 51,53,55 -> "Drizzle";
                case 56,57 -> "Freezing drizzle";
                case 61,63,65 -> "Rain";
                case 66,67 -> "Freezing rain";
                case 71,73,75,77 -> "Snow";
                case 80,81,82 -> "Rain showers";
                case 85,86 -> "Snow showers";
                case 95,96,99 -> "Thunderstorm";
                default -> "Conditions unavailable";
            };
        }
        static String quantity(double v,String suffix,int precision) {
            if (!Double.isFinite(v)) return "—";
            return String.format(Locale.getDefault(),"%."+precision+"f",v)+suffix;
        }
        String degrees(double value,boolean us) {return quantity(us?value*1.8+32:value,us?"°F":"°C",0);}
        String rain(boolean us) {return quantity(us?rain/25.4:rain,us?" in":" mm",us?2:1);}
        String wind(boolean us) {return quantity(us?wind/1.609344:wind,us?" mph":" km/h",0);}
    }
    static Hour[] parse(String text) throws JSONException {
        JSONObject hours=new JSONObject(text).getJSONObject("hourly");
        JSONArray times=hours.getJSONArray("time");
        if (times.length()!=24) throw new JSONException("Missing hours");
        Hour[] results=new Hour[24];
        for (int i=0;i<24;i++) {
            Hour h=results[i]=new Hour();
            h.time=times.getLong(i)*1000;
            h.temp=hours.getJSONArray("temperature_2m").optDouble(i,Double.NaN);
            h.feels=hours.getJSONArray("apparent_temperature").optDouble(i,Double.NaN);
            h.code=hours.getJSONArray("weather_code").optInt(i,-1);
            h.rain=hours.getJSONArray("precipitation").optDouble(i,Double.NaN);
            h.humidity=hours.getJSONArray("relative_humidity_2m").optDouble(i,Double.NaN);
            h.wind=hours.getJSONArray("wind_speed_10m").optDouble(i,Double.NaN);
        }
        return results;
    }
    Hour[] load() throws IOException,JSONException {
        HttpsURLConnection c=(HttpsURLConnection)new URL(url()).openConnection();
        c.setConnectTimeout(6000);c.setReadTimeout(9000);c.setUseCaches(false);c.setInstanceFollowRedirects(false);
        try {
            if (c.getResponseCode()!=200) throw new IOException();
            try (InputStream in=c.getInputStream(); ByteArrayOutputStream body=new ByteArrayOutputStream()) {
                byte[] buffer=new byte[4096];
                for (int n;(n=in.read(buffer))!=-1;) {
                    if (body.size()+n>131072) throw new IOException();
                    body.write(buffer,0,n);
                }
                return parse(body.toString("UTF-8"));
            }
        } finally {c.disconnect();}
    }
}
