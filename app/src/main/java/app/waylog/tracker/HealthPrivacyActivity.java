package app.waylog.tracker;

import android.app.Activity;
import android.os.Bundle;
import android.widget.*;

public final class HealthPrivacyActivity extends Activity {
    @Override public void onCreate(Bundle state) {
        Appearance.applyTheme(this);
        super.onCreate(state);
        boolean dark=Appearance.dark(this);
        ScrollView scroller=new ScrollView(this);
        LinearLayout body=new LinearLayout(this);
        int pad=Math.round(24*getResources().getDisplayMetrics().density);
        body.setOrientation(LinearLayout.VERTICAL);body.setPadding(pad,2*pad,pad,2*pad);
        scroller.addView(body);
        TextView text=new TextView(this);
        text.setTextSize(17);text.setLineSpacing(0,1.2f);
        text.setText("Waylog · Health data privacy\n\n"+
                "Physical activity\nWith your permission, Waylog uses the phone’s step sensor while recording GPS. It saves interval counts with local GPS fixes. Deleting those fixes also removes their counts. You can disable counting or erase only counts in Steps & health.\n\n"+
                "Health Connect\nChoose which types to allow. Waylog reads activity totals, exercise duration, pulse and sleep summaries for the chosen dates only when you open the health summary. It does not change Health Connect or keep a copy of those results. Manage permissions in Android’s Health Connect settings.\n\n"+
                "Sharing\nStep counts and health readings stay on this phone. They are excluded from Waylog exports, backups, daily GitHub uploads, maps and weather requests. GPS locations have separate privacy controls. Waylog uses no advertising or analytics service.\n\n"+
                "These are personal tracking estimates. For support, open the Waylog project on GitHub. Keep health and location data out of public issues.");
        body.addView(text);
        Button button=new Button(this);button.setText("Done");button.setOnClickListener(v->finish());
        body.addView(button);setContentView(scroller);
        Appearance.bars(this,dark,dark?0xff1c2430:0xffffffff);
    }
    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            boolean dark=Appearance.dark(this);
            Appearance.bars(this,dark,dark?0xff1c2430:0xffffffff);
        }
    }
}
