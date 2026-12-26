package app.waylog.tracker;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Typeface;
import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.osmdroid.util.GeoPoint;
import org.osmdroid.views.CustomZoomButtonsController;
import org.osmdroid.views.MapView;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.function.IntConsumer;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;
import static app.waylog.tracker.Ui.*;
import static app.waylog.tracker.WaylogApp.Status;

final class TrackerView {
    private final Ui ui;
    final LinearLayout root;
    final MapView map;
    final RouteOverlay overlay;
    final TextView record, export, period, status, attribution, timeline, replay, insights, battery, layers;
    final LinearLayout playback;
    final TextView play,rate,done;
    final android.widget.SeekBar scrub;
    final ImageView more, fit, latest;
    private final View dot;
    private final LinearLayout summary, overview, empty, selection;
    private final TextView summaryLine, emptyTitle, emptyText, coord, stamp;
    private final TextView[] values = new TextView[3];
    private final ImageView previous, next, dismiss;
    private final boolean split;
    private final boolean hour24;
    private final IntConsumer select;
    private int index;
    private final java.util.Map<String, DateTimeFormatter> formats = new java.util.HashMap<>();

    TrackerView(Ui ui, IntConsumer select, Runnable stopFollowing) {
        this.ui = ui;
        this.select = select;
        Activity a = ui.activity;
        hour24 = android.text.format.DateFormat.is24HourFormat(a);
        split = a.getResources().getConfiguration().screenWidthDp >= 580 &&
                a.getResources().getConfiguration().screenHeightDp < 510;
        root = ui.stack(true);
        root.setBackgroundColor(WHITE);
        if (Build.VERSION.SDK_INT >= 30) {
            root.setOnApplyWindowInsetsListener((v, insets) -> {
                android.graphics.Insets bars = insets.getInsets(WindowInsets.Type.systemBars()
                        | WindowInsets.Type.displayCutout());
                v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
                return WindowInsets.CONSUMED;
            });
        }
        LinearLayout bar = ui.stack(false);
        bar.setPadding(ui.dp(20), 0, ui.dp(5), 0);
        ImageView logo = new ImageView(a);
        logo.setBackground(ui.box(PINE, 11));
        logo.setImageResource(R.drawable.ic_route);
        logo.setPadding(ui.dp(6), ui.dp(6), ui.dp(6), ui.dp(6));
        bar.addView(logo, ui.dp(36), ui.dp(36));
        TextView brand = ui.text("Waylog", 24, INK, true);
        brand.setTypeface(Typeface.DEFAULT_BOLD);
        brand.setLetterSpacing(-.045f);
        brand.setPadding(ui.dp(10), 0, ui.dp(6), 0);
        ui.singleLine(brand, 15, 24);
        bar.addView(brand, ui.flex(48));
        LinearLayout badge = ui.stack(false);
        badge.setPadding(ui.dp(11), ui.dp(7), ui.dp(11), ui.dp(7));
        dot = new View(a);
        badge.addView(dot, ui.dp(8), ui.dp(8));
        status = ui.text("", 13, MUTED, true);
        status.setPadding(ui.dp(7), 0, 0, 0);
        badge.addView(status);
        bar.addView(badge);
        more = ui.icon(R.drawable.ic_more, "More options", 48);
        bar.addView(more);
        root.addView(bar, ui.row(split ? 54 : 66));

        LinearLayout nav = ui.stack(false);
        nav.setPadding(ui.dp(10),0,ui.dp(10),ui.dp(4));
        timeline=tab(nav,"Timeline");
        replay=tab(nav,"Replay");
        insights=tab(nav,"Insights");
        battery=tab(nav,"5 s");
        battery.setBackground(ui.box(MINT,12));
        battery.setContentDescription("GPS interval and battery");
        root.addView(nav,ui.row(split ? 40 : 48));

        LinearLayout body = ui.stack(!split);
        root.addView(body, new LinearLayout.LayoutParams(MATCH_PARENT, 0, 1));
        FrameLayout panel = new FrameLayout(a);
        body.addView(panel, split ? ui.flex(MATCH_PARENT) : new LinearLayout.LayoutParams(MATCH_PARENT, 0, 1));
        map = new MapView(a);
        map.setContentDescription("Route map");
        map.setMultiTouchControls(true);
        map.setTilesScaledToDpi(true);
        map.setTilesScaleFactor(.86f);
        map.getZoomController().setVisibility(CustomZoomButtonsController.Visibility.NEVER);
        map.setVerticalMapRepetitionEnabled(false);
        map.setScrollableAreaLimitLatitude(85.05112878, -85.05112878, 0);
        map.setMinZoomLevel(1.0);
        map.getController().setZoom(1.35);
        map.getController().setCenter(new GeoPoint(22.0, 0.0));
        map.getMapOverlay().setLoadingBackgroundColor(0xffedf3f2);
        map.getMapOverlay().setLoadingLineColor(0xffdce6e4);
        ColorMatrix style = new ColorMatrix();
        style.setSaturation(.72f);
        map.getMapOverlay().setColorFilter(new ColorMatrixColorFilter(style));
        overlay = new RouteOverlay(ui.density, select, stopFollowing);
        map.getOverlays().add(overlay);
        panel.addView(map, MATCH_PARENT, MATCH_PARENT);

        period = ui.button("Today", 0, WHITE, INK);
        ui.adorn(period, R.drawable.ic_calendar, R.drawable.ic_chevron, PINE);
        period.setElevation(ui.dp(4));
        period.setMaxWidth(ui.dp(Math.max(160, a.getResources().getConfiguration().screenWidthDp
                - (split ? 410 : 105))));
        FrameLayout.LayoutParams filter = ui.floating(Gravity.TOP | Gravity.START, 16);
        filter.height = ui.dp(48);
        panel.addView(period, filter);

        layers=ui.button("Layers",0,WHITE,PINE);
        layers.setElevation(ui.dp(4));
        FrameLayout.LayoutParams layersLp=ui.floating(Gravity.TOP|Gravity.START,16);
        layersLp.topMargin=ui.dp(74);
        layersLp.height=ui.dp(43);
        panel.addView(layers,layersLp);

        LinearLayout zoom = ui.stack(true);
        zoom.setBackground(ui.box(WHITE, 15));
        zoom.setElevation(ui.dp(4));
        ImageView in = ui.icon(R.drawable.ic_plus, "Zoom in", 48);
        in.setOnClickListener(v -> map.getController().zoomIn());
        ImageView out = ui.icon(R.drawable.ic_minus, "Zoom out", 48);
        out.setOnClickListener(v -> map.getController().zoomOut());
        zoom.addView(in);
        View separator = new View(a);
        separator.setBackgroundColor(0xffe3eae8);
        zoom.addView(separator, MATCH_PARENT, ui.dp(1));
        zoom.addView(out);
        panel.addView(zoom, ui.floating(Gravity.TOP | Gravity.END, 16));

        LinearLayout actions = ui.stack(true);
        fit = mapControl(actions, R.drawable.ic_fit, "Fit entire route");
        latest = mapControl(actions, R.drawable.ic_locate, "Center on last point");
        FrameLayout.LayoutParams pin = ui.floating(Gravity.BOTTOM | Gravity.END, 16);
        pin.bottomMargin = ui.dp(split ? 12 : 38);
        panel.addView(actions, pin);
        panel.addOnLayoutChangeListener((v, l,t,r,b,ol,ot,or,ob) ->
                zoom.setVisibility(b - t < ui.dp(276) ? View.GONE : View.VISIBLE));

        attribution = ui.text("© OpenStreetMap contributors", 11, INK, false);
        attribution.setPadding(ui.dp(6), ui.dp(4), ui.dp(6), ui.dp(4));
        ui.clickable(attribution, 0xeaFFFFFF, 5);
        FrameLayout.LayoutParams credit = ui.floating(Gravity.BOTTOM | Gravity.START, 8);
        credit.bottomMargin = ui.dp(split ? 8 : 30);
        panel.addView(attribution, credit);

        LinearLayout sheet = ui.stack(true);
        sheet.setPadding(ui.dp(20), ui.dp(12), ui.dp(20), ui.dp(19));
        sheet.setBackground(ui.surface(split ? 0 : 24));
        sheet.setElevation(ui.dp(7));
        LinearLayout.LayoutParams card = split ?
                new LinearLayout.LayoutParams(ui.dp(310), MATCH_PARENT) : ui.row(WRAP_CONTENT);
        if (!split) card.topMargin = ui.dp(-20);
        body.addView(sheet, card);
        summary = ui.stack(true);
        sheet.addView(summary, ui.row(108));
        overview = ui.stack(true);
        LinearLayout stats = ui.stack(false);
        String[] labels = {"Distance", "Tracked time", "GPS points"};
        for (int i = 0; i < 3; i++) {
            if (i != 0) {
                View rule = new View(a);
                rule.setBackgroundColor(0xffdce5e3);
                stats.addView(rule, ui.dp(1), ui.dp(35));
            }
            LinearLayout column = ui.stack(true);
            column.setGravity(Gravity.CENTER);
            TextView label = ui.text(labels[i], 13, MUTED, false);
            ui.singleLine(label, 10, 13);
            label.setGravity(Gravity.CENTER);
            column.addView(label, ui.row(21));
            TextView value = values[i] = ui.text("", 22, INK, true);
            value.setTypeface(Typeface.DEFAULT_BOLD);
            value.setLetterSpacing(-.025f);
            ui.singleLine(value, 12, 22);
            value.setGravity(Gravity.CENTER);
            value.setPadding(ui.dp(4), 0, ui.dp(4), 0);
            column.addView(value, ui.row(33));
            stats.addView(column, ui.flex(60));
        }
        overview.addView(stats, ui.row(62));
        summaryLine = ui.text("", 14, MUTED, false);
        summaryLine.setGravity(Gravity.CENTER);
        ui.singleLine(summaryLine, 11, 14);
        overview.addView(summaryLine, ui.row(32));
        summary.addView(overview, ui.row(MATCH_PARENT));

        empty = ui.stack(false);
        ImageView route = new ImageView(a);
        route.setImageDrawable(ui.drawable(R.drawable.ic_route, 25, PINE));
        route.setBackground(ui.box(MINT, 15));
        route.setPadding(ui.dp(11), ui.dp(11), ui.dp(11), ui.dp(11));
        empty.addView(route, ui.dp(48), ui.dp(48));
        LinearLayout intro = ui.stack(true);
        intro.setPadding(ui.dp(14), 0, 0, 0);
        emptyTitle = ui.text("", 20, INK, true);
        emptyTitle.setTypeface(Typeface.DEFAULT_BOLD);
        ui.singleLine(emptyTitle, 14, 20);
        intro.addView(emptyTitle, ui.row(29));
        emptyText = ui.text("", 14, MUTED, false);
        emptyText.setLineSpacing(ui.dp(2), 1.05f);
        emptyText.setAutoSizeTextTypeUniformWithConfiguration(11, 14, 1,
                android.util.TypedValue.COMPLEX_UNIT_SP);
        intro.addView(emptyText, ui.row(46));
        empty.addView(intro, ui.flex(WRAP_CONTENT));
        summary.addView(empty, ui.row(MATCH_PARENT));

        selection = ui.stack(true);
        LinearLayout info = ui.stack(false);
        stamp = ui.text("", 19, INK, true);
        stamp.setTypeface(Typeface.DEFAULT_BOLD);
        ui.singleLine(stamp, 11, 20);
        info.addView(stamp, ui.flex(44));
        previous = step(info, R.drawable.ic_back, "Previous point", -1);
        next = step(info, R.drawable.ic_forward, "Next point", 1);
        dismiss = step(info, R.drawable.ic_close, "Close point", 0);
        selection.addView(info, ui.row(48));
        coord = ui.text("", 14, MUTED, false);
        coord.setLineSpacing(ui.dp(3), 1.1f);
        selection.addView(coord, ui.row(52));
        summary.addView(selection, ui.row(MATCH_PARENT));

        playback=ui.stack(false);
        play=ui.button("Play",0,PINE,WHITE);
        rate=ui.button("10×",0,CLOUD,INK);
        done=ui.button("End",0,CLOUD,INK);
        scrub=new android.widget.SeekBar(a);
        scrub.setContentDescription("Replay position");
        playback.addView(play,ui.dp(72),ui.dp(48));
        playback.addView(scrub,ui.flex(48));
        playback.addView(rate,ui.dp(65),ui.dp(48));
        playback.addView(done,ui.dp(59),ui.dp(48));
        playback.setVisibility(View.GONE);
        sheet.addView(playback,ui.row(56));

        LinearLayout buttons = ui.stack(false);
        record = ui.button("", R.drawable.ic_record, PINE, WHITE);
        buttons.addView(record, ui.flex(56));
        export = ui.button("Export", R.drawable.ic_export, CLOUD, INK);
        LinearLayout.LayoutParams save = new LinearLayout.LayoutParams(ui.dp(split ? 108 : 123), ui.dp(56));
        save.setMarginStart(ui.dp(12));
        buttons.addView(export, save);
        sheet.addView(buttons, ui.row(62));
    }

