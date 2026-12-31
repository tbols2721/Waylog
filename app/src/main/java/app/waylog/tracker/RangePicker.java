package app.waylog.tracker;

import android.app.DatePickerDialog;
import android.app.TimePickerDialog;
import android.text.format.DateFormat;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.function.Consumer;

import static app.waylog.tracker.Ui.*;

final class RangePicker {
    private final Ui ui;
    private final TrackerView view;
    private final Consumer<TimeRange> choose;
    private final String action;

    RangePicker(Ui ui, TrackerView view, Consumer<TimeRange> choose) {
        this(ui,view,choose,"Show route");
    }

    RangePicker(Ui ui,TrackerView view,Consumer<TimeRange> choose,String action) {
        this.action=action;
        this.ui = ui;
        this.view = view;
        this.choose = choose;
    }

    void show(TimeRange current) {
        Ui.Sheet sheet = ui.new Sheet("Time period");
        for (TimeRange.Kind kind : TimeRange.Kind.values()) {
            if (kind == TimeRange.Kind.CUSTOM) {
                sheet.option("Custom range", "Choose dates and times", R.drawable.ic_calendar,
                        current.kind == kind, () -> custom(current));
            } else {
                sheet.option(kind.title, null, 0, current.kind == kind,
                        () -> choose.accept(TimeRange.preset(kind)));
            }
        }
        sheet.show();
    }

    void custom(TimeRange current) {
        Ui.Sheet sheet = ui.new Sheet("Custom range");
        ZoneId zone = ZoneId.systemDefault();
        long from = current.kind == TimeRange.Kind.ALL
                ? TimeRange.preset(TimeRange.Kind.TODAY).start : current.start;
        long to = current.end == TimeRange.OPEN_END ? System.currentTimeMillis() : current.end - 1;
        Endpoint start = new Endpoint(sheet, "From", from, zone);
        Endpoint end = new Endpoint(sheet, "Through", to, zone);
        TextView note = ui.text("Includes the final minute. Times in " + zone.getId() + ".", 13, MUTED, false);
        sheet.content.addView(note, ui.row(58));
        TextView apply = ui.button(action, 0, BLUE, WHITE);
        apply.setOnClickListener(v -> {
            long first = start.value.toInstant().toEpochMilli();
            long until = end.value.plusMinutes(1).toInstant().toEpochMilli();
            if (first >= until) {
                note.setTextColor(RED);
                note.setText(R.string.invalid_range);
                return;
            }
            sheet.dialog.dismiss();
            choose.accept(TimeRange.custom(first, until));
        });
        sheet.content.addView(apply, ui.row(54));
        sheet.show();
    }

    private final class Endpoint {
        private ZonedDateTime value;
        private final String name;
        private final TextView date;
        private final TextView time;

        Endpoint(Ui.Sheet sheet, String name, long ms, ZoneId zone) {
            this.name = name;
            value = Instant.ofEpochMilli(ms).atZone(zone).truncatedTo(ChronoUnit.MINUTES);
            sheet.content.addView(ui.text(name, 14, MUTED, true), ui.row(38));
            LinearLayout row = ui.stack(false);
            date = ui.button("", R.drawable.ic_calendar, CLOUD, INK);
            time = ui.button("", R.drawable.ic_clock, CLOUD, INK);
            LinearLayout.LayoutParams day = ui.flex(53);
            day.setMarginEnd(ui.dp(10));
            day.weight = 1.3f;
            row.addView(date, day);
            row.addView(time, ui.flex(53));
            sheet.content.addView(row, ui.row(53));
            date.setOnClickListener(v -> new DatePickerDialog(ui.activity, (picker, year, month, d) -> {
                value = value.with(LocalDate.of(year, month + 1, d));
                refresh();
            }, value.getYear(), value.getMonthValue() - 1, value.getDayOfMonth()).show());
            time.setOnClickListener(v -> new TimePickerDialog(ui.activity, (picker, hour, minute) -> {
                value = value.withHour(hour).withMinute(minute);
                refresh();
            }, value.getHour(), value.getMinute(), DateFormat.is24HourFormat(ui.activity)).show());
            refresh();
        }

        void refresh() {
            long ms = value.toInstant().toEpochMilli();
            date.setText(view.format(ms, "MMM d, yyyy"));
            time.setText(view.time(ms, false));
            date.setContentDescription(name + " date, " + date.getText());
            time.setContentDescription(name + " time, " + time.getText());
        }
    }
}
