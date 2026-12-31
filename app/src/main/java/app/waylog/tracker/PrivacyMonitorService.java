package app.waylog.tracker;

import android.app.*;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;

/** Explicit user-visible continuous passive observation. Never sticky, never boot-restored. */
public final class PrivacyMonitorService extends Service {
    static final String START="app.waylog.tracker.NEARBY_START",STOP="app.waylog.tracker.NEARBY_STOP";
    static final int NOTIFICATION=87;
    static final String CHANNEL="privacy_monitor";
    private static volatile PrivacyMonitorService current;
    private static boolean authorized;
    private static String state="Continuous monitoring is off.";
    private PassiveNearbyMonitor monitor;
    static PrivacyMonitorService current(){return current;}
    static String state(){return state;}
    static void authorize(){authorized=true;state="Starting continuous monitoring";}
    static void cancelAuthorization(){authorized=false;state="Continuous monitoring unavailable; observations cleared."; }
    static boolean canNotify(Context c){
        NotificationManager manager=c.getSystemService(NotificationManager.class);
        NotificationChannel channel=manager==null?null:manager.getNotificationChannel(CHANNEL);
        return manager!=null&&manager.areNotificationsEnabled()&&(channel==null||channel.getImportance()!=NotificationManager.IMPORTANCE_NONE);
    }
    @Override public void onCreate(){
        super.onCreate();
        NotificationManager manager=getSystemService(NotificationManager.class);
        manager.createNotificationChannel(new NotificationChannel(CHANNEL,"Nearby awareness",NotificationManager.IMPORTANCE_LOW));
    }
    @Override public int onStartCommand(Intent intent,int flags,int id){
        if(intent!=null&&STOP.equals(intent.getAction())){stop();return START_NOT_STICKY;}
        if(monitor!=null){authorized=false;return START_NOT_STICKY;}
        boolean consent=authorized;authorized=false;
        if(intent==null||!START.equals(intent.getAction())||!consent
                ||PassiveNearbyMonitor.missing(this,true).length!=0||!PassiveNearbyMonitor.locationEnabled(this)||!canNotify(this)){
            stop();return START_NOT_STICKY;
        }
        try{
            PendingIntent open=PendingIntent.getActivity(this,0,new Intent(this,PrivacyMonitorActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),PendingIntent.FLAG_IMMUTABLE);
            PendingIntent stop=PendingIntent.getService(this,1,new Intent(this,PrivacyMonitorService.class)
                    .setAction(STOP),PendingIntent.FLAG_IMMUTABLE);
            Notification notification=new Notification.Builder(this,CHANNEL).setSmallIcon(R.drawable.ic_shield)
                    .setContentTitle("Waylog monitoring is on").setContentText("Tap to review or stop")
                    .setVisibility(Notification.VISIBILITY_SECRET).setDeleteIntent(stop)
                    .setContentIntent(open).setOnlyAlertOnce(true).setOngoing(true).setShowWhen(false)
                    .addAction(new Notification.Action.Builder(null,"Stop nearby awareness",stop).build()).build();
            // Android treats radio scan results as location-sensitive. The foreground location
            // type maintains the visible-start while-in-use permission; no coordinate API is called.
            if(Build.VERSION.SDK_INT>=29)startForeground(NOTIFICATION,notification,ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION);
            else startForeground(NOTIFICATION,notification);
            monitor=new PassiveNearbyMonitor(this,true,this::stop);
            if(!monitor.start()){stop();return START_NOT_STICKY;}
            current=this;state="Continuous monitoring active";
        }catch(RuntimeException unavailable){stop();}
        return START_NOT_STICKY;
    }
    PassiveNearbyMonitor monitor(){return monitor;}
    private void cleanup(){
        authorized=false;state="Continuous monitoring stopped or unavailable; observations cleared.";
        if(monitor!=null)monitor.stop(false);monitor=null;
        if(current==this)current=null;
        stopForeground(STOP_FOREGROUND_REMOVE);
    }
    void stop(){cleanup();stopSelf();}
    @Override public void onDestroy(){cleanup();super.onDestroy();}
    @Override public IBinder onBind(Intent intent){return null;}
}
