package com.kersorus.reminder;

import android.Manifest;
import android.app.DatePickerDialog;
import android.app.NotificationManager;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Paint;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

public final class CalendarActivity extends Screen {
    private static final int EDIT = 1, PERMISSION = 2;
    private LocalDate selected, today;
    private LinearLayout calendar, agenda;
    private List<Event> events;
    private final Runnable midnight = this::refreshDay;
    private final SharedPreferences.OnSharedPreferenceChangeListener syncListener = (p, key) -> {
        if ("updated".equals(key) && agenda != null) refresh();
    };

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        today = LocalDate.now();
        selected = state == null ? intentDay(getIntent(), today)
                : LocalDate.ofEpochDay(state.getLong(ReminderReceiver.DAY));
        buildScreen();
    }

    private LocalDate intentDay(Intent intent, LocalDate fallback) {
        long day = intent.getLongExtra(ReminderReceiver.DAY, fallback.toEpochDay());
        // The launcher activity may also receive intents from outside the application.
        return day >= LocalDate.of(1900, 1, 1).toEpochDay() && day <= LocalDate.of(2100, 12, 31).toEpochDay()
                ? LocalDate.ofEpochDay(day) : fallback;
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        selected = intentDay(intent, selected);
        refresh();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putLong(ReminderReceiver.DAY, selected.toEpochDay());
    }

    @Override protected void onResume() {
        super.onResume();
        CloudSync.state(this).registerOnSharedPreferenceChangeListener(syncListener);
        CloudSync.schedulePeriodic(this);
        if (System.currentTimeMillis() - CloudSync.state(this).getLong("last", 0) > 60000) CloudSync.changed(this);
        ReminderReceiver.deliverAndArm(this);
        refreshDay();
    }

    @Override protected void onPause() {
        CloudSync.state(this).unregisterOnSharedPreferenceChangeListener(syncListener);
        root.removeCallbacks(midnight);
        super.onPause();
    }

    @Override public void onWindowFocusChanged(boolean focus) {
        super.onWindowFocusChanged(focus);
        if (focus && agenda != null) refresh();
    }

    private void refreshDay() {
        ZonedDateTime now = ZonedDateTime.now();
        if (selected.equals(today)) selected = now.toLocalDate();
        today = now.toLocalDate();
        refresh();
        long next = today.plusDays(1).atStartOfDay(now.getZone()).toInstant().toEpochMilli();
        root.removeCallbacks(midnight);
        root.postDelayed(midnight, Math.max(1000L, next - System.currentTimeMillis() + 100L));
    }

    private void buildScreen() {
        LinearLayout bar = row();
        pad(bar, 16, 5);
        ImageView mark = new ImageView(this);
        mark.setImageResource(R.drawable.ic_reminder);
        mark.setColorFilter(accent);
        mark.setBackground(shape(peach, 11, 0));
        pad(mark, 6, 6);
        if (getResources().getConfiguration().screenWidthDp >= 360 && getResources().getConfiguration().fontScale <= 1.2f) {
            bar.addView(mark, dp(36), dp(36));
            gap(bar, 10);
        }
        bar.addView(text(getString(R.string.app_name), 18, ink, "sans-serif-medium"), weight());
        gap(bar, 6);
        bar.addView(button(getString(R.string.today), false, () -> select(LocalDate.now())), WRAP, WRAP);
        bar.addView(iconButton(R.drawable.ic_settings, getString(R.string.settings),
                () -> startActivity(new Intent(this, SettingsActivity.class))), dp(48), dp(48));
        root.addView(bar);

        calendar = column();
        agenda = column();
        boolean wide = getResources().getConfiguration().screenWidthDp >= 620
                && getResources().getConfiguration().fontScale <= 1.5f;
        if (wide) {
            LinearLayout body = row();
            body.setGravity(Gravity.TOP);
            pad(calendar, 16, 8);
            pad(agenda, 16, 8);
            body.addView(scroll(calendar), new LinearLayout.LayoutParams(0, FILL, 1));
            body.addView(scroll(agenda), new LinearLayout.LayoutParams(0, FILL, 1));
            root.addView(body, new LinearLayout.LayoutParams(FILL, 0, 1));
        } else {
            LinearLayout body = column();
            pad(body, 16, 8);
            body.addView(calendar);
            gap(body, 20);
            body.addView(agenda);
            root.addView(scroll(body), new LinearLayout.LayoutParams(FILL, 0, 1));
        }
        LinearLayout footer = column();
        footer.setGravity(Gravity.CENTER_HORIZONTAL);
        pad(footer, 16, 8);
        Button add = button(getString(R.string.add_event), true, () -> edit(0));
        footer.addView(add, wide ? dp(360) : FILL, WRAP);
        root.addView(footer);
    }

    private void select(LocalDate day) {
        selected = day;
        refresh();
    }

    private void edit(long id) {
        startActivityForResult(new Intent(this, EditorActivity.class)
                .putExtra(ReminderReceiver.DAY, selected.toEpochDay())
                .putExtra(ReminderReceiver.EVENT, id), EDIT);
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != EDIT || result != RESULT_OK || data == null) return;
        selected = intentDay(data, selected);
        refresh();
        if (data.getBooleanExtra("saved", false) && ReminderOptions.hasAlerts(this) && Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                && !getPreferences(MODE_PRIVATE).getBoolean("asked", false)) {
            requestNotifications();
        }
    }

    private void requestNotifications() {
        getPreferences(MODE_PRIVATE).edit().putBoolean("asked", true).apply();
        requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, PERMISSION);
    }

    private List<Event> onDay(LocalDate day) {
        List<Event> result = new ArrayList<>();
        for (Event event : events) if (event.occursOn(day)) result.add(event);
        return result;
    }

    private void refresh() {
        events = CalendarStore.get(this).all();
        calendar.removeAllViews();
        agenda.removeAllViews();
        drawMonth();
        drawAgenda();
    }

    private void drawMonth() {
        LinearLayout card = column();
        card.setBackground(shape(surface, 22, lineColor));
        pad(card, 6, 10);
        calendar.addView(card);
        LinearLayout heading = row();
        pad(heading, 8, 2);
        LinearLayout title = column();
        pad(title, 4, 2);
        title.addView(text(String.valueOf(selected.getYear()), 14, muted, "sans-serif-medium"));
        title.addView(text(Labels.month(this, selected), 32, ink, "serif"));
        touch(title, Color.TRANSPARENT, 8, 0);
        title.setContentDescription(getString(R.string.choose_date, Labels.month(this, selected), selected.getYear()));
        title.setOnClickListener(v -> new DatePickerDialog(this,
                (picker, y, m, d) -> select(LocalDate.of(y, m + 1, d)),
                selected.getYear(), selected.getMonthValue() - 1, selected.getDayOfMonth()).show());
        heading.addView(title, weight());
        heading.addView(iconButton(R.drawable.ic_previous, getString(R.string.previous_month),
                () -> select(selected.minusMonths(1))), dp(48), dp(48));
        heading.addView(iconButton(R.drawable.ic_next, getString(R.string.next_month),
                () -> select(selected.plusMonths(1))), dp(48), dp(48));
        card.addView(heading);
        gap(card, 10);
        LinearLayout week = row();
        String[] weekdays = getResources().getStringArray(R.array.weekdays);
        int weekStart = Labels.weekStart(this);
        for (int i = 0; i < weekdays.length; i++) {
            TextView label = text(weekdays[(weekStart + i) % 7], 13, muted, "sans-serif-medium");
            label.setGravity(Gravity.CENTER);
            week.addView(label, weight());
        }
        card.addView(week);
        gap(card, 4);
        LocalDate first = selected.withDayOfMonth(1);
        LocalDate day = first.minusDays(Math.floorMod(first.getDayOfWeek().getValue() - 1 - weekStart, 7));
        LocalDate last = first.plusMonths(1).minusDays(1);
        while (!day.isAfter(last)) {
            LinearLayout days = row();
            for (int i = 0; i < 7; i++, day = day.plusDays(1)) days.addView(dayCell(day), weight());
            card.addView(days);
        }
    }

    private View dayCell(LocalDate day) {
        boolean active = day.equals(selected), isToday = day.equals(today);
        LinearLayout cell = column();
        cell.setGravity(Gravity.CENTER);
        cell.setMinimumHeight(dp(48));
        touch(cell, Color.TRANSPARENT, 12, 0);
        TextView number = text(Integer.toString(day.getDayOfMonth()), 16,
                active ? onAccent : day.getMonth() == selected.getMonth() ? ink : muted, "sans-serif");
        number.setMinWidth(dp(30));
        number.setMinHeight(dp(30));
        number.setGravity(Gravity.CENTER);
        if (active || isToday) number.setBackground(shape(active ? accent : tint, 22, isToday ? accent : 0));
        cell.addView(number, WRAP, WRAP);
        LinearLayout dots = row();
        dots.setGravity(Gravity.CENTER);
        List<Event> scheduled = onDay(day);
        for (int i = 0; i < Math.min(3, scheduled.size()); i++) {
            View dot = new View(this);
            int color = scheduled.get(i).color;
            dot.setBackground(shape(color, 4, Color.luminance(color) > 0.75 ? muted : 0));
            if (i > 0) gap(dots, 2);
            dots.addView(dot, dp(5), dp(5));
        }
        cell.addView(dots, FILL, dp(8));
        cell.setSelected(active);
        String count = getResources().getQuantityString(R.plurals.event_count, scheduled.size(), scheduled.size());
        cell.setContentDescription(getString(isToday ? R.string.today_description : R.string.day_description,
                Labels.weekday(this, day), Labels.date(this, day, true), count));
        cell.setOnClickListener(v -> select(day));
        return cell;
    }

    private void drawAgenda() {
        List<Event> items = onDay(selected);
        Set<Long> complete = CalendarStore.get(this).completed(selected);
        agenda.addView(text(Labels.weekday(this, selected), 14, accent, "sans-serif-medium"));
        LinearLayout heading = row();
        heading.addView(text(Labels.date(this, selected, false), 29, ink, "serif"), weight());
        if (!items.isEmpty()) {
            int done = 0;
            for (Event event : items) if (complete.contains(event.id)) done++;
            TextView count = text(getString(R.string.completion_count, done, items.size()), 14, accent, "sans-serif-medium");
            count.setContentDescription(getString(R.string.completed_count, count.getText()));
            count.setBackground(shape(tint, 14, 0));
            pad(count, 10, 5);
            heading.addView(count);
        }
        agenda.addView(heading);
        gap(agenda, 10);
        if (!events.isEmpty() && ReminderOptions.hasAlerts(this)) permissionStatus();
        if (items.isEmpty()) {
            TextView empty = text(getString(R.string.empty_day), 16, muted, "sans-serif");
            empty.setBackground(shape(surface, 16, lineColor));
            pad(empty, 18, 22);
            agenda.addView(empty);
        }
        for (Event event : items) {
            agenda.addView(eventCard(event, complete.contains(event.id)));
            gap(agenda, 8);
        }
    }

    private View eventCard(Event event, boolean done) {
        LinearLayout card = row();
        card.setBackground(shape(surface, 16, lineColor));
        pad(card, 10, 6);
        View stripe = new View(this);
        stripe.setBackground(shape(event.color, 3, Color.luminance(event.color) > 0.75 ? lineColor : 0));
        card.addView(stripe, dp(4), dp(44));
        LinearLayout details = column();
        touch(details, Color.TRANSPARENT, 10, 0);
        pad(details, 10, 7);
        double background = Color.luminance(surface), foreground = Color.luminance(event.color);
        double contrast = (Math.max(background, foreground) + 0.05) / (Math.min(background, foreground) + 0.05);
        details.addView(text(Labels.timeRange(this, event), 15, contrast >= 4.5 ? event.color : ink, "sans-serif-medium"));
        gap(details, 3);
        String title = event.displayTitle();
        TextView name = text(title, 19, done ? muted : ink, "sans-serif-medium");
        if (done) name.setPaintFlags(name.getPaintFlags() | Paint.STRIKE_THRU_TEXT_FLAG);
        details.addView(name);
        if (event.repeats()) {
            gap(details, 3);
            String repeat = Labels.repeat(this, event);
            if (event.lastDay != null) repeat = getString(R.string.repeat_until, repeat, Labels.date(this, event.lastDay, true));
            details.addView(text(repeat, 13, muted, "sans-serif"));
        }
        String extra = Labels.details(this, event);
        if (!extra.isEmpty()) {
            gap(details, 4);
            details.addView(text(extra, 15, ink, "sans-serif"));
        }
        details.setContentDescription(getString(R.string.edit_description, title, Labels.timeRange(this, event)
                + (extra.isEmpty() ? "" : ", " + extra)));
        details.setOnClickListener(v -> edit(event.id));
        card.addView(details, weight());
        CheckBox check = new CheckBox(this);
        check.setContentDescription(getString(R.string.completed_event, title));
        check.setButtonTintList(ColorStateList.valueOf(accent));
        check.setChecked(done);
        check.setOnCheckedChangeListener((box, checked) -> {
            ReminderReceiver.setDone(this, event.id, selected, checked);
            refresh();
        });
        card.addView(check, dp(48), dp(48));
        return card;
    }

    private void permissionStatus() {
        if (!ReminderReceiver.notificationsEnabled(this)) {
            status(getString(R.string.notifications_off), getString(R.string.enable_notifications), () -> {
                if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                        != PackageManager.PERMISSION_GRANTED && (shouldShowRequestPermissionRationale(
                        Manifest.permission.POST_NOTIFICATIONS) || !getPreferences(MODE_PRIVATE).getBoolean("asked", false))) {
                    requestNotifications();
                    return;
                }
                boolean appEnabled = getSystemService(NotificationManager.class).areNotificationsEnabled();
                Intent settings = new Intent(appEnabled ? Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS
                        : Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName())
                        .putExtra(Settings.EXTRA_CHANNEL_ID, ReminderReceiver.CHANNEL);
                openSettings(settings);
            });
        }
        if (!ReminderReceiver.exactAllowed(this) && Build.VERSION.SDK_INT >= 31) {
            status(getString(R.string.alarm_permission_hint),
                    getString(R.string.allow_exact_alarms), () -> openSettings(new Intent(
                            Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:" + getPackageName()))));
        }
    }

    private void openSettings(Intent intent) {
        try {
            startActivity(intent);
        } catch (ActivityNotFoundException ignored) {
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName())));
        }
    }

    private void status(String label, String action, Runnable click) {
        LinearLayout box = column();
        box.setBackground(shape(peach, 14, 0));
        pad(box, 12, 8);
        box.addView(text(label, 15, ink, "sans-serif"));
        gap(box, 4);
        box.addView(button(action, false, click), WRAP, WRAP);
        agenda.addView(box);
        gap(agenda, 8);
    }
}
