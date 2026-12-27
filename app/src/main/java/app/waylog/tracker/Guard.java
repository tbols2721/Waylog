package app.waylog.tracker;

import android.app.Dialog;
import android.view.View;
import android.view.WindowManager;
import android.widget.TextView;
import androidx.biometric.BiometricManager;
import androidx.biometric.BiometricPrompt;
import androidx.core.content.ContextCompat;
import java.util.ArrayList;

/** All history views live behind this gate. Recording and the notification can still be stopped. */
final class Guard {
    private static final int METHODS = BiometricManager.Authenticators.BIOMETRIC_WEAK |
            BiometricManager.Authenticators.DEVICE_CREDENTIAL;
    private final MainActivity a;
    private final ArrayList<Dialog> dialogs=new ArrayList<>();
    private final TextView unlock;
    private boolean locked, prompting;
    private final BiometricPrompt prompt;
    private Runnable after;
    private Runnable deferred;

    Guard(MainActivity a) {
        this.a=a;
        unlock=a.ui.button("Unlock Waylog",0,Ui.BLUE,Ui.WHITE);
        unlock.setOnClickListener(v->requireUnlock());
        prompt=new BiometricPrompt(a,ContextCompat.getMainExecutor(a),new BiometricPrompt.AuthenticationCallback() {
            @Override public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult result) {
                prompting=false;
                Runnable task=after;
                after=null;
                if (task!=null) task.run();
            }
            @Override public void onAuthenticationError(int code,CharSequence message) {
                prompting=false;
                after=null;
                a.app.message(message.toString());
            }
        });
        if (enabled()) cover();
    }
    boolean enabled() { return Prefs.prefs(a).getBoolean("lock",false); }
    boolean visible() { return !locked && !a.isDestroyed() && !a.isFinishing() && a.app.observer==a; }
    boolean show(Dialog dialog) {
        if (!visible()) return false;
        dialogs.removeIf(d->!d.isShowing());
        dialogs.add(dialog);
        if (enabled()) dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        return true;
    }
    private void cover() {
        locked=true;
        a.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        a.screen.root.setVisibility(View.INVISIBLE);
        if (unlock.getParent()==null) a.addContentView(unlock,new android.widget.FrameLayout.LayoutParams(
                a.ui.dp(200),a.ui.dp(56),android.view.Gravity.CENTER));
        unlock.setVisibility(View.VISIBLE);
    }
    void stop() {
        if (enabled()) {
            for (Dialog d:new ArrayList<>(dialogs)) d.dismiss();
            dialogs.clear();
            cover();
        }
    }
    void requireUnlock() {
        if (locked) auth(()->{
            locked=false;
            unlock.setVisibility(View.GONE);
            a.screen.root.setVisibility(View.VISIBLE);
            if (deferred!=null) { Runnable task=deferred; deferred=null; task.run(); }
        });
    }
    void afterUnlock(Runnable task) {
        if (locked) deferred=task;
        else task.run();
    }
    void toggle() {
        auth(()->{
            boolean value=!enabled();
            Prefs.prefs(a).edit().putBoolean("lock",value).apply();
            if (value) a.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
            else a.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SECURE);
            a.app.message(value ? "Waylog will lock when you leave" : "App lock off");
        });
    }
    private void auth(Runnable task) {
        if (prompting) return;
        if (BiometricManager.from(a).canAuthenticate(METHODS)!=BiometricManager.BIOMETRIC_SUCCESS) {
            a.app.message("Set up a fingerprint, face or screen lock in Android Settings first.");
            return;
        }
        after=task;
        prompting=true;
        prompt.authenticate(new BiometricPrompt.PromptInfo.Builder().setTitle("Unlock Waylog")
                .setAllowedAuthenticators(METHODS).build());
    }
}
