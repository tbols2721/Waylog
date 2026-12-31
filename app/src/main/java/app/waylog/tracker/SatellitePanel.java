package app.waylog.tracker;

import android.Manifest;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.location.*;
import android.os.Build;
import android.view.View;
import android.widget.TextView;
import java.util.Locale;

final class SatellitePanel extends GnssStatus.Callback {
    private final MainActivity a;
    private final LocationManager gps;
    private Ui.Sheet s;
    private TextView summary, list;
    private GnssStatus status;
    private View plot;
    private boolean listening;
    SatellitePanel(MainActivity a) { this.a=a; gps=a.getSystemService(LocationManager.class); }
    void show() {
        s=a.ui.new Sheet("Satellite dashboard",a.field::show);
        summary=s.line("Waiting for live satellite readings…",true);
        plot=new View(a) {
            final Paint pen=new Paint(Paint.ANTI_ALIAS_FLAG);
            @Override protected void onDraw(Canvas canvas) {
                float x=getWidth()/2f,y=getHeight()/2f,r=Math.min(x,y)-a.ui.dp(21);
                pen.setStyle(Paint.Style.STROKE); pen.setStrokeWidth(a.ui.dp(1));pen.setColor(Ui.RULE);
                for (int i=1;i<=3;i++) canvas.drawCircle(x,y,r*i/3,pen);
                canvas.drawLine(x-r,y,x+r,y,pen);canvas.drawLine(x,y-r,x,y+r,pen);
                pen.setStyle(Paint.Style.FILL);pen.setColor(Ui.MUTED);
                pen.setTextAlign(Paint.Align.CENTER);pen.setTextSize(a.ui.dp(11));
                canvas.drawText("N",x,y-r-a.ui.dp(6),pen);canvas.drawText("S",x,y+r+a.ui.dp(14),pen);
                canvas.drawText("W",x-r-a.ui.dp(11),y,pen);canvas.drawText("E",x+r+a.ui.dp(11),y,pen);
                if (status==null) return;
                for (int i=0;i<status.getSatelliteCount();i++) {
                    double theta=Math.toRadians(status.getAzimuthDegrees(i));
                    double radius=r*(1-Math.max(0,status.getElevationDegrees(i))/90);
                    float cx=x+(float)(radius*Math.sin(theta)),cy=y-(float)(radius*Math.cos(theta));
                    pen.setColor(status.usedInFix(i)?Ui.BLUE:Ui.MUTED);
                    canvas.drawCircle(cx,cy,a.ui.dp(10),pen);
                    pen.setColor(Ui.WHITE);canvas.drawText(""+status.getSvid(i),cx,cy+a.ui.dp(4),pen);
                }
            }
        };
        s.content.addView(plot,a.ui.row(255));
        s.line("Colored satellites contribute to the fix. The center is overhead. Higher C/N₀ means stronger reported signal.",false);
        list=s.line("",false);
        s.dialog.setOnDismissListener(d->unregister());
        s.show();
        if (!s.dialog.isShowing()) return;
        if (a.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)!=PackageManager.PERMISSION_GRANTED ||
                a.app.status==WaylogApp.Status.OFF) {
            summary.setText("Start precise tracking, then reopen this panel.");return;
        }
        try {
            listening=Build.VERSION.SDK_INT>=30?gps.registerGnssStatusCallback(a.getMainExecutor(),this):
                    gps.registerGnssStatusCallback(this,a.app.main);
        } catch (RuntimeException ignored) { listening=false; }
        if (!listening) summary.setText("Satellite status is unavailable on this device.");
    }
    private void unregister() {
        if (listening) gps.unregisterGnssStatusCallback(this);
        listening=false;
    }
    void close() { unregister();s.dialog.dismiss(); }
    @Override public void onStopped() {
        status=null;plot.invalidate();summary.setText("GNSS stopped");list.setText("");
    }
    @Override public void onSatelliteStatusChanged(GnssStatus value) {
        if (!listening) return;
        status=value;
        int used=0;
        StringBuilder text=new StringBuilder();
        for (int i=0;i<value.getSatelliteCount();i++) {
            boolean active=value.usedInFix(i);
            if (active) used++;
            String name=switch(value.getConstellationType(i)){
                case GnssStatus.CONSTELLATION_UNKNOWN -> "Unknown";
                case GnssStatus.CONSTELLATION_GPS -> "GPS";
                case GnssStatus.CONSTELLATION_SBAS -> "SBAS";
                case GnssStatus.CONSTELLATION_GLONASS -> "GLONASS";
                case GnssStatus.CONSTELLATION_QZSS -> "QZSS";
                case GnssStatus.CONSTELLATION_BEIDOU -> "BeiDou";
                case GnssStatus.CONSTELLATION_GALILEO -> "Galileo";
                case GnssStatus.CONSTELLATION_IRNSS -> "NavIC";
                default -> "GNSS";
            };
            text.append(String.format(Locale.getDefault(),"%s %s %d    %.1f dB-Hz    %.0f° elevation%n",
                    active?"●":"○",name,value.getSvid(i),value.getCn0DbHz(i),value.getElevationDegrees(i)));
        }
        float accuracy=a.app.power.accuracy;
        String info=value.getSatelliteCount()+" visible · "+used+" in fix"+
                (Float.isFinite(accuracy)?" · ±"+Units.current().height(accuracy):"");
        summary.setText(info);list.setText(text);plot.invalidate();
    }
}
