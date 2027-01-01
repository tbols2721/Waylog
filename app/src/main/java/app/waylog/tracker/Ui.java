package app.waylog.tracker;

import android.app.Activity;
import android.app.Dialog;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

final class Ui {
    static int INK=0xff17191f,MUTED=0xff60646f,BLUE=0xff0864d3,CLOUD=0xfff2f3f7,SKY=0xffeaf3ff;
    static int RULE=0xffd9dbe2, RED=0xffca3035,GREEN=0xff269657,WHITE=Color.WHITE;
    final boolean retro, dark, flightDeck;
    final Activity activity;
    final float density;

    Ui(Activity activity) {
        this.activity = activity;
        density = activity.getResources().getDisplayMetrics().density;
        retro=Prefs.prefs(activity).getBoolean("retro",false);
        dark=Appearance.dark(activity);
        flightDeck=Appearance.flightDeck(activity);
        INK=retro?0xfffff0fd:dark?0xffeef3fa:0xff17191f;
        MUTED=retro?0xffbab4db:dark?0xffb6c2d2:0xff60646f;
        BLUE=retro?0xff53f3f4:dark?0xff75b6ff:0xff0864d3;
        CLOUD=retro?0xff100e26:dark?0xff101720:0xfff2f3f7;
        SKY=retro?0xff332350:dark?0xff29384d:0xffeaf3ff;
        RULE=retro?0xff44345f:dark?0xff435064:0xffd9dbe2;
        RED=retro?0xffff5995:dark?0xffff8794:0xffca3035;
        GREEN=retro?0xff69ffb7:dark?0xff76d7a1:0xff269657;
        WHITE=retro?0xff201939:dark?0xff1c2430:Color.WHITE;
        if (flightDeck) {
            INK=FlightDeckPalette.INK; MUTED=FlightDeckPalette.MUTED; BLUE=FlightDeckPalette.ACCENT;
            CLOUD=FlightDeckPalette.BACKGROUND; SKY=FlightDeckPalette.RAISED; RULE=FlightDeckPalette.RULE;
            RED=FlightDeckPalette.RED; GREEN=FlightDeckPalette.STATUS_GREEN; WHITE=FlightDeckPalette.SURFACE;
        }
    }

    int dp(float value) { return Math.round(value * density); }

    int hairline() { return Math.max(1, dp(.5f)); }

    View rule(LinearLayout parent, int inset) {
        View line = new View(activity);
        line.setBackgroundColor(RULE);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(MATCH_PARENT, hairline());
        lp.setMarginStart(dp(inset));
        parent.addView(line, lp);
        return line;
    }

    LinearLayout group() {
        LinearLayout group = stack(true);
        group.setBackground(box(WHITE, 18));
        group.setClipToOutline(true);
        return group;
    }

    LinearLayout stack(boolean vertical) {
        LinearLayout layout = new LinearLayout(activity);
        layout.setOrientation(vertical ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        layout.setGravity(Gravity.CENTER_VERTICAL);
        return layout;
    }

    LinearLayout.LayoutParams row(int height) {
        return new LinearLayout.LayoutParams(MATCH_PARENT, height < 0 ? height : dp(height));
    }

    LinearLayout.LayoutParams flex(int height) {
        return new LinearLayout.LayoutParams(0, height < 0 ? height : dp(height), 1f);
    }

    FrameLayout.LayoutParams floating(int gravity, int margin) {
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, gravity);
        int m = dp(margin);
        lp.setMargins(m, m, m, m);
        return lp;
    }

    GradientDrawable box(int color, int radius) {
        GradientDrawable box = new GradientDrawable();
        box.setCornerRadius(dp(radius));
        box.setColor(color);
        return box;
    }

    GradientDrawable surface(int radius) {
        GradientDrawable bg = box(WHITE, 0);
        float r = dp(radius);
        bg.setCornerRadii(new float[]{r,r,r,r,0,0,0,0});
        return bg;
    }

