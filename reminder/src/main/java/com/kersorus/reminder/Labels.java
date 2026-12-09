package com.kersorus.reminder;

import android.content.Context;
import android.text.format.DateFormat;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.format.TextStyle;
import java.time.temporal.WeekFields;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

final class Labels {
    static final int[] COLORS = {0xFFBF4C30, 0xFFA72E65, 0xFF7651A4, 0xFF326DA6, 0xFF287966, 0xFF9E6B13};

    static String hex(int color) {
        return String.format(Locale.ROOT, "#%06X", color & 0xFFFFFF);
    }

    static String details(Context context, Event event) {
        List<String> lines = new ArrayList<>();
        if (event.meal > 0 && event.meal <= Event.MEAL_AFTER) lines.add(context.getResources().getStringArray(R.array.meals)[event.meal]);
        if (!event.note.isEmpty()) lines.add(event.note);
        return String.join("\n", lines);
    }

    static Locale locale(Context context) {
        return context.getResources().getConfiguration().getLocales().get(0);
    }

    private static String capital(String value, Locale locale) {
        return value.substring(0, 1).toUpperCase(locale) + value.substring(1);
    }

    static int weekStart(Context context) {
        return WeekFields.of(locale(context)).getFirstDayOfWeek().getValue() - 1;
    }

    static String month(Context context, LocalDate day) {
        Locale locale = locale(context);
        return capital(day.getMonth().getDisplayName(TextStyle.FULL_STANDALONE, locale), locale);
    }

    static String weekday(Context context, LocalDate day) {
        Locale locale = locale(context);
        return capital(day.getDayOfWeek().getDisplayName(TextStyle.FULL, locale), locale);
    }

    static String date(Context context, LocalDate day, boolean withYear) {
        Locale locale = locale(context);
        String pattern = DateFormat.getBestDateTimePattern(locale, withYear ? "yMMMMd" : "MMMMd");
        return day.format(DateTimeFormatter.ofPattern(pattern, locale));
    }

    static String time(Context context, int minutes) {
        Locale locale = locale(context);
        String pattern = DateFormat.getBestDateTimePattern(locale, DateFormat.is24HourFormat(context) ? "Hm" : "hm");
        return LocalTime.of(minutes / 60, minutes % 60).format(DateTimeFormatter.ofPattern(pattern, locale));
    }

    static String timeRange(Context context, Event e) {
        String start = time(context, e.start);
        return e.end < 0 ? start : start + " – " + time(context, e.end);
    }

    static String repeat(Context context, Event e) {
        if (e.weekdays != 0) {
            String[] days = context.getResources().getStringArray(R.array.weekdays);
            List<String> names = new ArrayList<>();
            int first = weekStart(context);
            for (int i = 0; i < days.length; i++) {
                int weekday = (first + i) % 7;
                if ((e.weekdays & (1 << weekday)) != 0) names.add(days[weekday]);
            }
            return String.join(", ", names);
        }
        if (e.interval == 0) return context.getString(R.string.no_repeat);
        if (e.interval == 1) return context.getString(R.string.daily);
        return context.getResources().getQuantityString(R.plurals.repeat_interval, e.interval, e.interval);
    }
}
