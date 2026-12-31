package app.waylog.tracker;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.os.VibratorManager;
import android.speech.tts.TextToSpeech;
import android.speech.tts.Voice;
import java.util.Locale;

/** Explicitly enabled audio/haptic progress. Never chooses a network-required voice. */
final class ProgressCoach {
    static final String VOICE="progress.voice", HAPTIC="progress.haptic", MINUTES="progress.minutes", METERS="progress.meters";
    private final Context context;
    private final SharedPreferences prefs;
    private final ProgressMilestones milestones=new ProgressMilestones();
    private volatile TextToSpeech speech;
    private volatile boolean ready;
    private volatile int generation;
    ProgressCoach(Context c){context=c;prefs=Prefs.prefs(c);}
    boolean enabled(){return (prefs.getBoolean(VOICE,false)||prefs.getBoolean(HAPTIC,false))&&(prefs.getInt(MINUTES,5)>0||prefs.getInt(METERS,1000)>0);}
    void start(){milestones.reset();silence();}
    void pause(){milestones.pause();silence();}
    void stop(){milestones.reset();silence();}
    private void silence(){
        TextToSpeech old=speech;speech=null;ready=false;generation++;
        if(old!=null)try{old.stop();old.shutdown();}catch(RuntimeException ignored){}
    }
    void accept(Track.Fix fix,long elapsed){
        if(!enabled()){pause();return;}
        if(prefs.getBoolean(VOICE,false)&&speech==null) {
            try{
                int request=++generation;
                speech=new TextToSpeech(context,status->{
                    if(request!=generation)return;
                    TextToSpeech engine=speech;
                    if(engine==null||status!=TextToSpeech.SUCCESS)return;
                    try{
                        java.util.Set<Voice> voices=engine.getVoices();
                        if(voices==null)return;
                        Voice local=voices.stream().filter(v->!v.isNetworkConnectionRequired())
                                .filter(v->v.getFeatures()==null||!v.getFeatures().contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED))
                                .filter(v->v.getLocale().getLanguage().equals(Locale.getDefault().getLanguage()))
                                .sorted(java.util.Comparator.comparing(Voice::getName)).findFirst().orElse(null);
                        boolean selected=local!=null&&engine.setVoice(local)==TextToSpeech.SUCCESS;
                        if(request==generation&&speech==engine)ready=selected;
                    }catch(RuntimeException unavailable){ready=false;}
                });
            }catch(RuntimeException unavailable){speech=null;ready=false;}
        }
        int min=prefs.getInt(MINUTES,5),m=prefs.getInt(METERS,1000);
        String progress=milestones.accept(fix,elapsed,min>=1&&min<=120?min:0,m>=100&&m<=50000?m:0);
        if(progress==null)return;
        if(ready&&speech!=null&&prefs.getBoolean(VOICE,false))
            try{speech.speak(progress,TextToSpeech.QUEUE_FLUSH,null,"waylog-progress-"+elapsed);}catch(RuntimeException ignored){}
        if(prefs.getBoolean(HAPTIC,false)){
            try{
                Vibrator v=Build.VERSION.SDK_INT>=31?context.getSystemService(VibratorManager.class).getDefaultVibrator():context.getSystemService(Vibrator.class);
                if(v!=null&&v.hasVibrator())v.vibrate(VibrationEffect.createOneShot(180,VibrationEffect.DEFAULT_AMPLITUDE));
            }catch(RuntimeException ignored){}
        }
    }
}
