package com.kersorus.reminder;

import org.junit.Test;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.function.Predicate;
import static org.junit.Assert.*;

public class EventTest {
    private static final ZoneId UTC = ZoneId.of("UTC");
    private static final LocalDate FIRST = LocalDate.parse("2028-02-28");
    private static final Predicate<LocalDate> OPEN = day -> false;

    private Event event(int hour, int minute, int interval, int weekdays) {
        return new Event(1, "Полить цветы", FIRST, hour * 60 + minute, -1, interval, weekdays, 0);
    }

    @Test public void singleEventHasExactlyOneDate() {
        Event e = event(9, 0, 0, 0);
        assertEquals(FIRST, e.onOrAfter(FIRST.minusYears(1)));
        assertTrue(e.occursOn(FIRST));
        assertFalse(e.occursOn(FIRST.minusDays(1)));
        assertNull(e.onOrAfter(FIRST.plusDays(1)));
    }

    @Test public void fullDayLeadUsesTheNextOccurrenceAndExpiresAtStart() {
        Event event = event(0, 5, 1, 0);
        Instant early = FIRST.minusDays(1).atTime(0, 5).atZone(UTC).toInstant();
        assertEquals(FIRST, event.nextAlarmDay(early.minusMillis(1), UTC, 1440, OPEN));
        assertEquals(FIRST, event.latestAlarmDay(early, UTC, 1440));
        assertTrue(event.stillRelevant(FIRST, 1440, early.plusSeconds(5), UTC));
        assertFalse(event.stillRelevant(FIRST, 1440, event.trigger(FIRST, 0, UTC), UTC));
        assertEquals(FIRST.plusDays(1), event.nextAlarmDay(early, UTC, 1440, OPEN));
    }

    @Test public void intervalUsesCalendarDaysAcrossLeapDayAndMonths() {
        Event e = event(9, 0, 3, 0);
        assertEquals(LocalDate.parse("2028-03-02"), e.onOrAfter(FIRST.plusDays(1)));
        assertTrue(e.occursOn(FIRST.plusDays(3L * 900)));
        assertFalse(e.occursOn(FIRST.plusDays(3L * 900 + 1)));
    }

    @Test public void weekdaySelectionStartsOnFirstMatchingDay() {
        Event e = event(10, 0, 0, 2 | 16);
        LocalDate tuesday = FIRST.plusDays(1), friday = FIRST.plusDays(4);
        assertEquals(tuesday, e.onOrAfter(FIRST.minusWeeks(1)));
        assertEquals(friday, e.onOrAfter(tuesday.plusDays(1)));
        assertEquals(tuesday.plusWeeks(1), e.onOrAfter(friday.plusDays(1)));
        assertNull(e.latestAlarmDay(Instant.parse("2028-02-28T15:00:00Z"), UTC, Event.START));
    }

    @Test public void midnightAdvanceBelongsToTheFollowingDate() {
        Event e = event(0, 5, 1, 0);
        Instant ahead = Instant.parse("2028-02-27T23:50:00Z");
        assertEquals(ahead, e.trigger(FIRST, Event.ADVANCE, UTC));
        assertEquals(FIRST, e.nextAlarmDay(ahead.minusMillis(1), UTC, Event.ADVANCE, OPEN));
        assertEquals(FIRST, e.latestAlarmDay(ahead, UTC, Event.ADVANCE));
        assertEquals(FIRST.plusDays(1), e.nextAlarmDay(ahead, UTC, Event.ADVANCE, OPEN));
        assertEquals(FIRST, e.nextAlarmDay(ahead, UTC, Event.START, OPEN));
    }

    @Test public void completionSkipsOnlyThatOccurrenceAndBothAlarms() {
        Event e = event(17, 0, 2, 0);
        Instant before = Instant.parse("2028-02-28T16:00:00Z");
        for (int lead : new int[]{Event.ADVANCE, Event.START}) {
            assertEquals(FIRST.plusDays(2), e.nextAlarmDay(before, UTC, lead, FIRST::equals));
            assertEquals(FIRST, e.nextAlarmDay(before, UTC, lead, OPEN));
        }
        assertNull(event(17, 0, 0, 0).nextAlarmDay(before, UTC, Event.START, FIRST::equals));
    }

