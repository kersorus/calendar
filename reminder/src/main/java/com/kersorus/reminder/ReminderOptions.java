package com.kersorus.reminder;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;

final class ReminderOptions {
    static final int[] OFFSETS = {0, 5, 10, 15, 30, 60, 120, 1440};

    static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("settings", Context.MODE_PRIVATE);
    }

    static boolean dark(Context context) {
        int theme = prefs(context).getInt("theme", 0);
        return theme == 2 || theme == 0 && (context.getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
    }

    static int advance(Context context) {
        return prefs(context).getInt("advance", Event.ADVANCE);
    }

    static boolean enabled(Context context) {
        return prefs(context).getBoolean("enabled", true);
    }

    static boolean atStart(Context context) {
        return prefs(context).getBoolean("at_start", true);
    }

    static boolean hasAlerts(Context context) {
        return enabled(context) && (advance(context) > 0 || atStart(context));
    }

    static String summary(Context context) {
        if (!hasAlerts(context)) return context.getString(R.string.alerts_disabled);
        int lead = advance(context);
        if (lead == 0) return context.getString(R.string.reminder_at_start);
        int unit = R.plurals.minutes, count = lead;
        if (lead % 1440 == 0) { unit = R.plurals.days; count = lead / 1440; }
        else if (lead % 60 == 0) { unit = R.plurals.hours; count = lead / 60; }
        String duration = context.getResources().getQuantityString(unit, count, count);
        return context.getString(atStart(context) ? R.string.reminder_both : R.string.reminder_in_advance, duration);
    }
}
