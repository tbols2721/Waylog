package app.waylog.tracker;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.Locale;

import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;
import static app.waylog.tracker.Ui.*;

/** The ring represents actual remaining charge. The forecast uses whole-phone drain. */
final class BatteryCard {
    private final MainActivity a;
    private final Ui ui;
    private final TextView title, time, note, phone, waylog;
    private final ChargeRing ring;

    BatteryCard(MainActivity a, Ui.Sheet sheet) {
        this.a = a;
        ui = a.ui;
        LinearLayout group = ui.group();
        group.setPadding(ui.dp(18), ui.dp(16), ui.dp(18), ui.dp(12));
        sheet.content.addView(group, ui.row(WRAP_CONTENT));
        LinearLayout top = ui.stack(false);
        LinearLayout info = ui.stack(true);
        title = ui.text("", 15, MUTED, true);
        ui.singleLine(title, 11, 15);
        info.addView(title, ui.row(21));
        time = ui.text("", 37, INK, true);
        time.setTypeface(Typeface.DEFAULT_BOLD);
        ui.singleLine(time, 16, 37);
        info.addView(time, ui.row(46));
        note = ui.text("", 13, MUTED, false);
        note.setLineSpacing(ui.dp(2), 1);
        info.addView(note, ui.row(WRAP_CONTENT));
        top.addView(info, ui.flex(WRAP_CONTENT));
        ring = new ChargeRing(ui);
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(ui.dp(80), ui.dp(80));
        size.setMarginStart(ui.dp(10));
        top.addView(ring, size);
        LinearLayout.LayoutParams lp = ui.row(WRAP_CONTENT);
        lp.bottomMargin = ui.dp(15);
        group.addView(top, lp);
        ui.rule(group, 0);

        LinearLayout rates = ui.stack(false);
        phone = metric(rates, "Whole phone", INK);
        View divider = new View(a);
        divider.setBackgroundColor(RULE);
        rates.addView(divider, ui.hairline(), ui.dp(33));
        waylog = metric(rates, "Waylog estimate", BLUE);
        LinearLayout.LayoutParams bottom = ui.row(WRAP_CONTENT);
        bottom.topMargin = ui.dp(10);
        group.addView(rates, bottom);
    }

    private TextView metric(LinearLayout row, String label, int color) {
        LinearLayout column = ui.stack(true);
        if (color == BLUE) column.setPadding(ui.dp(16), 0, 0, 0);
        else column.setPadding(0, 0, ui.dp(8), 0);
        TextView name = ui.text(label, 13, MUTED, false);
        ui.singleLine(name, 11, 13);
        column.addView(name, ui.row(21));
        TextView value = ui.text("", 19, color, true);
        ui.singleLine(value, 11, 19);
        column.addView(value, ui.row(26));
        row.addView(column, ui.flex(WRAP_CONTENT));
        return value;
    }

    static String rate(double value) {
        if (!Double.isFinite(value)) return "Learning";
        if (value < .05) return "<0.1%/h";
        return String.format(Locale.getDefault(), "%.1f%%/h", value);
    }

    void update(int interval, int level, boolean plugged, BatteryEstimate estimate) {
        ring.update(level);
        String label = PowerLog.label(interval);
        double hours = estimate.hours(level);
        boolean available = level >= 0;
        title.setText(!available ? "Battery unavailable" :
                a.getString(plugged ? R.string.battery_unplug : R.string.battery_remaining, label));
        time.setText(available ? BatteryEstimate.duration(hours) : "—");
        if (!available) note.setText(R.string.battery_missing);
        else if (!Double.isFinite(hours)) note.setText(R.string.battery_learning);
        else if (plugged) note.setText(R.string.battery_plugged);
        else {
            long minutes = Math.round(hours * 12) * 5;
            long end = System.currentTimeMillis() + minutes * 60_000L;
            String day = a.screen.format(end, "yyyyMMdd").equals(a.screen.format(System.currentTimeMillis(), "yyyyMMdd"))
                    ? "" : a.screen.format(end, hours > 144 ? "MMM d, " : "EEE, ");
            note.setText(minutes < 5 ? "Charge soon" : "Until about " + day + a.screen.time(end, false));
        }
        phone.setText(rate(estimate.phoneRate));
        waylog.setText(a.app.power.baseline.running() ? "Testing" :
                Double.isFinite(estimate.trackingRate) ? rate(estimate.trackingRate) :
                !Double.isFinite(estimate.idleRate) ? "Needs baseline" :
                        !Double.isFinite(estimate.phoneRate) ? "Learning" : "Inconclusive");
    }

    void onUsageClick(Runnable action) {
        ((View)waylog.getParent()).setOnClickListener(v -> action.run());
    }

    private static final class ChargeRing extends TextView {
        private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        private int charge = -2;
        private final int ringBackground;

        ChargeRing(Ui ui) {
            super(ui.activity);
            setGravity(Gravity.CENTER);
            setTextColor(INK);
            setTextSize(17);
            setLetterSpacing(-.035f);
            setTypeface(Typeface.DEFAULT_BOLD);
            ringBackground=ui.dark?RULE:0xffe9ecf2;
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeWidth(ui.dp(7));
            stroke.setStrokeCap(Paint.Cap.ROUND);
        }

        void update(int value) {
            if (charge == value) return;
            charge = value;
            setText(value < 0 ? "—" : value + "%");
            setContentDescription(value < 0 ? "Charge unknown" : value + "% battery remaining");
        }

        @Override protected void onDraw(Canvas canvas) {
            float mid = getWidth() / 2f, r = mid - stroke.getStrokeWidth() / 2 - 1;
            stroke.setColor(ringBackground);
            canvas.drawCircle(mid, mid, r, stroke);
            stroke.setColor(charge <= 15 ? RED : GREEN);
            if (charge > 0)
                canvas.drawArc(mid-r, mid-r, mid+r, mid+r, -90, charge * 3.6f, false, stroke);
            super.onDraw(canvas);
        }
    }
}