    @Test public void lateAdvanceExpiresAtStartAndWindowExpiresAtEnd() {
        Event e = new Event(1, "Прогулка", FIRST, 10 * 60, 12 * 60, 1, 0, 0);
        assertTrue(e.stillRelevant(FIRST, Event.ADVANCE, Instant.parse("2028-02-28T09:59:59Z"), UTC));
        assertFalse(e.stillRelevant(FIRST, Event.ADVANCE, Instant.parse("2028-02-28T10:00:00Z"), UTC));
        assertTrue(e.stillRelevant(FIRST, Event.START, Instant.parse("2028-02-28T11:59:59Z"), UTC));
        assertFalse(e.stillRelevant(FIRST, Event.START, Instant.parse("2028-02-28T12:00:00Z"), UTC));
        assertEquals(FIRST.plusWeeks(2), e.latestAlarmDay(Instant.parse("2028-03-13T10:01:00Z"), UTC, Event.START));
    }

    @Test public void dstGapAndOverlapKeepTheTwoAlarmsFifteenRealMinutesApart() {
        ZoneId zone = ZoneId.of("Europe/Berlin");
        Event e = event(2, 5, 1, 0);
        for (String date : new String[]{"2028-03-26", "2028-10-29"}) {
            LocalDate day = LocalDate.parse(date);
            Instant start = e.trigger(day, Event.START, zone);
            Instant early = e.trigger(day, Event.ADVANCE, zone);
            assertEquals(Duration.ofMinutes(15), Duration.between(early, start));
            assertEquals(day, e.nextAlarmDay(early.minusSeconds(1), zone, Event.ADVANCE, OPEN));
            assertEquals(day.plusDays(1), e.nextAlarmDay(start, zone, Event.START, OPEN));
        }
        assertEquals(3, e.trigger(LocalDate.parse("2028-03-26"), Event.START, zone).atZone(zone).getHour());
    }

    @Test public void lastDateIncludesMidnightOccurrenceAndStopsBothAlarmPhases() {
        LocalDate last = FIRST.plusDays(2);
        Event e = new Event(1, "Полив", FIRST, 5, -1, 2, 0, 0, last, 0, "", 0);
        assertTrue(e.occursOn(last));
        assertFalse(e.occursOn(last.plusDays(2)));
        for (int lead : new int[]{Event.ADVANCE, Event.START}) {
            Instant at = e.trigger(last, lead, UTC);
            assertEquals(last, e.nextAlarmDay(at.minusSeconds(1), UTC, lead, OPEN));
            assertNull(e.nextAlarmDay(at, UTC, lead, OPEN));
            assertNull(e.nextAlarmDay(at.minusSeconds(1), UTC, lead, last::equals));
            assertEquals(last, e.latestAlarmDay(at.plus(Duration.ofDays(10)), UTC, lead));
            assertFalse(e.stillRelevant(last, lead, at.plus(Duration.ofDays(10)), UTC));
        }
    }

    @Test public void cutoffBetweenWeekdaysDoesNotIntroduceAnExtraOccurrence() {
        Event e = new Event(2, "Дело", FIRST, 540, -1, 0, 2 | 16, 0, FIRST.plusDays(3), 0, "", 0);
        assertEquals(FIRST.plusDays(1), e.onOrAfter(FIRST));
        assertNull(e.onOrAfter(FIRST.plusDays(2)));
        assertEquals(FIRST.plusDays(1), e.latestAlarmDay(Instant.parse("2028-03-20T10:00:00Z"), UTC, Event.START));
        Event none = new Event(3, "Дело", FIRST, 15, -1, 0, 16, 0, FIRST, 0, "", 0);
        assertNull(none.onOrAfter(FIRST));
    }
}