    void clickable(View view, int color, int radius) {
        view.setBackground(new RippleDrawable(ColorStateList.valueOf(flightDeck?0x33a9f47c:dark?0x3375b6ff:0x230864d3),
                box(color, radius), box(WHITE, radius)));
        view.setFocusable(true);
    }

    TextView text(String value, int size, int color, boolean bold) {
        TextView t = new TextView(activity);
        t.setText(value);
        t.setTextSize(size);
        t.setTextColor(color);
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setIncludeFontPadding(false);
        t.setLetterSpacing(size >= 22 ? -.034f : -.012f);
        t.setFontFeatureSettings("tnum");
        if (bold) t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return t;
    }

    void singleLine(TextView t, int min, int max) {
        t.setSingleLine(true);
        t.setHorizontallyScrolling(false);
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setAutoSizeTextTypeUniformWithConfiguration(min, max, 1,
                android.util.TypedValue.COMPLEX_UNIT_SP);
    }

    Drawable drawable(int icon, int size, int color) {
        Drawable drawable = androidx.core.content.ContextCompat.getDrawable(activity, icon).mutate();
        drawable.setTint(color);
        drawable.setBounds(0, 0, dp(size), dp(size));
        return drawable;
    }

    void adorn(TextView t, int start, int end, int color) {
        t.setCompoundDrawablesRelative(start == 0 ? null : drawable(start, 21, color), null,
                end == 0 ? null : drawable(end, 18, color), null);
        t.setCompoundDrawablePadding(dp(9));
    }

    ImageView icon(int image, String description, int size) {
        ImageView v = new ImageView(activity);
        v.setImageResource(image);
        v.setScaleType(ImageView.ScaleType.FIT_CENTER);
        int pad = dp((size - 22) / 2f);
        v.setPadding(pad, pad, pad, pad);
        v.setLayoutParams(new LinearLayout.LayoutParams(dp(size), dp(size)));
        v.setContentDescription(description);
        v.setTooltipText(description);
        clickable(v, Color.TRANSPARENT, 14);
        return v;
    }

