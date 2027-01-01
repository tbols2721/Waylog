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
import org.osmdroid.events.MapListener;
import org.osmdroid.events.ScrollEvent;
import org.osmdroid.events.ZoomEvent;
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
    final TextView record, export, period, status, attribution, zoomBadge;
    final LinearLayout timeline, replay, insights, battery;
    final TextView expedition, guidance;
    private final TextView intervalLabel;
    final LinearLayout playback;
    final TextView play,rate,done;
    final android.widget.SeekBar scrub;
    final ImageView more, fit, latest, layers;
    private final View dot, actionRule;
    private final LinearLayout summary, overview, empty, selection;
    private final TextView summaryLine, emptyTitle, emptyText, coord, stamp;
    private final TextView[] values = new TextView[3];
    private final ImageView previous, next, dismiss;
    private final boolean split, largeText;
    private final boolean hour24;
    private final IntConsumer select;
    private int index;
    private final java.util.Map<String, DateTimeFormatter> formats = new java.util.HashMap<>();

    TrackerView(Ui ui, IntConsumer select, Runnable stopFollowing) {
        this.ui = ui;
        this.select = select;
        Activity a = ui.activity;
        hour24 = android.text.format.DateFormat.is24HourFormat(a);
        largeText = a.getResources().getConfiguration().fontScale >= 1.3f;
        split = !largeText && a.getResources().getConfiguration().screenWidthDp >= 580 &&
                a.getResources().getConfiguration().screenHeightDp < 510;
        root = ui.stack(true);
        root.setBackgroundColor(WHITE);
        if (Build.VERSION.SDK_INT >= 30) {
            // In edge-to-edge mode some platform navigation buttons keep the
            // phone's own appearance even when the app has an override. Only
            // color their inset with the system surface when app and OS differ.
            boolean systemDark=Appearance.systemDark(a);
            int navColor=systemDark?0xff1c2430:Color.WHITE;
            android.graphics.drawable.ColorDrawable bottom=new android.graphics.drawable.ColorDrawable(navColor);
            android.graphics.drawable.ColorDrawable left=new android.graphics.drawable.ColorDrawable(navColor);
            android.graphics.drawable.ColorDrawable right=new android.graphics.drawable.ColorDrawable(navColor);
            int[] nav=new int[3];
            Runnable updateNav=()->{
                int w=root.getWidth(), h=root.getHeight();
                bottom.setBounds(0,h-nav[2],w,h);
                left.setBounds(0,0,nav[0],h);
                right.setBounds(w-nav[1],0,w,h);
                root.invalidate();
            };
            if (systemDark!=ui.dark) {
                root.getOverlay().add(bottom);
                root.getOverlay().add(left);
                root.getOverlay().add(right);
                root.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->updateNav.run());
            }
            root.setOnApplyWindowInsetsListener((v, insets) -> {
                android.graphics.Insets bars = insets.getInsets(WindowInsets.Type.systemBars()
                        | WindowInsets.Type.displayCutout());
                v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
                if (systemDark!=ui.dark) {
                    android.graphics.Insets navigation=insets.getInsets(WindowInsets.Type.navigationBars());
                    nav[0]=navigation.left; nav[1]=navigation.right; nav[2]=navigation.bottom;
                    updateNav.run();
                }
                return WindowInsets.CONSUMED;
            });
        }
        LinearLayout content = root;
        final android.widget.ScrollView largeScroll = largeText ? new android.widget.ScrollView(a) : null;
        if (largeText) {
            // Keep map, status, and actions reachable without shrinking the user's font.
            content = ui.stack(true);
            largeScroll.addView(content, MATCH_PARENT, WRAP_CONTENT);
            root.addView(largeScroll, MATCH_PARENT, MATCH_PARENT);
        }
        LinearLayout bar = ui.stack(false);
        bar.setPadding(ui.dp(20), 0, ui.dp(5), 0);
        ImageView logo = new ImageView(a);
        logo.setImageDrawable(ui.drawable(R.drawable.ic_route, 30, BLUE));
        bar.addView(logo, ui.dp(30), ui.dp(30));
        TextView brand = ui.text(ui.retro?"WAYLOG ’85":"Waylog", 28, ui.retro?RED:ui.flightDeck?BLUE:INK, true);
        brand.setTypeface(ui.retro?Typeface.create(Typeface.MONOSPACE,Typeface.BOLD_ITALIC):ui.flightDeck?Typeface.create(Typeface.MONOSPACE,Typeface.BOLD):Typeface.DEFAULT_BOLD);
        brand.setLetterSpacing(-.045f);
        brand.setPadding(ui.dp(10), 0, ui.dp(6), 0);
        if (largeText) reflow(brand); else ui.singleLine(brand, 15, 28);
        bar.addView(brand, ui.flex(largeText ? WRAP_CONTENT : 48));
        LinearLayout badge = ui.stack(false);
        badge.setPadding(ui.dp(11), ui.dp(7), ui.dp(11), ui.dp(7));
        dot = new View(a);
        badge.addView(dot, ui.dp(8), ui.dp(8));
        status = ui.text("", 13, MUTED, true);
        status.setPadding(ui.dp(7), 0, 0, 0);
        badge.addView(status);
        if (!largeText) bar.addView(badge);
        more = ui.icon(R.drawable.ic_more, "More options", 48);
        more.setImageDrawable(ui.drawable(R.drawable.ic_more, 23, BLUE));
        bar.addView(more);
        content.addView(bar, ui.row(largeText ? WRAP_CONTENT : split ? 48 : 58));
        if (largeText) content.addView(badge, ui.row(WRAP_CONTENT));

        LinearLayout nav = ui.stack(false);
        nav.setPadding(ui.dp(6),0,ui.dp(6),ui.dp(5));
        timeline=tab(nav,ui.text("Timeline",14,BLUE,true), R.drawable.ic_timeline);
        replay=tab(nav,ui.text("Replay",14,BLUE,true), R.drawable.ic_playback);
        LinearLayout second = largeText ? ui.stack(false) : nav;
        insights=tab(second,ui.text("Insights",14,BLUE,true), R.drawable.ic_insights);
        intervalLabel = ui.text("",14,BLUE,true);
        battery=tab(second,intervalLabel, R.drawable.ic_energy);
        content.addView(nav,ui.row(largeText ? WRAP_CONTENT : split ? 46 : 53));
        if (largeText) content.addView(second,ui.row(WRAP_CONTENT));
        ui.rule(content,0);

        TextView controlsLink = largeText ? ui.button("Tracking controls",0,SKY,BLUE) : null;
        if (largeText) {
            reflow(controlsLink); controlsLink.setMinHeight(ui.dp(48));
            content.addView(controlsLink,ui.row(WRAP_CONTENT));
        }
        LinearLayout body = ui.stack(!split);
        content.addView(body, largeText ? ui.row(WRAP_CONTENT) : new LinearLayout.LayoutParams(MATCH_PARENT, 0, 1));
        FrameLayout panel = new FrameLayout(a);
        body.addView(panel, largeText ? ui.row(340) : split ? ui.flex(MATCH_PARENT) : new LinearLayout.LayoutParams(MATCH_PARENT, 0, 1));
        map = new MapView(a, new CloseupTileProvider(a));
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
        map.getMapOverlay().setLoadingBackgroundColor(ui.dark?CLOUD:0xffedf3f2);
        map.getMapOverlay().setLoadingLineColor(ui.dark?RULE:0xffdce6e4);
        ColorMatrix style = new ColorMatrix();
        style.setSaturation(.65f);
        style.postConcat(new ColorMatrix(new float[] {
                .82f,0,0,0,46, 0,.82f,0,0,46, 0,0,.82f,0,46, 0,0,0,1,0}));
        map.getMapOverlay().setColorFilter(new ColorMatrixColorFilter(style));
        overlay = new RouteOverlay(ui, select, stopFollowing);
        map.getOverlays().add(overlay);
        panel.addView(map, MATCH_PARENT, MATCH_PARENT);
        if (largeText) map.setOnTouchListener((v,event) -> {
            int action=event.getActionMasked();
            v.getParent().requestDisallowInterceptTouchEvent(
                    action!=android.view.MotionEvent.ACTION_UP && action!=android.view.MotionEvent.ACTION_CANCEL);
            return false; // keep native map pan/zoom handling
        });

        period = ui.button("Today", 0, WHITE, INK);
        ui.adorn(period, R.drawable.ic_calendar, R.drawable.ic_chevron, BLUE);
        ui.clickable(period,WHITE,24);
        period.setElevation(ui.dp(3));
        period.setMaxWidth(ui.dp(Math.max(160, a.getResources().getConfiguration().screenWidthDp
                - (split ? 410 : 105))));
        FrameLayout.LayoutParams filter = ui.floating(Gravity.TOP | Gravity.START, 16);
        filter.height = ui.dp(48);
        panel.addView(period, filter);
        expedition=ui.button("Explore",R.drawable.ic_explore,WHITE,BLUE);
        ui.clickable(expedition,WHITE,24);
        expedition.setElevation(ui.dp(3));
        FrameLayout.LayoutParams extra=ui.floating(Gravity.TOP|Gravity.START,16);
        extra.height=ui.dp(46);
        extra.topMargin=ui.dp(72);
        panel.addView(expedition,extra);

        LinearLayout tools = ui.group();
        tools.setElevation(ui.dp(3));
        layers = mapControl(tools, R.drawable.ic_layers, "Layers");
        LinearLayout zoom = ui.stack(true);
        ui.rule(zoom,0);
        ImageView in = mapControl(zoom,R.drawable.ic_plus, "Zoom in");
        in.setOnClickListener(v -> map.getController().zoomIn());
        ui.rule(zoom,0);
        ImageView out = mapControl(zoom,R.drawable.ic_minus, "Zoom out");
        out.setOnClickListener(v -> map.getController().zoomOut());
        tools.addView(zoom, ui.row(WRAP_CONTENT));
        panel.addView(tools, ui.floating(Gravity.TOP | Gravity.END, 16));

        LinearLayout actions = ui.group();
        actions.setElevation(ui.dp(3));
        fit = mapControl(actions, R.drawable.ic_fit, "Fit entire route");
        actionRule = ui.rule(actions,0);
        latest = mapControl(actions, R.drawable.ic_locate, "Center on last point");
        FrameLayout.LayoutParams pin = ui.floating(Gravity.BOTTOM | Gravity.END, 16);
        pin.bottomMargin = ui.dp(split ? 12 : 38);
        panel.addView(actions, pin);
        panel.addOnLayoutChangeListener((v, l,t,r,b,ol,ot,or,ob) -> {
            zoom.setVisibility(b-t<ui.dp(310)?View.GONE:View.VISIBLE);
            expedition.setVisibility(b-t<ui.dp(320)?View.GONE:View.VISIBLE);
        });

        attribution = ui.text("© OpenStreetMap contributors", 11, INK, false);
        attribution.setPadding(ui.dp(6), ui.dp(4), ui.dp(6), ui.dp(4));
        ui.clickable(attribution, WHITE, 5);
        FrameLayout.LayoutParams credit = ui.floating(Gravity.BOTTOM | Gravity.START, 8);
        credit.bottomMargin = ui.dp(split ? 8 : 30);
        panel.addView(attribution, credit);

        zoomBadge = ui.text("Enlarged map · no extra detail", 11, INK, false);
        zoomBadge.setPadding(ui.dp(6), ui.dp(4), ui.dp(6), ui.dp(4));
        zoomBadge.setBackground(ui.box(WHITE, 5));
        zoomBadge.setVisibility(View.GONE);
        FrameLayout.LayoutParams enlarged = ui.floating(Gravity.BOTTOM | Gravity.START, 8);
        enlarged.bottomMargin = credit.bottomMargin + ui.dp(30);
        panel.addView(zoomBadge, enlarged);
        map.addMapListener(new MapListener() {
            @Override public boolean onScroll(ScrollEvent event) { return false; }
            @Override public boolean onZoom(ZoomEvent event) {
                updateZoomBadge();
                return false;
            }
        });
        applyZoomLimit();

        LinearLayout sheet = ui.stack(true);
        sheet.setPadding(ui.dp(18), ui.dp(10), ui.dp(18), ui.dp(14));
        sheet.setBackground(ui.surface(split ? 0 : 26));
        sheet.setElevation(ui.dp(4));
        LinearLayout.LayoutParams card = split ?
                new LinearLayout.LayoutParams(ui.dp(310), MATCH_PARENT) : ui.row(WRAP_CONTENT);
        if (!split && !largeText) card.topMargin = ui.dp(-20);
        body.addView(sheet, card);
        if (largeText) controlsLink.setOnClickListener(v -> {
            android.graphics.Rect bounds=new android.graphics.Rect();
            sheet.getDrawingRect(bounds);
            largeScroll.offsetDescendantRectToMyCoords(sheet,bounds);
            largeScroll.smoothScrollTo(0,bounds.top);
        });
        guidance=ui.button("",0,SKY,BLUE);
        guidance.setVisibility(View.GONE);
        if (largeText) { reflow(guidance); guidance.setMinHeight(ui.dp(48)); }
        sheet.addView(guidance,ui.row(largeText ? WRAP_CONTENT : 44));
        summary = ui.stack(true);
        sheet.addView(summary, ui.row(largeText ? WRAP_CONTENT : 108));
        overview = ui.stack(true);
        LinearLayout stats = ui.stack(largeText);
        String[] labels = {"Distance", "Tracked time", "GPS points"};
        for (int i = 0; i < 3; i++) {
            if (i != 0 && !largeText) {
                View rule = new View(a);
                rule.setBackgroundColor(RULE);
                stats.addView(rule, ui.hairline(), ui.dp(35));
            }
            LinearLayout column = ui.stack(true);
            column.setGravity(Gravity.CENTER);
            TextView label = ui.text(labels[i], 13, MUTED, false);
            if (largeText) reflow(label); else ui.singleLine(label, 10, 13);
            label.setGravity(Gravity.CENTER);
            TextView value = values[i] = ui.text("", 24, INK, true);
            value.setTypeface(Typeface.DEFAULT_BOLD);
            value.setLetterSpacing(-.025f);
            if (largeText) reflow(value); else ui.singleLine(value, 12, 24);
            value.setGravity(Gravity.CENTER);
            value.setPadding(ui.dp(4), 0, ui.dp(4), 0);
            column.addView(value, ui.row(largeText ? WRAP_CONTENT : 33));
            column.addView(label, ui.row(largeText ? WRAP_CONTENT : 21));
            stats.addView(column, largeText ? ui.row(WRAP_CONTENT) : ui.flex(60));
        }
        overview.addView(stats, ui.row(largeText ? WRAP_CONTENT : 62));
        summaryLine = ui.text("", 14, BLUE, false);
        summaryLine.setGravity(Gravity.CENTER);
        if (largeText) reflow(summaryLine); else ui.singleLine(summaryLine, 11, 14);
        overview.addView(summaryLine, ui.row(largeText ? WRAP_CONTENT : 32));
        summary.addView(overview, ui.row(largeText ? WRAP_CONTENT : MATCH_PARENT));

        empty = ui.stack(false);
        ImageView route = new ImageView(a);
        route.setImageDrawable(ui.drawable(R.drawable.ic_route, 25, BLUE));
        route.setBackground(ui.box(SKY, 15));
        route.setPadding(ui.dp(11), ui.dp(11), ui.dp(11), ui.dp(11));
        empty.addView(route, ui.dp(48), ui.dp(48));
        LinearLayout intro = ui.stack(true);
        intro.setPadding(ui.dp(14), 0, 0, 0);
        emptyTitle = ui.text("", 20, INK, true);
        emptyTitle.setTypeface(Typeface.DEFAULT_BOLD);
        if (largeText) reflow(emptyTitle); else ui.singleLine(emptyTitle, 14, 20);
        intro.addView(emptyTitle, ui.row(largeText ? WRAP_CONTENT : 29));
        emptyText = ui.text("", 14, MUTED, false);
        emptyText.setLineSpacing(ui.dp(2), 1.05f);
        if (!largeText) emptyText.setAutoSizeTextTypeUniformWithConfiguration(11, 14, 1,
                android.util.TypedValue.COMPLEX_UNIT_SP);
        intro.addView(emptyText, ui.row(largeText ? WRAP_CONTENT : 46));
        empty.addView(intro, ui.flex(WRAP_CONTENT));
        summary.addView(empty, ui.row(largeText ? WRAP_CONTENT : MATCH_PARENT));

        selection = ui.stack(true);
        LinearLayout info = ui.stack(false);
        stamp = ui.text("", 19, INK, true);
        stamp.setTypeface(Typeface.DEFAULT_BOLD);
        if (largeText) reflow(stamp); else ui.singleLine(stamp, 11, 20);
        info.addView(stamp, ui.flex(largeText ? WRAP_CONTENT : 44));
        previous = step(info, R.drawable.ic_back, "Previous point", -1);
        next = step(info, R.drawable.ic_forward, "Next point", 1);
        dismiss = step(info, R.drawable.ic_close, "Close point", 0);
        selection.addView(info, ui.row(largeText ? WRAP_CONTENT : 48));
        coord = ui.text("", 14, MUTED, false);
        coord.setLineSpacing(ui.dp(3), 1.1f);
        selection.addView(coord, ui.row(largeText ? WRAP_CONTENT : 52));
        summary.addView(selection, ui.row(largeText ? WRAP_CONTENT : MATCH_PARENT));

        playback=ui.stack(largeText);
        play=ui.button("Play",0,BLUE,WHITE);
        rate=ui.button("10×",0,CLOUD,INK);
        done=ui.button("End",0,CLOUD,INK);
        scrub=new android.widget.SeekBar(a);
        scrub.setContentDescription("Replay position");
        if (largeText) {
            for (TextView button : new TextView[]{play,rate,done}) {
                reflow(button); button.setMinHeight(ui.dp(48));
            }
            playback.addView(play,ui.row(WRAP_CONTENT));
            playback.addView(scrub,ui.row(48));
            playback.addView(rate,ui.row(WRAP_CONTENT));
            playback.addView(done,ui.row(WRAP_CONTENT));
        } else {
            playback.addView(play,ui.dp(72),ui.dp(48));
            playback.addView(scrub,ui.flex(48));
            playback.addView(rate,ui.dp(65),ui.dp(48));
            playback.addView(done,ui.dp(59),ui.dp(48));
        }
        playback.setVisibility(View.GONE);
        sheet.addView(playback,ui.row(largeText ? WRAP_CONTENT : 56));

        LinearLayout buttons = ui.stack(largeText);
        record = ui.button("", R.drawable.ic_record, BLUE, WHITE);
        if (largeText) { reflow(record); record.setMinHeight(ui.dp(56)); }
        buttons.addView(record, largeText ? ui.row(WRAP_CONTENT) : ui.flex(56));
        export = ui.button("Export", R.drawable.ic_export, SKY, BLUE);
        boolean compact = split || a.getResources().getConfiguration().screenWidthDp < 360;
        LinearLayout.LayoutParams save = new LinearLayout.LayoutParams(ui.dp(compact ? 106 : 123), ui.dp(56));
        if (compact) {
            export.setPadding(ui.dp(9),0,ui.dp(9),0);
            record.setPadding(ui.dp(10),0,ui.dp(10),0);
        }
        if (largeText) {
            reflow(export); export.setMinHeight(ui.dp(56));
            save = ui.row(WRAP_CONTENT); save.topMargin = ui.dp(8);
        } else save.setMarginStart(ui.dp(12));
        buttons.addView(export, save);
        sheet.addView(buttons, ui.row(largeText ? WRAP_CONTENT : 62));
        if (largeText) {
            TextView back=ui.button("Map and navigation",0,SKY,BLUE);
            reflow(back); back.setMinHeight(ui.dp(48));
            sheet.addView(back,ui.row(WRAP_CONTENT));
            back.setOnClickListener(v -> largeScroll.smoothScrollTo(0,0));
        }
    }

    void applyZoomLimit() {
        double maximum = CloseupTiles.nativeMax(map.getTileProvider().getTileSource()) + CloseupTiles.EXTRA;
        map.setMaxZoomLevel(maximum);
        if (map.getZoomLevelDouble() > maximum) map.getController().setZoom(maximum);
        updateZoomBadge();
    }

    private void updateZoomBadge() {
        int nativeZoom = CloseupTiles.nativeMax(map.getTileProvider().getTileSource());
        zoomBadge.setVisibility(map.getZoomLevelDouble() > nativeZoom ? View.VISIBLE : View.GONE);
    }

    private LinearLayout tab(LinearLayout nav,TextView label,int icon) {
        if (nav.getChildCount() > 0) {
            View line = new View(ui.activity);
            line.setBackgroundColor(RULE);
            nav.addView(line, ui.hairline(),ui.dp(17));
        }
        LinearLayout cell = ui.stack(false);
        cell.setGravity(Gravity.CENTER);
        cell.setPadding(ui.dp(4),0,ui.dp(4),0);
        ui.clickable(cell, WHITE, 12);
        if (!largeText && ui.activity.getResources().getConfiguration().screenWidthDp >= 384) {
            ImageView mark = new ImageView(ui.activity);
            mark.setImageDrawable(ui.drawable(icon,18,BLUE));
            LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(ui.dp(18), ui.dp(18));
            size.setMarginEnd(ui.dp(5));
            cell.addView(mark, size);
        }
        if (largeText) { reflow(label); label.setGravity(Gravity.CENTER); cell.setMinimumHeight(ui.dp(48)); }
        else ui.singleLine(label,10,14);
        cell.addView(label,largeText ? MATCH_PARENT : WRAP_CONTENT,largeText ? WRAP_CONTENT : MATCH_PARENT);
        nav.addView(cell,ui.flex(largeText ? WRAP_CONTENT : MATCH_PARENT));
        return cell;
    }

    private void reflow(TextView text) {
        text.setAutoSizeTextTypeWithDefaults(TextView.AUTO_SIZE_TEXT_TYPE_NONE);
        text.setSingleLine(false);
        text.setEllipsize(null);
        text.setIncludeFontPadding(true);
    }

    private ImageView step(LinearLayout parent, int image, String description, int offset) {
        ImageView action = ui.icon(image, description, split ? 39 : 44);
        action.setOnClickListener(v -> select.accept(offset == 0 ? -1 : index + offset));
        parent.addView(action);
        return action;
    }

    private ImageView mapControl(LinearLayout parent, int image, String description) {
        ImageView button = ui.icon(image, description, 48);
        button.setImageDrawable(ui.drawable(image,22,BLUE));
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
        int tone = !active ? MUTED : waiting ? (ui.dark?0xffffc078:0xff915309) : (ui.dark?GREEN:0xff11733b);
        dot.setBackground(ui.box(tone, 8));
        status.setTextColor(tone);
        status.setText(switch (state) {
            case WAITING -> ((WaylogApp)ui.activity.getApplication()).inPrivateZone ? "Private" : ((WaylogApp)ui.activity.getApplication()).smartWaiting ? "Armed" : "Finding GPS";
            case RECORDING -> "Tracking";
            case NO_GPS -> "GPS off";
            case OFF -> "Stopped";
        });
        record.setText(active ? "Stop tracking" : "Start tracking");
        ui.adorn(record, active ? R.drawable.ic_stop : R.drawable.ic_record, 0, WHITE);
        ui.clickable(record, active ? RED : BLUE, 15);
        export.setEnabled(!exporting);
        export.setText(exporting ? "Saving…" : "Export");
    }

    void display(Track track, TimeRange range, int selected, Status state, boolean loading) {
        WaylogApp current=(WaylogApp) ui.activity.getApplication();
        int interval = current.activeSeconds>0 ? current.activeSeconds : Prefs.seconds(ui.activity);
        String gps = (Prefs.prefs(ui.activity).getBoolean("adaptive",false)?"Auto · ":"GPS · ")+PowerLog.label(interval);
        if (!gps.contentEquals(intervalLabel.getText())) {
            intervalLabel.setText(gps);
            battery.setContentDescription("GPS interval and battery, " + gps);
        }
        boolean hasPoints = track.count > 0;
        String title = rangeTitle(range);
        period.setText(title);
        period.setContentDescription("Choose time period, " + title);
        latest.setVisibility(hasPoints ? View.VISIBLE : View.GONE);
        fit.setVisibility(track.count > 1 ? View.VISIBLE : View.GONE);
        actionRule.setVisibility(fit.getVisibility());
        overview.setVisibility(hasPoints && selected < 0 ? View.VISIBLE : View.GONE);
        empty.setVisibility(hasPoints ? View.GONE : View.VISIBLE);
        selection.setVisibility(selected >= 0 ? View.VISIBLE : View.GONE);
        showPoint(track, selected);
        if (selected >= 0) return;
        if (hasPoints) {
            String distance = Journey.distance(track.distance);
            values[0].setText(distance);
            long seconds = track.duration / 1000;
            values[1].setText(seconds >= 3600 ? String.format(Locale.getDefault(),
                    "%dh %02dm", seconds / 3600, seconds / 60 % 60) :
                    String.format(Locale.getDefault(), "%dm %02ds", seconds / 60, seconds % 60));
            values[2].setText(String.format(Locale.getDefault(), "%,d", track.count));
            summaryLine.setText(track.stepSamples>0 ? String.format(Locale.getDefault(),"%,d walking steps  ·  Steps & health",track.steps) :
                    track.count > track.fixes.size() ? "Simplified map  ·  Export includes every point" :
                    "Tap the route for timestamps");
            summaryLine.setOnClickListener(v -> {
                if (track.stepSamples>0) ((MainActivity)ui.activity).fitness.show();
                else select.accept(track.fixes.size()-1);
            });
            summaryLine.setContentDescription(track.stepSamples>0?summaryLine.getText():"Inspect last point");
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
            message("Ready to track", "Records every "+interval+" second"+(interval==1?"":"s")+", even with the screen off.");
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
            stamp.setText(label+(point.steps>=0?" · "+point.steps+" steps":""));
            String accuracy = Float.isNaN(point.accuracy) ? "" : "   ·   ±" + Units.current().height(point.accuracy);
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
