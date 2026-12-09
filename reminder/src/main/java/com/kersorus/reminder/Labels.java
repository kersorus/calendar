package com.kersorus.reminder;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

final class Labels {
    static final Locale RU = new Locale("ru");
    static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("d MMMM", RU);
    static final DateTimeFormatter FULL_DATE = DateTimeFormatter.ofPattern("d MMMM yyyy", RU);
    static final String[] DAYS = {"Пн", "Вт", "Ср", "Чт", "Пт", "Сб", "Вс"};
    static final int[] COLORS = {0xFFBF4C30, 0xFFA72E65, 0xFF7651A4, 0xFF326DA6, 0xFF287966, 0xFF9E6B13};
    static final String[] COLOR_NAMES = {"Терракота", "Малина", "Сирень", "Лазурь", "Хвоя", "Янтарь"};
    static final String[] MEALS = {"Без привязки", "До еды", "Во время еды", "После еды"};

    static String hex(int color) {
        return String.format(Locale.ROOT, "#%06X", color & 0xFFFFFF);
    }

    static String details(Event event) {
        List<String> lines = new ArrayList<>();
        if (event.meal > 0 && event.meal < MEALS.length) lines.add(MEALS[event.meal]);
        if (!event.note.isEmpty()) lines.add(event.note);
        return String.join("\n", lines);
    }

    static String capital(String value) {
        return value.substring(0, 1).toUpperCase(RU) + value.substring(1);
    }

    static String month(LocalDate day) {
        return capital(day.getMonth().getDisplayName(TextStyle.FULL_STANDALONE, RU));
    }

    static String weekday(LocalDate day) {
        return capital(day.getDayOfWeek().getDisplayName(TextStyle.FULL, RU));
    }

    static String time(int minutes) {
        return String.format(Locale.ROOT, "%02d:%02d", minutes / 60, minutes % 60);
    }

    static String timeRange(Event e) {
        return e.end < 0 ? time(e.start) : time(e.start) + " – " + time(e.end);
    }

    static String days(int n) {
        if (n % 100 >= 11 && n % 100 <= 14) return "дней";
        if (n % 10 == 1) return "день";
        if (n % 10 >= 2 && n % 10 <= 4) return "дня";
        return "дней";
    }

    static String repeat(Event e) {
        if (e.weekdays != 0) {
            List<String> names = new ArrayList<>();
            for (int i = 0; i < DAYS.length; i++) {
                if ((e.weekdays & (1 << i)) != 0) names.add(DAYS[i]);
            }
            return String.join(", ", names);
        }
        if (e.interval == 0) return "Без повтора";
        if (e.interval == 1) return "Каждый день";
        return "Интервал " + e.interval + " " + days(e.interval);
    }
}