    private TextView tab(LinearLayout nav,String name) {
        TextView t=ui.button(name,0,WHITE,PINE);
        t.setPadding(ui.dp(2),0,ui.dp(2),0);
        ui.singleLine(t,11,14);
        nav.addView(t,ui.flex(MATCH_PARENT));
        return t;
    }

    private ImageView step(LinearLayout parent, int image, String description, int offset) {
        ImageView action = ui.icon(image, description, split ? 39 : 44);
        action.setOnClickListener(v -> select.accept(offset == 0 ? -1 : index + offset));
        parent.addView(action);
        return action;
    }

    private ImageView mapControl(LinearLayout parent, int image, String description) {
        ImageView button = ui.icon(image, description, 48);
        ui.clickable(button, WHITE, 15);
        button.setElevation(ui.dp(4));
        LinearLayout.LayoutParams params = (LinearLayout.LayoutParams) button.getLayoutParams();
        params.topMargin = ui.dp(10);
        parent.addView(button);
        return button;
    }

    String format(long ms, String pattern) {
        DateTimeFormatter format = formats.computeIfAbsent(pattern, key ->
                DateTimeFormatter.ofPattern(key, Locale.getDefault()));
        return format.format(Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()));
    }

    String time(long ms, boolean seconds) {
        return format(ms, hour24 ? (seconds ? "HH:mm:ss" : "HH:mm")
                : (seconds ? "h:mm:ss a" : "h:mm a"));
    }

    String rangeTitle(TimeRange range) {
        if (range.kind != TimeRange.Kind.CUSTOM) return range.kind.title;
        String from = format(range.start, "MMM d");
        String to = format(range.end - 1, "MMM d");
        if (format(range.start,"yyyy-MM-dd").equals(format(range.end - 1, "yyyy-MM-dd"))) {
            return from + "  ·  " + time(range.start, false) + " – " + time(range.end - 1, false);
        }
        return from + " – " + to;
    }

    void setStatus(Status state, boolean exporting) {
        boolean active = state != Status.OFF;
        boolean waiting = state == Status.WAITING || state == Status.NO_GPS;
        int tone = !active ? MUTED : waiting ? 0xff915309 : PINE;
        dot.setBackground(ui.box(tone, 8));
        ((View) status.getParent()).setBackground(ui.box(!active ? CLOUD :
                waiting ? 0xffffefcf : MINT, 20));
        status.setTextColor(tone);
        status.setText(switch (state) {
            case WAITING -> ((WaylogApp)ui.activity.getApplication()).inPrivateZone ? "Private" : "Finding GPS";
            case RECORDING -> "Tracking";
            case NO_GPS -> "GPS off";
            case OFF -> "Stopped";
        });
        record.setText(active ? "Stop tracking" : "Start tracking");
        ui.adorn(record, active ? R.drawable.ic_stop : R.drawable.ic_record, 0, WHITE);
        ui.clickable(record, active ? RED : PINE, 15);
        export.setEnabled(!exporting);
        export.setText(exporting ? "Saving…" : "Export");
    }

    void display(Track track, TimeRange range, int selected, Status state, boolean loading) {
        WaylogApp current=(WaylogApp) ui.activity.getApplication();
        int interval = current.activeSeconds>0 ? current.activeSeconds : Prefs.seconds(ui.activity);
        battery.setText((Prefs.prefs(ui.activity).getBoolean("adaptive",false)?"Auto · ":"GPS · ")+PowerLog.label(interval));
        boolean hasPoints = track.count > 0;
        String title = rangeTitle(range);
        period.setText(title);
        period.setContentDescription("Choose time period, " + title);
        latest.setVisibility(hasPoints ? View.VISIBLE : View.GONE);
        fit.setVisibility(track.count > 1 ? View.VISIBLE : View.GONE);
        overview.setVisibility(hasPoints && selected < 0 ? View.VISIBLE : View.GONE);
        empty.setVisibility(hasPoints ? View.GONE : View.VISIBLE);
        selection.setVisibility(selected >= 0 ? View.VISIBLE : View.GONE);
        showPoint(track, selected);
        if (selected >= 0) return;
        if (hasPoints) {
            String distance = track.distance < 1000 ? Math.round(track.distance) + " m" :
                    String.format(Locale.getDefault(), "%.2f km", track.distance / 1000);
            values[0].setText(distance);
            long seconds = track.duration / 1000;
            values[1].setText(seconds >= 3600 ? String.format(Locale.getDefault(),
                    "%dh %02dm", seconds / 3600, seconds / 60 % 60) :
                    String.format(Locale.getDefault(), "%dm %02ds", seconds / 60, seconds % 60));
            values[2].setText(String.format(Locale.getDefault(), "%,d", track.count));
            summaryLine.setText(track.count > track.fixes.size() ? "Simplified map  ·  Export includes every point" :
                    "Tap the route to see when you were there");
            summaryLine.setOnClickListener(v -> select.accept(track.fixes.size() - 1));
            summaryLine.setContentDescription("Inspect last point");
        } else if (loading) {
            message("Loading history", "Reading saved GPS points…");
        } else if (!range.contains(System.currentTimeMillis()) ||
                (state == Status.OFF && range.kind != TimeRange.Kind.TODAY && range.kind != TimeRange.Kind.ALL)) {
            message("No points in this period", "Choose another time period to view a different part of your history.");
        } else if (state == Status.NO_GPS) {
            message("Location is off", "Turn on your phone’s location to continue tracking.");
        } else if (state != Status.OFF) {
            message("Waiting for GPS", "Your route will appear here as soon as a signal is available.");
        } else {
            message("Ready to track", "GPS interval · "+PowerLog.label(interval)+". Keep tracking even when your screen is off.");
        }
    }

    void showPoint(Track track, int selected) {
        index = selected;
        String label = selected < 0 ? null : time(track.fixes.get(selected).time, true);
        overlay.display(track, selected, label);
        map.invalidate();
        if (selected >= 0) {
            Track.Fix point = track.fixes.get(selected);
            enabled(previous, selected > 0);
            enabled(next, selected < track.fixes.size() - 1);
            stamp.setText(label);
            String accuracy = Float.isNaN(point.accuracy) ? "" : "   ·   ±" + Math.round(point.accuracy) + " m";
            coord.setText(ui.activity.getString(R.string.coordinates,
                    format(point.time, "EEE, MMM d, yyyy  ·  z"), accuracy,
                    String.format(Locale.US, "%.5f, %.5f", point.lat, point.lon)+"   ·   "+Journey.speed(point.speed)));
            coord.setTextIsSelectable(true);
        }
    }

    private void message(String title, String text) {
        emptyTitle.setText(title);
        emptyText.setText(text);
    }

    private void enabled(ImageView v, boolean enabled) {
        v.setEnabled(enabled);
        v.setAlpha(enabled ? 1f : .3f);
    }
}
