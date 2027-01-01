package app.waylog.tracker;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.net.Uri;
import android.os.Bundle;
import android.text.SpannableString;
import android.text.method.LinkMovementMethod;
import android.text.style.URLSpan;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.google.ar.core.ArCoreApk;

import java.io.BufferedWriter;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Collections;

/** Separate, private, opt-in depth scanning activity. It never starts or joins GPS history. */
public final class SpatialActivity extends ProtectedSurveyActivity {
    static final int CAMERA_REQUEST=412;
    private static final int EXPORT_REQUEST=413;
    private Button start, stop, export, discard, viewMode;
    private TextView status;
    private Preview preview;
    private SpatialScanner scanner;
    private List<SpatialCloud.Point> points=Collections.emptyList(), pendingExport=Collections.emptyList();
    private boolean foreground, installRequested, exporting;
    private boolean discardOnEnd;

    @Override public void onCreate(Bundle saved) {
        Appearance.applyTheme(this);
        super.onCreate(saved);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        ScrollView scroll=new ScrollView(this); scroll.setFillViewport(true);
        LinearLayout column=new LinearLayout(this); column.setOrientation(LinearLayout.VERTICAL);
        int pad=(int)(16*getResources().getDisplayMetrics().density); column.setPadding(pad,pad,pad,pad); scroll.addView(column);
        scroll.setOnApplyWindowInsetsListener((v,insets)->{column.setPadding(pad+insets.getSystemWindowInsetLeft(),pad+insets.getSystemWindowInsetTop(),pad+insets.getSystemWindowInsetRight(),pad+insets.getSystemWindowInsetBottom());return insets;});
        TextView title=text("Waylog Spatial beta",22); column.addView(title);
        column.addView(text("Camera depth scan • local approximate point cloud, not a finished mesh or surveying tool. Look where you walk; scan slowly with permission from others.",15));
        TextView notice=text("This application runs on Google Play Services for AR (ARCore), provided by Google and governed by the Google Privacy Policy. Google collects account/device identifiers, diagnostics and AR usage data. Waylog does not save camera images/video or upload geometry. No GPS, Home address, geospatial or cloud anchors are used. The scan is separate from your trips. Exported room geometry is sensitive.",14);
        String noticeString=notice.getText().toString(); SpannableString links=new SpannableString(noticeString);
        String linkText="Google Privacy Policy"; int at=noticeString.indexOf(linkText); links.setSpan(new URLSpan("https://policies.google.com/privacy"),at,at+linkText.length(),0);
        linkText="Google Play Services for AR"; at=noticeString.indexOf(linkText); links.setSpan(new URLSpan("https://play.google.com/store/apps/details?id=com.google.ar.core"),at,at+linkText.length(),0);
        notice.setText(links); notice.setMovementMethod(LinkMovementMethod.getInstance()); column.addView(notice);
        column.addView(text("No camera preview is saved or shown. The preview below contains depth geometry only. Stop GPS recording before scanning. A scan is discarded if you leave this screen, except during the explicit file export picker.",14));
        status=text("Camera off. Review the privacy notice, then choose Start camera scan.",15); column.addView(status);
        preview=new Preview(); column.addView(preview,new LinearLayout.LayoutParams(-1,(int)(300*getResources().getDisplayMetrics().density)));
        viewMode=button(column,"Switch to angled view",()->{preview.angled=!preview.angled;viewMode.setText(preview.angled?"Switch to top-down view":"Switch to angled view");preview.invalidate();});
        start=button(column,"Start camera scan",this::consent);
        stop=button(column,"Stop camera scan",()->{if(scanner!=null){status.setText("Stopping camera…");stop.setEnabled(false);scanner.stop(false);}});
        discard=button(column,"Discard scan",()->{discardOnEnd=true;if(scanner!=null)scanner.stop(true);clearPoints();status.setText("Scan discarded. Camera off or stopping.");refresh();});
        export=button(column,"Export point cloud (.ply)",this::confirmExport);
        button(column,"Back to Waylog",this::finish);
        setContentView(scroll); Appearance.bars(this,Appearance.dark(this),Appearance.dark(this)?0xff1c2430:Color.WHITE); refresh();
    }
    private TextView text(String s,int size){TextView v=new TextView(this);v.setText(s);v.setTextSize(size);v.setPadding(0,5,0,8);return v;}
    private Button button(LinearLayout column,String name,Runnable click){Button b=new Button(this);b.setText(name);b.setOnClickListener(v->click.run());column.addView(b);return b;}
    @Override protected void onResume(){super.onResume();foreground=true;refresh();}
    @Override protected void onPause(){
        foreground=false; discardOnEnd=true;
        if(scanner!=null) scanner.stop(true);
        clearPoints();
        if(!exporting) pendingExport=Collections.emptyList();
        status.setText("Camera off or stopping. Start explicitly to scan again.");
        super.onPause();
    }
    @Override protected void onDestroy(){if(scanner!=null)scanner.stop(true);pendingExport=Collections.emptyList();super.onDestroy();}
    private boolean gpsOff(){return ((WaylogApp)getApplication()).status==WaylogApp.Status.OFF&&!Prefs.prefs(this).getBoolean("active",false);}
    private void consent(){
        if(!foreground||scanner!=null)return;
        if(!gpsOff()){status.setText("Stop GPS recording before starting a camera scan.");return;}
        new AlertDialog.Builder(this).setTitle("Start a private camera scan?")
                .setMessage("Camera and motion sensors will be used for ARCore depth tracking. Google collects the diagnostics and usage data described above. Waylog keeps approximate room geometry in memory only, until you discard it or explicitly export it. Camera use stops when you leave. Continue?")
                .setNegativeButton("Cancel",null).setPositiveButton("Continue",(d,w)->checkSupport()).show();
    }
    private void checkSupport(){
        if(!foreground||!gpsOff()||scanner!=null)return;
        if(!getPackageManager().hasSystemFeature(PackageManager.FEATURE_CAMERA)){
            status.setText("Rear camera unavailable. Use motion mapping instead.");return;
        }
        try {
            ArCoreApk ar=ArCoreApk.getInstance(); ArCoreApk.Availability availability=ar.checkAvailability(this);
            if(availability.isTransient()){status.setText("Checking ARCore availability. Wait a moment and tap Start camera scan again.");return;}
            if(!availability.isSupported()){status.setText("ARCore is unsupported or unavailable on this device. Use motion mapping instead.");return;}
            if(ar.requestInstall(this,!installRequested)==ArCoreApk.InstallStatus.INSTALL_REQUESTED){
                installRequested=true;status.setText("Complete the ARCore installation/update, then tap Start camera scan again.");return;
            }
            if(checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED){
                requestPermissions(new String[]{Manifest.permission.CAMERA},CAMERA_REQUEST);return;
            }
            launchScanner();
        } catch(Exception|LinkageError ex){status.setText("ARCore installation or availability check did not complete. Camera remains off. Use motion mapping or retry later.");}
    }
    @Override public void onRequestPermissionsResult(int request,String[] permissions,int[] grants){
        super.onRequestPermissionsResult(request,permissions,grants);
        if(request==CAMERA_REQUEST)afterSurveyReturn(()->completePermissionResult(request,permissions,grants));
    }
    private void completePermissionResult(int request,String[] permissions,int[] grants){
        if(request==CAMERA_REQUEST) status.setText(grants.length>0&&grants[0]==PackageManager.PERMISSION_GRANTED
                ?"Camera permission granted. Tap Start camera scan again to explicitly activate it.":"Camera permission denied. Camera remains off; use motion mapping instead.");
    }
    private void launchScanner(){
        if(!foreground||scanner!=null||!gpsOff()||checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED)return;
        clearPoints();discardOnEnd=false;
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        scanner=new SpatialScanner(this,()->gpsOff()&&checkSelfPermission(Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED,new SpatialScanner.Listener(){
            @Override public void preview(String message,List<SpatialCloud.Point> data){runOnUiThread(()->{if(foreground&&!discardOnEnd&&!isFinishing()&&!isDestroyed()){points=data;showPoints(message);}});}
            @Override public void ended(String message,List<SpatialCloud.Point> data){runOnUiThread(()->{
                scanner=null;getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                if(!isDestroyed()&&!isFinishing()){points=foreground&&!discardOnEnd?data:Collections.emptyList();showPoints(message);refresh();}
            });}
        });
        status.setText("Starting camera/depth. Wait for the first valid points…");refresh();scanner.start();
    }
    private void showPoints(String message){status.setText(message+"\n"+points.size()+" / "+SpatialCloud.MAX_POINTS+" points • approximate local metres");preview.invalidate();}
    private void clearPoints(){points=Collections.emptyList();if(preview!=null)preview.invalidate();}
    private void refresh(){if(start==null)return;start.setEnabled(scanner==null&&!exporting);stop.setEnabled(scanner!=null&&!discardOnEnd);export.setEnabled(scanner==null&&!points.isEmpty()&&!exporting);discard.setEnabled(scanner!=null||!points.isEmpty());}
    private void confirmExport(){
        if(scanner!=null||points.isEmpty()||exporting)return;
        new AlertDialog.Builder(this).setTitle("Export approximate indoor geometry?")
                .setMessage("A PLY file contains local coordinates and depth confidence, not images or GPS. It may reveal the layout of the space. Choose a local Files folder you control. Other apps or cloud-backed folders may copy the file.")
                .setNegativeButton("Cancel",null).setPositiveButton("Choose file",(d,w)->{
                    pendingExport=points;exporting=true;refresh();
                    Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/octet-stream");
                    i.putExtra(Intent.EXTRA_TITLE,"waylog-spatial.ply");i.putExtra(Intent.EXTRA_LOCAL_ONLY,true);
                    try{startActivityForResult(i,EXPORT_REQUEST);}catch(RuntimeException ex){exporting=false;pendingExport=Collections.emptyList();status.setText("No local file picker available.");refresh();}
                }).show();
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request==EXPORT_REQUEST)afterSurveyReturn(()->completeExportResult(request,result,data));
    }
    private void completeExportResult(int request,int result,Intent data){if(request!=EXPORT_REQUEST)return;
        List<SpatialCloud.Point> chosen=pendingExport;pendingExport=Collections.emptyList();exporting=false;refresh();
        if(result!=RESULT_OK||data==null||data.getData()==null||chosen.isEmpty()){status.setText("Export cancelled. No scan retained.");return;}
        Uri uri=data.getData();
        ((WaylogApp)getApplication()).exports.execute(()->{
            String message;
            try(OutputStream stream=getContentResolver().openOutputStream(uri,"wt")){
                if(stream==null)throw new java.io.IOException("Missing output stream");
                try(BufferedWriter writer=new BufferedWriter(new OutputStreamWriter(stream,StandardCharsets.UTF_8))){SpatialCloud.writePly(writer,chosen);}
                message="PLY export written: "+chosen.size()+" points.";
            }catch(Exception ex){message="Export could not finish. Check the selected file; it may be incomplete.";}
            final String resultMessage=message;runOnUiThread(()->{if(!isDestroyed())status.setText(resultMessage);});
        });
    }
    private final class Preview extends View {
        private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);boolean angled;
        Preview(){super(SpatialActivity.this);setContentDescription("Approximate geometry point-cloud preview");}
        @Override protected void onDraw(Canvas c){
            super.onDraw(c);c.drawColor(0xff101923);float w=getWidth(),h=getHeight();
            paint.setColor(0xffadcbdc);paint.setTextSize(14*getResources().getDisplayMetrics().scaledDensity);
            c.drawText(angled?"Angled view · local metres":"Top down · local metres",12,24,paint);
            if(points.isEmpty()){c.drawText("No depth points yet",12,h/2,paint);return;}
            float extent=1;
            for(SpatialCloud.Point p:points)extent=Math.max(extent,Math.max(Math.abs(p.x()),Math.abs(angled?p.z()*.65f-p.y()*.75f:p.z())));
            float scale=Math.min(w-24,h-64)/(2*extent+0.5f),ox=w/2,oy=h/2+12;
            paint.setColor(0xff3d576c);paint.setStrokeWidth(1);c.drawLine(ox,36,ox,h-12,paint);c.drawLine(12,oy,w-12,oy,paint);
            paint.setStrokeWidth(2);paint.setStyle(Paint.Style.STROKE);
            for(SpatialCloud.Point p:points){float y=angled?p.z()*.65f-p.y()*.75f:p.z();int light=Math.max(80,Math.min(255,p.confidence()));paint.setColor(Color.rgb(48,light,190));c.drawPoint(ox+p.x()*scale,oy+y*scale,paint);}
            paint.setStyle(Paint.Style.FILL);paint.setColor(0xffadcbdc);c.drawLine(12,h-12,12+scale,h-12,paint);c.drawText("1 m",16,h-18,paint);
        }
    }
}
