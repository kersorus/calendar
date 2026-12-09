package com.kersorus.reminder;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;

final class ReminderOptions {
    static final String[] THEMES = {"Как в системе", "Светлая", "Тёмная"};
    static final int[] OFFSETS = {0, 5, 10, 15, 30, 60, 120, 1440};
    static final String[] LEADS = {"Без предварительного", "За 5 минут", "За 10 минут", "За 15 минут",
            "За 30 минут", "За 1 час", "За 2 часа", "За сутки"};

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
        if (!hasAlerts(context)) return "Уведомления для событий выключены.";
        int lead = advance(context);
        if (lead == 0) return "Напоминание придёт в момент начала.";
        int index = 0;
        while (index < OFFSETS.length - 1 && OFFSETS[index] != lead) index++;
        return "Напоминание " + LEADS[index].toLowerCase(Labels.RU)
                + (atStart(context) ? " и в момент начала." : " до начала.");
    }
}
