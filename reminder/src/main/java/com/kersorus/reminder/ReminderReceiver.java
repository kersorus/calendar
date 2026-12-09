package com.kersorus.reminder;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.service.notification.StatusBarNotification;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.Map;

public final class ReminderReceiver extends BroadcastReceiver {
    static final String CHANNEL = "calendar_reminders";
    static final String DAY = "day";
    static final String EVENT = "event";
    private static final String LEAD = "reminder_lead";
    private static final String ALARM = "com.kersorus.reminder.ALARM";
    private static final String DONE = "com.kersorus.reminder.DONE";
    private static final int FLAGS = PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;

    static void channel(Context base) {
        Context context = AppLanguage.localized(base);
        NotificationChannel channel = new NotificationChannel(CHANNEL, context.getString(R.string.channel_name),
                NotificationManager.IMPORTANCE_HIGH);
        channel.setDescription(context.getString(R.string.channel_description));
        context.getSystemService(NotificationManager.class).createNotificationChannel(channel);
    }

    static boolean notificationsEnabled(Context context) {
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        NotificationChannel channel = manager.getNotificationChannel(CHANNEL);
        return manager.areNotificationsEnabled() && channel != null
                && channel.getImportance() != NotificationManager.IMPORTANCE_NONE;
    }

    static boolean exactAllowed(Context context) {
        return Build.VERSION.SDK_INT < 31 || context.getSystemService(AlarmManager.class).canScheduleExactAlarms();
    }

