package app.waylog.tracker;

import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import androidx.biometric.BiometricManager;
import androidx.biometric.BiometricPrompt;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.FragmentActivity;

/** Gate private survey UI and external results separately from the launcher activity. */
abstract class ProtectedSurveyActivity extends FragmentActivity {
    private static final int METHODS=BiometricManager.Authenticators.BIOMETRIC_WEAK |
            BiometricManager.Authenticators.DEVICE_CREDENTIAL;
    private View privateView;
    private Button unlock;
    private boolean locked, prompting, resumed, verified;
    private Runnable pending;
    private BiometricPrompt auth;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        locked=enabled();
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        auth=new BiometricPrompt(this,ContextCompat.getMainExecutor(this),new BiometricPrompt.AuthenticationCallback(){
            @Override public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult result){
                // Never trust a callback belonging to a destroyed/recreated instance.
                if(!prompting||isFinishing()||isDestroyed())return;
                prompting=false;verified=true;completeIfReady();
            }
            @Override public void onAuthenticationError(int code,CharSequence error){
                prompting=false;verified=false;pending=null;
                if(!isFinishing())finish(); // A denied export must not remain queued for retry.
            }
        });
    }
    private boolean enabled(){return Prefs.prefs(this).getBoolean("lock",false);}
    @Override public void setContentView(View view){
        privateView=view;FrameLayout container=new FrameLayout(this);
        container.addView(view,new FrameLayout.LayoutParams(-1,-1));
        unlock=new Button(this);unlock.setText("Unlock Waylog");
        unlock.setOnClickListener(v->requestUnlock());
        container.addView(unlock,new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,Gravity.CENTER));
        paint();super.setContentView(container);
    }
    private void paint(){
        if(privateView!=null)privateView.setVisibility(locked?View.INVISIBLE:View.VISIBLE);
        if(unlock!=null)unlock.setVisibility(locked?View.VISIBLE:View.GONE);
    }
    private void requestUnlock(){
        if(!locked||prompting||!resumed||!hasWindowFocus()||isFinishing()||isDestroyed())return;
        if(BiometricManager.from(this).canAuthenticate(METHODS)!=BiometricManager.BIOMETRIC_SUCCESS){
            pending=null;finish();return;
        }
        prompting=true;
        auth.authenticate(new BiometricPrompt.PromptInfo.Builder().setTitle("Unlock Waylog")
                .setAllowedAuthenticators(METHODS).build());
    }
    private void completeIfReady(){
        if(!verified||!resumed||!hasWindowFocus()||isFinishing()||isDestroyed())return;
        verified=false;locked=false;paint();
        Runnable once=pending;pending=null;if(once!=null)once.run();
    }
    /** Cancel, process death and authentication failure never open a selected provider. */
    final void afterSurveyReturn(Runnable action){
        if(isFinishing()||isDestroyed())return;
        if(!enabled()){action.run();return;}
        verified=false;locked=true;pending=action;paint();
    }
    final boolean surveyAuthPending(){return prompting;}
    @Override protected void onResume(){super.onResume();resumed=true;completeIfReady();}
    @Override public void onWindowFocusChanged(boolean focused){
        super.onWindowFocusChanged(focused);if(focused)completeIfReady();
    }
    @Override protected void onPause(){resumed=false;super.onPause();}
    @Override protected void onStop(){
        if(enabled()){locked=true;verified=false;paint();}
        super.onStop();
    }
    @Override protected void onDestroy(){pending=null;verified=false;prompting=false;super.onDestroy();}
}
