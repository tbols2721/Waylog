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
    static final int INK = 0xff102e35;
    static final int MUTED = 0xff51666b;
    static final int PINE = 0xff006853;
    static final int CLOUD = 0xffeff4f3;
    static final int MINT = 0xffd8f5e7;
    static final int RED = 0xffb32b38;
    static final int WHITE = Color.WHITE;
    final Activity activity;
    final float density;

    Ui(Activity activity) {
        this.activity = activity;
        density = activity.getResources().getDisplayMetrics().density;
    }

    int dp(float value) { return Math.round(value * density); }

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
        view.setBackground(new RippleDrawable(ColorStateList.valueOf(0x24007663),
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
        if (bold) t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return t;
    }

    void singleLine(TextView t, int min, int max) {
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setAutoSizeTextTypeUniformWithConfiguration(min, max, 1,
                android.util.TypedValue.COMPLEX_UNIT_SP);
    }

    Drawable drawable(int icon, int size, int color) {
        Drawable drawable = activity.getDrawable(icon).mutate();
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
        Sheet(String title) {
            dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
            ScrollView scroll = new ScrollView(activity);
            scroll.setBackground(surface(25));
            content.setPadding(dp(20), dp(14), dp(20), dp(24));
            LinearLayout heading = stack(false);
            TextView name = text(title, 23, INK, true);
            name.setTypeface(Typeface.DEFAULT_BOLD);
            singleLine(name,15,23);
            heading.addView(name, flex(54));
            ImageView close = icon(R.drawable.ic_close, "Close", 48);
            close.setOnClickListener(v -> dialog.dismiss());
            heading.addView(close);
            content.addView(heading, row(64));
            scroll.addView(content, new ScrollView.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
            dialog.setContentView(scroll);
            Window window = dialog.getWindow();
            window.setGravity(Gravity.BOTTOM);
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.setDimAmount(.32f);
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }

        void option(String label, String detail, int image, boolean checked, Runnable action) {
            LinearLayout item = stack(false);
            item.setPadding(dp(14), dp(12), dp(12), dp(12));
            item.setMinimumHeight(dp(56));
            clickable(item, checked ? MINT : WHITE, 14);
            if (image != 0) {
                ImageView symbol = new ImageView(activity);
                symbol.setImageDrawable(drawable(image, 23, PINE));
                item.addView(symbol, dp(24), dp(24));
            }
            LinearLayout lines = stack(true);
            if (image != 0) lines.setPadding(dp(14), 0, dp(10), 0);
            lines.addView(text(label, 17, checked ? PINE : INK, true), row(WRAP_CONTENT));
            if (detail != null) {
                TextView subtitle = text(detail, 14, MUTED, false);
                subtitle.setPadding(0, dp(4), 0, 0);
                lines.addView(subtitle, row(WRAP_CONTENT));
            }
            item.addView(lines, flex(WRAP_CONTENT));
            if (checked || detail != null) {
                ImageView tick = new ImageView(activity);
                tick.setImageDrawable(drawable(checked ? R.drawable.ic_check : R.drawable.ic_forward, 20, PINE));
                item.addView(tick, dp(20), dp(20));
            }
            item.setOnClickListener(v -> { dialog.dismiss(); action.run(); });
            content.addView(item, row(WRAP_CONTENT));
        }

        TextView line(String value, boolean heading) {
            TextView t = text(value, heading ? 17 : 14, heading ? INK : MUTED, heading);
            t.setPadding(dp(6), dp(heading ? 14 : 6), dp(6), dp(6));
            t.setLineSpacing(dp(2),1.05f);
            content.addView(t,row(WRAP_CONTENT));
            return t;
        }

        TextView action(String label,Runnable run) {
            TextView t = button(label,0,PINE,WHITE);
            t.setOnClickListener(v -> run.run());
            LinearLayout.LayoutParams lp = row(52);
            lp.topMargin=dp(12);
            content.addView(t,lp);
            return t;
        }

        android.widget.EditText input(String hint,String value,boolean secret) {
            android.widget.EditText field=new android.widget.EditText(activity);
            field.setTextSize(16);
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