    static void arm(Context context) {
        Long time = CalendarStore.get(context).nextAlarm();
        AlarmManager alarms = context.getSystemService(AlarmManager.class);
        PendingIntent alarm = PendingIntent.getBroadcast(context, 0,
                new Intent(context, ReminderReceiver.class).setAction(ALARM), FLAGS);
        if (time == null) {
            alarms.cancel(alarm);
            return;
        }
        if (exactAllowed(context)) {
            try {
                alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, time, alarm);
                return;
            } catch (SecurityException ignored) {
                // Special access can change between the check and the call on Android 12.
            }
        }
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, time, alarm);
    }

    static void deliverAndArm(Context base) {
        Context context = AppLanguage.localized(base);
        channel(context);
        CalendarStore.get(context).deliverDue(Instant.now(), ZoneId.systemDefault(),
                (event, day, lead) -> post(context, event, day, lead, null));
        arm(context);
    }

    private static String tag(long id, LocalDate day) {
        return "event/" + id + "/" + day.toEpochDay();
    }

    private static void post(Context context, Event event, LocalDate day, int lead, Notification previous) {
        if (!ReminderOptions.enabled(context) || !notificationsEnabled(context)) return;
        String tag = tag(event.id, day);
        Uri key = Uri.parse("reminder://calendar/" + tag);
        Intent open = new Intent(context, CalendarActivity.class).setData(key)
                .putExtra(DAY, day.toEpochDay())
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        Intent done = new Intent(context, ReminderReceiver.class).setAction(DONE).setData(key)
                .putExtra(EVENT, event.id).putExtra(DAY, day.toEpochDay());
        String message = context.getString(lead > 0 ? R.string.alert_soon : R.string.alert_now) + " · " + Labels.timeRange(context, event)
                + (lead > 0 && !day.equals(LocalDate.now()) ? " · " + Labels.date(context, day, false) : "");
        String details = Labels.details(context, event);
        String full = details.isEmpty() ? message : message + "\n" + details;
        Bundle extras = new Bundle();
        extras.putInt(LEAD, lead);
        Notification.Builder builder = new Notification.Builder(context, CHANNEL)
                .addExtras(extras)
                .setSmallIcon(R.drawable.ic_reminder)
                .setColor(event.color)
                .setContentTitle(event.displayTitle())
                .setContentText(full.replace('\n', ' '))
                .setStyle(new Notification.BigTextStyle().bigText(full))
                .setContentIntent(PendingIntent.getActivity(context, 0, open, FLAGS))
                .addAction(new Notification.Action.Builder(null, context.getString(R.string.mark_done),
                        PendingIntent.getBroadcast(context, 0, done, FLAGS)).build())
                .setCategory(Notification.CATEGORY_REMINDER)
                .setVisibility(Notification.VISIBILITY_PRIVATE)
                .setAutoCancel(true);
        if (previous != null) builder.setWhen(previous.when).setOnlyAlertOnce(true);
        context.getSystemService(NotificationManager.class).notify(tag, 1, builder.build());
    }

    static void setDone(Context context, long id, LocalDate day, boolean done) {
        CalendarStore.get(context).setDone(id, day, done);
        CloudSync.edited(context);
        clearDate(context, id, day);
        arm(context);
    }

    static void clearVisible(Context context, long id) {
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        String prefix = "event/" + id + "/";
        for (StatusBarNotification notification : manager.getActiveNotifications()) {
            if (notification.getTag() != null && notification.getTag().startsWith(prefix)) {
                manager.cancel(notification.getTag(), notification.getId());
            }
        }
    }

    static void clearDate(Context context, long id, LocalDate day) {
        context.getSystemService(NotificationManager.class).cancel(tag(id, day), 1);
    }

    static void updateOptions(Context context) {
        CalendarStore.get(context).rebuild(Instant.now(), ZoneId.systemDefault());
        context.getSystemService(NotificationManager.class).cancelAll();
        arm(context);
    }

    static void refreshLanguage(Context base) {
        Context context = AppLanguage.localized(base);
        channel(context);
        for (StatusBarNotification item : context.getSystemService(NotificationManager.class).getActiveNotifications()) {
            String[] parts = item.getTag() == null ? new String[0] : item.getTag().split("/");
            if (parts.length != 3 || !"event".equals(parts[0])) continue;
            Event event = CalendarStore.get(context).find(Long.parseLong(parts[1]));
            if (event == null) continue;
            Notification previous = item.getNotification();
            LocalDate day = LocalDate.ofEpochDay(Long.parseLong(parts[2]));
            // Before 1.3 the advance/start phase was not recorded in the notification.
            int lead = previous.extras.getInt(LEAD, -1);
            if (lead < 0) lead = previous.when < event.trigger(day, 0, ZoneId.systemDefault()).toEpochMilli() ? 1 : 0;
            post(context, event, day, lead, previous);
        }
    }

    static void refreshVisibleTitles(Context context) {
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        StatusBarNotification[] active = manager.getActiveNotifications();
        if (active.length == 0) return;
        Map<String, String> titles = new HashMap<>();
        for (Event event : CalendarStore.get(context).all()) titles.put(Long.toString(event.id), event.displayTitle());
        for (StatusBarNotification item : active) {
            String[] parts = item.getTag() == null ? new String[0] : item.getTag().split("/");
            if (parts.length != 3 || !"event".equals(parts[0])) continue;
            String title = titles.get(parts[1]);
            Notification previous = item.getNotification();
            if (title != null && !title.contentEquals(previous.extras.getCharSequence(Notification.EXTRA_TITLE, ""))) {
                Notification updated = Notification.Builder.recoverBuilder(context, previous)
                        .setContentTitle(title).setOnlyAlertOnce(true).build();
                manager.notify(item.getTag(), item.getId(), updated);
            }
        }
    }

    @Override public void onReceive(Context context, Intent intent) {
        String action = intent.getAction();
        if (Intent.ACTION_LOCALE_CHANGED.equals(action)) {
            refreshLanguage(context);
            return;
        }
        if (DONE.equals(action)) {
            setDone(context, intent.getLongExtra(EVENT, 0),
                    LocalDate.ofEpochDay(intent.getLongExtra(DAY, 0)), true);
            return;
        }
        if (Intent.ACTION_TIME_CHANGED.equals(action) || Intent.ACTION_TIMEZONE_CHANGED.equals(action)) {
            CalendarStore.get(context).rebuild(Instant.now(), ZoneId.systemDefault());
        }
        if (Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)) refreshVisibleTitles(context);
        deliverAndArm(context);
    }
}
