package app.waylog.tracker;

import android.content.SharedPreferences;

/** A named sampling choice. Never starts a foreground service or changes privacy rules. */
enum RecordingProfiles {
    WALK("Walking",10,false), DRIVE("Driving",3,false), TRAVEL("Travel",15,true);
    final String title;
    private final int defaultSeconds;
    private final boolean defaultAdaptive;
    RecordingProfiles(String title,int seconds,boolean adaptive) {
        this.title=title; defaultSeconds=seconds; defaultAdaptive=adaptive;
    }
    private String key() {return "recordingProfile."+name()+".";}
    int seconds(SharedPreferences p) {
        int n=p.getInt(key()+"seconds",defaultSeconds);
        return n>=1 && n<=Prefs.MAX_SECONDS?n:defaultSeconds;
    }
    boolean adaptive(SharedPreferences p) { return p.getBoolean(key()+"adaptive",defaultAdaptive); }
    boolean saver(SharedPreferences p) { return p.getBoolean(key()+"saver",false); }
    String label(SharedPreferences p) {
        return adaptive(p)?"Adaptive sampling":PowerLog.label(Math.max(seconds(p),saver(p)?60:1))+" · Fixed";
    }
    void capture(SharedPreferences p) {
        p.edit().putInt(key()+"seconds",Prefs.fixedSeconds(p)).putBoolean(key()+"adaptive",p.getBoolean("adaptive",false))
                .putBoolean(key()+"saver",p.getBoolean("saver",false)).apply();
    }
    void apply(SharedPreferences p) {
        p.edit().putInt("seconds",seconds(p)).putBoolean("adaptive",adaptive(p)).putBoolean("saver",saver(p)).apply();
    }
    static void show(MainActivity a) {
        var p=Prefs.prefs(a);
        Ui.Sheet s=a.ui.new Sheet("Recording profiles",a.power::show);
        s.line("Choose a profile before recording. Profiles change GPS sampling only. Privacy and start/stop controls stay unchanged.",false);
        for(RecordingProfiles profile:values()) s.option(profile.title,profile.label(p),0,false,()->{
            Ui.Sheet detail=a.ui.new Sheet(profile.title,()->show(a));
            detail.line(profile.label(p),true);
            detail.option("Use this profile","Applies when tracking is stopped",0,false,()->{
                if(a.app.status!=WaylogApp.Status.OFF || p.getBoolean("active",false)) {
                    a.app.message("Stop recording before changing profiles."); return;
                }
                profile.apply(p);
                a.onStateChanged();
                a.app.message(profile.title+" profile applied. Tracking is off.");
            });
            detail.option("Save current sampling here","Replace the stored interval and sampling mode for this profile",0,false,()->{
                profile.capture(p); a.app.message(profile.title+" profile saved");
            });
            detail.show();
        });
        s.show();
    }
}
