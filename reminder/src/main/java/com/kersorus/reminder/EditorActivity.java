package com.kersorus.reminder;

import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.app.Dialog;
import android.app.DialogFragment;
import android.app.TimePickerDialog;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.os.Bundle;
import android.text.InputFilter;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.AdapterView;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.Map;

public final class EditorActivity extends Screen {
    private static final String[] MODES = {"Без повтора", "Каждый день", "Каждые N дней", "По дням недели"};
    private long id;
    private LocalDate first, last, openedDay;
    private int start, end, mode, mask, color;
    private boolean range;
    private EditText name, every, note;
    private Spinner meal;
    private Button dateButton, lastButton, startButton, endButton;
    private TextView colorLabel, validation;
    private LinearLayout form, intervalField, weekdaysField, swatches;
    private final Button[] weekButtons = new Button[7];

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        id = getIntent().getLongExtra(ReminderReceiver.EVENT, 0);
        openedDay = LocalDate.ofEpochDay(getIntent().getLongExtra(ReminderReceiver.DAY, LocalDate.now().toEpochDay()));
        Event existing = id == 0 ? null : CalendarStore.get(this).find(id);
        if (id != 0 && existing == null) { finish(); return; }
        first = existing == null ? openedDay : existing.firstDay;
        last = existing == null ? null : existing.lastDay;
        LocalTime now = LocalTime.now();
        int next = Math.min(1439, ((now.getHour() * 60 + now.getMinute() + 30) / 15) * 15);
        start = existing != null ? existing.start : first.equals(LocalDate.now()) ? next : 540;
        range = existing != null && existing.end >= 0;
        end = range ? existing.end : Math.min(start + 60, 1439);
        color = existing == null ? Labels.COLORS[0] : existing.color;
        mode = existing == null ? 0 : existing.weekdays != 0 ? 3 : Math.min(existing.interval, 2);
        mask = mode == 3 ? existing.weekdays : Event.dayBit(first);
        String title = existing == null ? "" : existing.title;
        String count = mode == 2 ? Integer.toString(existing.interval) : "2";
        int mealChoice = existing == null ? 0 : existing.meal;
        String details = existing == null ? "" : existing.note;
        if (state != null) {
            first = LocalDate.ofEpochDay(state.getLong("first"));
            last = state.containsKey("last") ? LocalDate.ofEpochDay(state.getLong("last")) : null;
            start = state.getInt("start"); end = state.getInt("end");
            range = state.getBoolean("range"); mode = state.getInt("mode");
            mask = state.getInt("mask"); color = state.getInt("color");
            title = state.getString("title"); count = state.getString("count");
            mealChoice = state.getInt("meal"); details = state.getString("note", "");
        }
        build(title, count, mealChoice, details);
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putLong("first", first.toEpochDay());
        if (last != null) state.putLong("last", last.toEpochDay());
        state.putInt("start", start); state.putInt("end", end);
        state.putBoolean("range", range); state.putInt("mode", mode);
        state.putInt("mask", mask); state.putInt("color", color);
        state.putString("title", name.getText().toString());
        state.putString("count", every.getText().toString());
        state.putInt("meal", meal.getSelectedItemPosition());
        state.putString("note", note.getText().toString());
    }

    private void build(String title, String count, int mealChoice, String details) {
        LinearLayout bar = row();
        pad(bar, 8, 4);
        bar.addView(iconButton(R.drawable.ic_previous, "Назад", this::finish), dp(48), dp(48));
        bar.addView(text(id == 0 ? "Новое событие" : "Изменить событие", 24, ink, "serif"), weight());
        root.addView(bar);

        LinearLayout center = column();
        center.setGravity(Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        center.setFocusableInTouchMode(true);
        form = column();
        pad(form, 20, 10);
        boolean wide = getResources().getConfiguration().screenWidthDp >= 620;
        center.addView(form, wide ? dp(560) : FILL, WRAP);
        root.addView(scroll(center), new LinearLayout.LayoutParams(FILL, 0, 1));

        LinearLayout group = section(form, null);
        TextView nameLabel = label(group, "Название");
        name = input(title, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        name.setId(View.generateViewId());
        nameLabel.setLabelFor(name.getId());
        name.setSingleLine(true);
        name.setHint("Например, полить цветы");
        name.setFilters(new InputFilter[]{new InputFilter.LengthFilter(180)});
        group.addView(name);
        group = section(form, "Расписание");
        label(group, "Дата начала");
        dateButton = pickerButton(() -> new DatePickerDialog(this, (picker, y, m, d) -> {
            first = LocalDate.of(y, m + 1, d);
            datesAndTimes();
        }, first.getYear(), first.getMonthValue() - 1, first.getDayOfMonth()).show());
        group.addView(dateButton);
        label(group, "Дата окончания включительно");
        lastButton = pickerButton(this::pickLastDay);
        group.addView(lastButton);

        label(group, "Время события");
        LinearLayout times = row();
        startButton = pickerButton(() -> pickTime(true));
        endButton = pickerButton(() -> pickTime(false));
        times.addView(startButton, weight());
        times.addView(endButton, weight());
        group.addView(times);
        CheckBox duration = new CheckBox(this);
        duration.setText("Указать время окончания");
        duration.setTextColor(ink);
        duration.setTextSize(15);
        duration.setMinHeight(dp(48));
        duration.setButtonTintList(ColorStateList.valueOf(accent));
        duration.setChecked(range);
        duration.setOnCheckedChangeListener((box, value) -> {
            range = value;
            datesAndTimes();
        });
        group.addView(duration);
        datesAndTimes();

        label(group, "Повтор");
        Spinner repeat = choices(group, "Периодичность", MODES, mode);
        intervalField = column();
        label(intervalField, "Интервал в днях");
        every = input(count, InputType.TYPE_CLASS_NUMBER);
        every.setSingleLine(true);
        every.setContentDescription("Интервал в днях");
        every.setFilters(new InputFilter[]{new InputFilter.LengthFilter(5)});
        intervalField.addView(every);
        group.addView(intervalField);
        weekdaysField = column();
        group.addView(weekdaysField);
        buildWeekdays();
        updateMode();
        repeat.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int position, long itemId) {
                mode = position;
                updateMode();
            }
            @Override public void onNothingSelected(AdapterView<?> parent) {}
        });

        group = section(form, "Оформление и детали");
        colorLabel = label(group, "");
        swatches = column();
        group.addView(swatches);
        drawColors();
        group.addView(button("Добавить свой цвет", false, () -> ColorPickerDialog.open(this, color)));
        label(group, "Приём пищи");
        meal = choices(group, "Приём пищи", Labels.MEALS, mealChoice);
        label(group, "Заметка");
        note = input(details, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        note.setHint("Например, где лежит лейка");
        note.setContentDescription("Заметка");
        note.setMaxLines(5);
        note.setFilters(new InputFilter[]{new InputFilter.LengthFilter(500)});
        group.addView(note);
        gap(form, 18);
        TextView help = text(ReminderOptions.summary(this), 14, muted, "sans-serif");
        form.addView(help);
        validation = text("", 15, errorColor, "sans-serif-medium");
        validation.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        form.addView(validation);
        if (id != 0) {
            gap(form, 15);
            form.addView(button("Удалить событие", false, this::confirmDelete));
        }
        LinearLayout footer = column();
        footer.setGravity(Gravity.CENTER_HORIZONTAL);
        pad(footer, 16, 8);
        footer.addView(button("Сохранить", true, this::save), wide ? dp(520) : FILL, WRAP);
        root.addView(footer);
    }

    private void pickLastDay() {
        new LastDayPicker().show(getFragmentManager(), "last-day");
    }

    public static final class LastDayPicker extends DialogFragment {
        @Override public Dialog onCreateDialog(Bundle state) {
            return ((EditorActivity) getActivity()).lastDayPicker();
        }
    }

    private DatePickerDialog lastDayPicker() {
        LocalDate initial = last == null || last.isBefore(first) ? first : last;
        DatePickerDialog picker = new DatePickerDialog(this, (v, y, m, d) -> {
            last = LocalDate.of(y, m + 1, d);
            datesAndTimes();
        }, initial.getYear(), initial.getMonthValue() - 1, initial.getDayOfMonth());
        picker.getDatePicker().setMinDate(first.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli());
        picker.setButton(AlertDialog.BUTTON_NEUTRAL, "Без окончания", (dialog, which) -> {
            last = null;
            datesAndTimes();
        });
        return picker;
    }

    private EditText input(String value, int type) {
        EditText edit = new EditText(this);
        edit.setInputType(type);
        edit.setText(value);
        edit.setTextSize(17);
        edit.setTextColor(ink);
        edit.setHintTextColor(muted);
        edit.setMinHeight(dp(48));
        outlineField(edit);
        pad(edit, 12, 9);
        return edit;
    }

    private void datesAndTimes() {
        dateButton.setText(first.format(Labels.FULL_DATE));
        lastButton.setText(last == null ? "Без окончания" : last.format(Labels.FULL_DATE));
        lastButton.setContentDescription("Дата окончания, " + lastButton.getText());
        startButton.setText((range ? "С " : "") + Labels.time(start));
        startButton.setContentDescription("Время начала, " + Labels.time(start));
        endButton.setText("До " + Labels.time(end));
        endButton.setContentDescription("Время окончания, " + Labels.time(end));
        endButton.setVisibility(range ? View.VISIBLE : View.GONE);
        LinearLayout.LayoutParams params = weight();
        params.leftMargin = dp(8);
        endButton.setLayoutParams(params);
    }

    private void pickTime(boolean isStart) {
        int value = isStart ? start : end;
        new TimePickerDialog(this, (picker, hour, minute) -> {
            if (isStart) {
                start = hour * 60 + minute;
                if (end <= start) end = Math.min(1439, start + 60);
            } else {
                end = hour * 60 + minute;
            }
            datesAndTimes();
        }, value / 60, value % 60, true).show();
    }

    private void buildWeekdays() {
        boolean large = getResources().getConfiguration().fontScale > 1.15f
                || getResources().getConfiguration().screenWidthDp < 360;
        LinearLayout line = row();
        weekdaysField.addView(line);
        for (int i = 0; i < Labels.DAYS.length; i++) {
            if (large && i == 4) {
                line = row();
                weekdaysField.addView(line);
            }
            final int bit = 1 << i;
            Button day = button(Labels.DAYS[i], false, () -> {
                mask ^= bit;
                updateMode();
            });
            pad(day, 0, 4);
            weekButtons[i] = day;
            line.addView(day, weight());
        }
    }

    private void updateMode() {
        intervalField.setVisibility(mode == 2 ? View.VISIBLE : View.GONE);
        weekdaysField.setVisibility(mode == 3 ? View.VISIBLE : View.GONE);
        for (int i = 0; i < weekButtons.length; i++) {
            boolean chosen = (mask & (1 << i)) != 0;
            weekButtons[i].setSelected(chosen);
            weekButtons[i].setTextColor(chosen ? onAccent : accent);
            touch(weekButtons[i], chosen ? accent : paper, 15, 0);
        }
    }

    void chooseCustomColor(int choice, String label) {
        CalendarStore.get(this).saveColor(choice, label);
        CloudSync.changed(this);
        color = choice;
        drawColors();
    }

    private void drawColors() {
        swatches.removeAllViews();
        int formWidth = Math.min(560, getResources().getConfiguration().screenWidthDp) - 72;
        int columns = Math.max(1, Math.min(6, formWidth / 48));
        Map<Integer, String> palette = CalendarStore.get(this).palette();
        LinearLayout line = null;
        int index = 0;
        for (Map.Entry<Integer, String> entry : palette.entrySet()) {
            if (index++ % columns == 0) {
                line = row();
                line.setWeightSum(columns);
                swatches.addView(line);
            }
            int choice = entry.getKey();
            boolean picked = color == choice;
            if (picked) colorLabel.setText("Цвет · " + entry.getValue());
            LinearLayout cell = column();
            cell.setGravity(Gravity.CENTER);
            cell.setMinimumHeight(dp(48));
            cell.setSelected(picked);
            cell.setContentDescription(entry.getValue());
            touch(cell, Color.TRANSPARENT, 12, 0);
            TextView mark = text(picked ? "✓" : "", 20, Color.luminance(choice) > 0.18 ? Color.BLACK : Color.WHITE, "sans-serif-medium");
            mark.setGravity(Gravity.CENTER);
            mark.setBackground(shape(choice, 20, lineColor));
            cell.addView(mark, dp(32), dp(32));
            cell.setOnClickListener(v -> { color = choice; drawColors(); });
            line.addView(cell, weight());
        }
    }

    private void save() {
        String title = name.getText().toString().trim();
        if (title.isEmpty()) {
            name.setError("Введите название события");
            name.requestFocus();
            return;
        }
        if (range && end <= start) {
            error("Выберите время окончания позже начала в тот же день", endButton);
            return;
        }
        if (last != null && last.isBefore(first)) {
            error("Дата окончания должна быть в день начала или позже", lastButton);
            return;
        }
        int interval = mode == 1 ? 1 : 0;
        if (mode == 2) {
            try { interval = Integer.parseInt(every.getText().toString()); }
            catch (NumberFormatException ignored) { interval = 0; }
            if (interval < 1) {
                every.setError("Введите число дней от 1");
                every.requestFocus();
                return;
            }
        }
        if (mode == 3 && mask == 0) {
            error("Выберите хотя бы один день недели", weekButtons[0]);
            return;
        }
        Event event = new Event(id, title, first, start, range ? end : -1,
                interval, mode == 3 ? mask : 0, color, last, meal.getSelectedItemPosition(),
                note.getText().toString().trim(), 0);
        if (event.onOrAfter(first) == null) {
            error("В выбранный период не попадает ни один отмеченный день недели", lastButton);
            return;
        }
        long saved = CalendarStore.get(this).save(event);
        if (saved == 0) { finish(); return; }
        CloudSync.changed(this);
        if (id != 0) ReminderReceiver.clearVisible(this, id);
        ReminderReceiver.refreshVisibleTitles(this);
        ReminderReceiver.arm(this);
        LocalDate day = event.occursOn(openedDay) ? openedDay : event.onOrAfter(first);
        setResult(RESULT_OK, new Intent().putExtra(ReminderReceiver.DAY, day.toEpochDay()).putExtra("saved", true));
        finish();
    }

    private void error(String message, View field) {
        validation.setText(message);
        new AlertDialog.Builder(this).setMessage(message).setPositiveButton("Исправить",
                (dialog, which) -> field.requestFocus()).show();
    }

    private void confirmDelete() {
        Event event = CalendarStore.get(this).find(id);
        String message = event != null && event.repeats()
                ? "Удалить все повторения и отметки выполнения этого события?" : "Удалить это событие?";
        new AlertDialog.Builder(this).setMessage(message).setNegativeButton("Отмена", null)
                .setPositiveButton("Удалить", (dialog, which) -> {
                    CalendarStore.get(this).remove(id);
                    CloudSync.changed(this);
                    ReminderReceiver.clearVisible(this, id);
                    ReminderReceiver.refreshVisibleTitles(this);
                    ReminderReceiver.arm(this);
                    setResult(RESULT_OK, new Intent().putExtra(ReminderReceiver.DAY, openedDay.toEpochDay()));
                    finish();
                }).show();
    }
}
