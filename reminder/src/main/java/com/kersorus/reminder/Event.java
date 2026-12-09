package com.kersorus.reminder;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.function.Predicate;

/** Calendar rules are anchored to local dates. Alarm offsets are real elapsed minutes. */
final class Event {
    static final int ADVANCE = 15;
    static final int START = 0;
    final long id;
    final String title;
    final LocalDate firstDay;
    final int start, end, interval, weekdays, color;

    Event(long id, String title, LocalDate firstDay, int start, int end,
          int interval, int weekdays, int color) {
        this.id = id;
        this.title = title;
        this.firstDay = firstDay;
        this.start = start;
        this.end = end;
        this.interval = interval;
        this.weekdays = weekdays;
        this.color = color;
    }

    static int dayBit(LocalDate day) {
        return 1 << (day.getDayOfWeek().getValue() - 1);
    }

    boolean repeats() {
        return interval > 0 || weekdays != 0;
    }

    boolean occursOn(LocalDate day) {
        return day.equals(onOrAfter(day));
    }

    LocalDate onOrAfter(LocalDate day) {
        if (day.isBefore(firstDay)) day = firstDay;
        if (weekdays != 0) {
            while ((weekdays & dayBit(day)) == 0) day = day.plusDays(1);
            return day;
        }
        if (interval == 0) return day.equals(firstDay) ? day : null;
        long offset = ChronoUnit.DAYS.between(firstDay, day) % interval;
        return offset == 0 ? day : day.plusDays(interval - offset);
    }

    private Instant timeOn(LocalDate day, int minutes, ZoneId zone) {
        return day.atTime(LocalTime.of(minutes / 60, minutes % 60)).atZone(zone).toInstant();
    }

    Instant trigger(LocalDate day, int lead, ZoneId zone) {
        return timeOn(day, start, zone).minusSeconds(lead * 60L);
    }

    LocalDate nextAlarmDay(Instant after, ZoneId zone, int lead, Predicate<LocalDate> skip) {
        LocalDate day = onOrAfter(after.atZone(zone).toLocalDate());
        while (day != null && (!trigger(day, lead, zone).isAfter(after) || skip.test(day))) {
            day = onOrAfter(day.plusDays(1));
        }
        return day;
    }

    private LocalDate onOrBefore(LocalDate day) {
        if (day.isBefore(firstDay)) return null;
        if (weekdays != 0) {
            while ((weekdays & dayBit(day)) == 0) day = day.minusDays(1);
            return day.isBefore(firstDay) ? null : day;
        }
        if (interval == 0) return firstDay;
        return day.minusDays(ChronoUnit.DAYS.between(firstDay, day) % interval);
    }

    LocalDate latestAlarmDay(Instant now, ZoneId zone, int lead) {
        LocalDate day = onOrBefore(now.plusSeconds(lead * 60L).atZone(zone).toLocalDate());
        if (day != null && trigger(day, lead, zone).isAfter(now)) day = onOrBefore(day.minusDays(1));
        return day;
    }

    boolean stillRelevant(LocalDate day, int lead, Instant now, ZoneId zone) {
        Instant startTime = trigger(day, START, zone);
        if (lead == ADVANCE) return now.isBefore(startTime);
        Instant until = end < 0 ? startTime.plusSeconds(30 * 60L) : timeOn(day, end, zone);
        return now.isBefore(until);
    }
}
