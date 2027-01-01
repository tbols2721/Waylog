package app.waylog.tracker;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.View;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/** Deliberately separate, in-memory-only indoor survey. Never starts a service or requests GPS. */
public final class MotionSurveyActivity extends ProtectedSurveyActivity implements SensorEventListener {
    private static final int MOTION=41, EXPORT=42;
    private final MotionSurvey survey=new MotionSurvey();
    private SensorManager sensors;
    private Sensor step,rotation,pressure;
    private boolean visible,preview,recording,exporting;
    private double raw=Double.NaN;
    private long headingTime,stepTime;
    private EditText stride,facing,anchorX,anchorY,label;
    private TextView status,capabilities,start,stop,mark,reanchor,save,clear;
    private Plan plan;
    private Ui ui;

    @Override public void onCreate(Bundle saved) {
        Appearance.applyTheme(this);super.onCreate(saved);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        ui=new Ui(this);
        sensors=getSystemService(SensorManager.class);
        step=sensors.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR);
        rotation=sensors.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR);
        pressure=sensors.getDefaultSensor(Sensor.TYPE_PRESSURE);
        LinearLayout body=ui.stack(true);
        body.setPadding(ui.dp(16),ui.dp(20),ui.dp(16),ui.dp(24));
        body.setBackgroundColor(Ui.CLOUD);
        ScrollView page=new ScrollView(this);page.setFillViewport(true);page.addView(body);
        setContentView(page);
        page.setOnApplyWindowInsetsListener((view,insets)->{
            view.setPadding(insets.getSystemWindowInsetLeft(),insets.getSystemWindowInsetTop(),
                    insets.getSystemWindowInsetRight(),insets.getSystemWindowInsetBottom());return insets;
        });
        Appearance.bars(this,ui.dark,Ui.CLOUD);
        body.addView(ui.text("Spatial · Indoor motion beta",24,Ui.INK,true));
        body.addView(ui.text("Estimated relative path, not walls, a floor plan, or a GPS fix. Hold the phone flat with the top pointing along your walking direction. Clear the draft or export it before leaving.",15,Ui.MUTED,false));
        capabilities=ui.text("",14,Ui.MUTED,false);body.addView(capabilities);
        stride=input(body,"Stride in metres (0.2–1.5)","0.70");
        facing=input(body,"Facing in degrees (0 = plan up, 90 = right)","0");
        start=button(body,"Prepare survey",this::prepare);
        stop=button(body,"Stop survey",this::stopCapture);
        status=ui.text("Stopped",16,Ui.INK,true);body.addView(status);
        plan=new Plan();body.addView(plan,ui.row(280));
        label=input(body,"Landmark name","");
        mark=button(body,"Mark current point",()->{
            if (!survey.landmark(label.getText().toString())) notice("Enter a landmark of 1–80 characters.");
            label.setText("");refresh();
        });
        anchorX=input(body,"Anchor X metres","0");
        anchorY=input(body,"Anchor Y metres","0");
        reanchor=button(body,"Re-anchor at known point",()->{
            if (!recording || !fresh(SystemClock.elapsedRealtimeNanos()) ||
                !survey.anchor(number(anchorX),number(anchorY),raw,number(facing)))
                notice("Use known coordinates in metres and a current heading.");
            refresh();
        });
        save=button(body,"Export estimated local JSON",this::offerExport);
        clear=button(body,"Clear draft",()->new AlertDialog.Builder(this)
                .setTitle("Discard this indoor draft?").setMessage("This cannot remove any file you already exported.")
                .setPositiveButton("Discard",(d,w)->{stopCapture();survey.clear();refresh();})
                .setNegativeButton("Cancel",null).show());
        refresh();
    }
    private EditText input(LinearLayout body,String hint,String value) {
        EditText box=new EditText(this);box.setSingleLine(true);box.setHint(hint);
        box.setContentDescription(hint);box.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        box.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);box.setText(value);body.addView(box,ui.row(52));return box;
    }
    private TextView button(LinearLayout body,String title,Runnable run) {
        TextView b=ui.button(title,0,Ui.WHITE,Ui.INK);b.setOnClickListener(v->run.run());body.addView(b,ui.row(48));return b;
    }
    private double number(EditText box) {try {return Double.parseDouble(box.getText().toString());}catch(NumberFormatException invalid){return Double.NaN;}}
    private void notice(String text) {android.widget.Toast.makeText(this,text,android.widget.Toast.LENGTH_LONG).show();}
    boolean capturing() {return preview||recording;}
    int draftPoints() {return survey.path().size();}
    boolean readyForMotion() {return step!=null&&rotation!=null&&allowed();}
    private boolean allowed() {return Build.VERSION.SDK_INT<29 || checkSelfPermission(Manifest.permission.ACTIVITY_RECOGNITION)==PackageManager.PERMISSION_GRANTED;}
    private boolean gpsOff() {return ((WaylogApp)getApplication()).status==WaylogApp.Status.OFF;}
    private void prepare() {
        if (!visible || recording || !survey.path().isEmpty()) return;
        if (!gpsOff()) {notice("Stop GPS/smart tracking first.");return;}
        if (step==null||rotation==null) {notice("This phone lacks the required step detector or relative orientation sensor.");return;}
        if (!allowed()) {requestPermissions(new String[]{Manifest.permission.ACTIVITY_RECOGNITION},MOTION);return;}
        if (preview) {
            if (!fresh(SystemClock.elapsedRealtimeNanos())) {notice("Wait for a flat, current heading.");return;}
            if (!survey.start(number(stride),raw,number(facing))) {notice("Check stride and facing.");return;}
            if (!sensors.registerListener(this,step,SensorManager.SENSOR_DELAY_NORMAL)) {survey.clear();stopCapture();notice("Step detector could not start.");return;}
            if (pressure!=null) sensors.registerListener(this,pressure,SensorManager.SENSOR_DELAY_NORMAL);
            recording=true;preview=false;stepTime=0;refresh();return;
        }
        new AlertDialog.Builder(this).setTitle("Prepare a private indoor survey?")
            .setMessage("This separate mode may reveal rooms or movement at home. No GPS, camera, Bluetooth, or network is used by this survey. Your GPS Do Not Record settings stay unchanged. The draft exists only while this screen is open. A separate tap starts step recording.")
            .setNegativeButton("Cancel",null).setPositiveButton("Prepare",(d,w)->{
                if (!visible || !allowed() || !gpsOff())return;
                preview=sensors.registerListener(this,rotation,SensorManager.SENSOR_DELAY_GAME);
                if (!preview)notice("Orientation sensor could not start.");
                refresh();
            }).show();
    }
    @Override public void onRequestPermissionsResult(int request,String[] permissions,int[] results) {
        super.onRequestPermissionsResult(request,permissions,results);
        if(request==MOTION)afterSurveyReturn(()->completePermissionResult(request,permissions,results));
    }
    private void completePermissionResult(int request,String[] permissions,int[] results){
        if(request==MOTION) {notice(allowed()?"Motion permitted. Tap Prepare survey again.":"Motion permission denied. No survey started.");refresh();}
    }
    private boolean fresh(long now) {return Double.isFinite(raw)&&headingTime>0&&now>=headingTime&&now-headingTime<=1_500_000_000L;}
    private void stopCapture() {
        preview=recording=false;raw=Double.NaN;headingTime=0;
        if(sensors!=null)sensors.unregisterListener(this);
        if(status!=null)refresh();
    }
    @Override public void onResume() {super.onResume();visible=true;if(status!=null)refresh();}
    @Override public void onPause() {visible=false;stopCapture();super.onPause();}
    @Override public void onStop() {
        super.onStop();
        if (!exporting&&!surveyAuthPending()) {survey.clear();finish();}
    }
    @Override public void onDestroy() {stopCapture();survey.clear();super.onDestroy();}
    @Override public void onSensorChanged(SensorEvent e) {
        if(!visible||(!preview&&!recording))return;
        if(!gpsOff()||!allowed()){stopCapture();return;}
        if(e.sensor.getType()==Sensor.TYPE_GAME_ROTATION_VECTOR){
            if(e.values.length<3)return;
            float[] matrix=new float[9],orientation=new float[3];
            SensorManager.getRotationMatrixFromVector(matrix,e.values);SensorManager.getOrientation(matrix,orientation);
            raw=(Math.abs(orientation[1])<=Math.PI/3 && Math.abs(orientation[2])<=Math.PI/3)
                    ?Math.toDegrees(orientation[0]):Double.NaN;
            headingTime=e.timestamp;
        } else if(recording&&e.sensor.getType()==Sensor.TYPE_STEP_DETECTOR&&e.timestamp>stepTime) {
            stepTime=e.timestamp;survey.step(fresh(e.timestamp)?raw:Double.NaN);
            if(survey.full()){stopCapture();notice("Survey point limit reached. Export the draft.");}
            refresh();
        } else if(recording && e.sensor.getType()==Sensor.TYPE_PRESSURE && e.values.length>0) survey.pressure(e.values[0]);
    }
    @Override public void onAccuracyChanged(Sensor sensor,int accuracy) {
        if(sensor==rotation&&accuracy==SensorManager.SENSOR_STATUS_UNRELIABLE){raw=Double.NaN;headingTime=0;}
    }
    private void refresh() {
        if(status==null)return;
        PackageManager pm=getPackageManager();
        capabilities.setText("Step detector: "+yes(step!=null)+" · Relative rotation: "+yes(rotation!=null)+" · Barometer: "+yes(pressure!=null)+
                "\nBLE: "+yes(pm.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE))+" · Wi-Fi RTT: "+yes(pm.hasSystemFeature("android.hardware.wifi.rtt"))+
                " · UWB: "+yes(pm.hasSystemFeature("android.hardware.uwb"))+" (availability only; no scans)");
        MotionSurvey.Point p=survey.latest();
        status.setText((recording?"Recording estimated path":preview?"Ready when heading is flat":"Stopped")+
                (p==null?"":" · "+survey.path().size()+" points\n"+String.format(Locale.US,"X %.1f m · Y %.1f m · Drift allowance %.1f m",p.x,p.y,p.uncertainty)+
                    (Double.isFinite(p.z)?String.format(Locale.US," · Relative height %.1f m",p.z):"")));
        start.setText(preview?"Start survey":"Prepare survey");
        start.setEnabled(!recording&&p==null&&!exporting);stop.setEnabled(preview||recording);
        mark.setEnabled(recording&&p!=null);reanchor.setEnabled(recording&&!survey.full());
        save.setEnabled(!recording&&!preview&&p!=null&&!exporting);clear.setEnabled(p!=null&&!exporting);
        stride.setEnabled(!recording&&p==null);plan.invalidate();
    }
    private static String yes(boolean value){return value?"yes":"no";}
    private void offerExport() {
        if(recording||preview||survey.latest()==null||exporting)return;
        new AlertDialog.Builder(this).setTitle("Export sensitive indoor geometry?")
                .setMessage("This local JSON contains relative estimated positions and any landmarks. A document provider can store or sync a file outside Waylog. Choose where to save it. No export is automatic.")
                .setNegativeButton("Cancel",null).setPositiveButton("Choose file",(d,w)->{
                    exporting=true;refresh();
                    Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                            .setType("application/json").putExtra(Intent.EXTRA_TITLE,"waylog-spatial-estimate.json");
                    try{startActivityForResult(i,EXPORT);}catch(RuntimeException unavailable){exporting=false;refresh();notice("No document provider available.");}
                }).show();
    }
    @Override protected void onActivityResult(int request,int result,Intent data) {
        super.onActivityResult(request,result,data);
        if(request==EXPORT)afterSurveyReturn(()->completeExportResult(request,result,data));
    }
    private void completeExportResult(int request,int result,Intent data){
        if(request!=EXPORT || !exporting)return;
        try {
            if(result==RESULT_OK&&data!=null&&data.getData()!=null&&survey.latest()!=null){
                JSONObject doc=document(survey);
                try(OutputStream out=getContentResolver().openOutputStream(data.getData(),"wt")){
                    if(out==null)throw new java.io.IOException("No output stream");
                    out.write(doc.toString(2).getBytes(StandardCharsets.UTF_8));
                }
                notice("Estimated local geometry saved.");
            }
        } catch(Exception error){notice("Export failed. Check destination.");}
        finally {exporting=false;survey.clear();finish();}
    }
    static JSONObject document(MotionSurvey survey)throws org.json.JSONException {
        JSONObject doc=new JSONObject().put("schema","waylog-spatial-estimate-v1").put("units","metres")
            .put("coordinateFrame","arbitrary local XY metres: origin at user start (0,0), +Y up, +X right; relative barometric Z if available")
            .put("warning","Dead-reckoned path estimates only; no wall geometry or calibrated confidence bounds. Unknown movement can occur at segment breaks.");
        JSONArray points=new JSONArray(),marks=new JSONArray();
        for(MotionSurvey.Point p:survey.path())points.put(json(p));
        for(MotionSurvey.Landmark m:survey.landmarks())marks.put(json(m.point).put("label",m.label));
        doc.put("points",points).put("landmarks",marks);
        return doc;
    }
    private static JSONObject json(MotionSurvey.Point p)throws org.json.JSONException {
        return new JSONObject().put("x",p.x).put("y",p.y).put("relativeHeight",Double.isFinite(p.z)?p.z:JSONObject.NULL)
                .put("driftAllowance",p.uncertainty).put("segmentStart",p.starts);
    }
    private final class Plan extends View {
        private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        Plan(){super(MotionSurveyActivity.this);setContentDescription("Relative indoor path estimate");}
        @Override protected void onDraw(Canvas c){
            super.onDraw(c);c.drawColor(Ui.WHITE);
            if(survey.latest()==null)return;
            double minX=0,maxX=0,minY=0,maxY=0;
            for(MotionSurvey.Point p:survey.path()){minX=Math.min(minX,p.x);maxX=Math.max(maxX,p.x);minY=Math.min(minY,p.y);maxY=Math.max(maxY,p.y);}
            final double scale=Math.min((getWidth()-48.0)/Math.max(1,maxX-minX),(getHeight()-48.0)/Math.max(1,maxY-minY));
            if(scale<=0)return;
            final double ox=getWidth()/2.0-scale*(minX+maxX)/2,oy=getHeight()/2.0+scale*(minY+maxY)/2;
            paint.setColor(Ui.BLUE);paint.setStrokeWidth(ui.dp(3));MotionSurvey.Point last=null;
            for(MotionSurvey.Point p:survey.path()){
                if(last!=null&&!p.starts)c.drawLine((float)(ox+last.x*scale),(float)(oy-last.y*scale),(float)(ox+p.x*scale),(float)(oy-p.y*scale),paint);
                if(p.starts)c.drawCircle((float)(ox+p.x*scale),(float)(oy-p.y*scale),ui.dp(4),paint);
                last=p;
            }
            paint.setTextSize(ui.dp(13));paint.setColor(Ui.INK);
            for(MotionSurvey.Landmark m:survey.landmarks()){
                float x=(float)(ox+m.point.x*scale),y=(float)(oy-m.point.y*scale);
                c.drawCircle(x,y,ui.dp(4),paint);c.drawText(m.label,x+ui.dp(5),y-ui.dp(3),paint);
            }
            paint.setColor(Ui.GREEN);c.drawCircle((float)(ox+last.x*scale),(float)(oy-last.y*scale),ui.dp(5),paint);
        }
    }
}