    TextView button(String label, int icon, int bg, int color) {
        TextView t = text(label, 16, color, true);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(14), 0, dp(14), 0);
        singleLine(t, 12, 16);
        if (icon != 0) adorn(t, icon, 0, color);
        clickable(t, bg, 15);
        return t;
    }

    /** A scrollable sheet with a close button, including on short landscape displays. */
    final class Sheet {
        final Dialog dialog = new Dialog(activity);
        final LinearLayout content = stack(true);
        private LinearLayout options;
        Sheet(String title) { this(title, null); }
        Sheet(String title, Runnable back) {
            dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
            LinearLayout panel = stack(true);
            GradientDrawable background = surface(28);
            background.setColor(CLOUD);
            panel.setBackground(background);
            ScrollView scroll = new ScrollView(activity);
            content.setPadding(dp(16), dp(4), dp(16), dp(24));
            LinearLayout heading = stack(false);
            heading.setPadding(dp(back == null ? 22 : 6), dp(4), dp(10), 0);
            if (back != null) {
                ImageView previous = icon(R.drawable.ic_back, "Back", 48);
                previous.setImageDrawable(drawable(R.drawable.ic_back, 22, BLUE));
                previous.setOnClickListener(v -> { dialog.dismiss(); back.run(); });
                heading.addView(previous);
                dialog.setOnCancelListener(d -> back.run());
            }
            TextView name = text(title, 25, INK, true);
            name.setTypeface(Typeface.DEFAULT_BOLD);
            singleLine(name,15,25);
            androidx.core.view.ViewCompat.setAccessibilityHeading(name, true);
            heading.addView(name, flex(54));
            ImageView close = icon(R.drawable.ic_close, "Close", 48);
            close.setImageDrawable(drawable(R.drawable.ic_close, 19, MUTED));
            close.setBackground(new android.graphics.drawable.InsetDrawable(box(dark?SKY:0xffe3e5eb, 19), dp(7)));
            close.setPadding(dp(14), dp(14), dp(14), dp(14));
            close.setOnClickListener(v -> dialog.dismiss());
            heading.addView(close);
            panel.addView(heading, row(68));
            scroll.addView(content, new ScrollView.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
            panel.addView(scroll, row(WRAP_CONTENT));
            dialog.setContentView(panel);
            Window window = dialog.getWindow();
            window.setGravity(Gravity.BOTTOM);
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.setDimAmount(.24f);
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }

        LinearLayout option(String label, String detail, int image, boolean checked, Runnable action) {
            if (options == null || content.getChildAt(content.getChildCount()-1) != options) {
                options = group();
                LinearLayout.LayoutParams lp = row(WRAP_CONTENT);
                lp.topMargin = dp(6);
                content.addView(options, lp);
            } else rule(options, image == 0 ? 16 : 52);
            LinearLayout item = stack(false);
            item.setPadding(dp(16), dp(12), dp(13), dp(12));
            item.setMinimumHeight(dp(52));
            item.setSelected(checked);
            clickable(item, WHITE, 0);
            if (image != 0) {
                ImageView symbol = new ImageView(activity);
                symbol.setImageDrawable(drawable(image, 23, BLUE));
                item.addView(symbol, dp(24), dp(24));
            }
            LinearLayout lines = stack(true);
            lines.setPadding(dp(image == 0 ? 0 : 12), 0, dp(10), 0);
            lines.addView(text(label, 16, checked ? BLUE : INK, checked), row(WRAP_CONTENT));
            if (detail != null) {
                TextView subtitle = text(detail, 14, MUTED, false);
                subtitle.setPadding(0, dp(4), 0, 0);
                lines.addView(subtitle, row(WRAP_CONTENT));
            }
            item.addView(lines, flex(WRAP_CONTENT));
            if (checked || detail != null) {
                ImageView tick = new ImageView(activity);
                int size = checked ? 20 : 16;
                tick.setImageDrawable(drawable(checked ? R.drawable.ic_check : R.drawable.ic_forward,
                        size, checked ? BLUE : MUTED));
                item.addView(tick, dp(size), dp(size));
            }
            item.setOnClickListener(v -> { dialog.dismiss(); action.run(); });
            options.addView(item, row(WRAP_CONTENT));
            return item;
        }

        TextView line(String value, boolean heading) {
            TextView t = text(value, heading ? 17 : 14, heading ? INK : MUTED, heading);
            t.setPadding(dp(6), dp(heading ? 20 : 7), dp(6), dp(4));
            if (heading) androidx.core.view.ViewCompat.setAccessibilityHeading(t, true);
            t.setLineSpacing(dp(2),1.05f);
            content.addView(t,row(WRAP_CONTENT));
            return t;
        }

        TextView action(String label,Runnable run) {
            TextView t = button(label,0,BLUE,WHITE);
            t.setOnClickListener(v -> run.run());
            LinearLayout.LayoutParams lp = row(52);
            lp.topMargin=dp(12);
            content.addView(t,lp);
            return t;
        }

        android.widget.EditText input(String hint,String value,boolean secret) {
            android.widget.EditText field=new android.widget.EditText(activity);
            field.setTextSize(16);
            field.setTextColor(INK);
            field.setHintTextColor(MUTED);
            field.setHint(hint);
            field.setSingleLine(true);
            field.setText(value);
            field.setContentDescription(hint);
            if (secret) {
                field.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
                field.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
                field.setSaveEnabled(false);
                dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
            }
            content.addView(field,row(54));
            return field;
        }

        void show() {
            if (activity.isDestroyed() || activity.isFinishing()) return;
            if (activity instanceof MainActivity main && !main.guard.show(dialog)) return;
            dialog.show();
            dialog.getWindow().setLayout(Math.min(dp(530), activity.getResources()
                    .getDisplayMetrics().widthPixels), WRAP_CONTENT);
        }
    }
}
