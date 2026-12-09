package com.kersorus.reminder;

import android.app.Activity;
import android.app.Instrumentation;
import android.app.Notification;
import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Rect;
import android.os.Build;
import android.os.SystemClock;
import android.service.notification.StatusBarNotification;
import android.test.InstrumentationTestCase;
import android.test.InstrumentationTestRunner;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.Spinner;
import android.widget.TextView;

import java.time.LocalDate;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

public class ReminderDeviceTest extends InstrumentationTestCase {
    private Context context;
    private CalendarStore store;
    private final List<Long> fixtures = new ArrayList<>();
    private final List<Activity> activities = new ArrayList<>();

    @Override protected void setUp() throws Exception {
        super.setUp();
        context = getInstrumentation().getTargetContext();
        store = CalendarStore.get(context);
        ReminderReceiver.channel(context);
    }

    @Override protected void tearDown() throws Exception {
        for (long id : fixtures) {
            store.remove(id);
            ReminderReceiver.clearVisible(context, id);
        }
        ReminderReceiver.arm(context);
        getInstrumentation().runOnMainSync(() -> {
            for (Activity activity : activities) activity.finish();
        });
        super.tearDown();
    }

    public void testCalendarEntryAndPerDateCheckbox() throws Throwable {
        LocalDate day = LocalDate.now().plusDays(1);
        CalendarActivity calendar = (CalendarActivity) getInstrumentation().startActivitySync(
                new Intent(context, CalendarActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        .putExtra(ReminderReceiver.DAY, day.toEpochDay()));
        activities.add(calendar);
        Instrumentation.ActivityMonitor monitor = getInstrumentation().addMonitor(EditorActivity.class.getName(), null, false);
        runTestOnUiThread(() -> {
            assertFillsWindow(calendar);
            View add = named(calendar, "＋  Добавить событие");
            assertTrue(add.getGlobalVisibleRect(new Rect()));
            add.performClick();
        });
        Activity editor = getInstrumentation().waitForMonitorWithTimeout(monitor, 5000);
        assertNotNull(editor);
        activities.add(editor);
        getInstrumentation().waitForIdleSync();
        String title = "Полить цветы " + SystemClock.uptimeMillis();
        runTestOnUiThread(() -> {
            assertFillsWindow(editor);
            EditText name = (EditText) require(editor, view -> view instanceof EditText
                    && "Например, полить цветы".contentEquals(((EditText) view).getHint() == null
                    ? "" : ((EditText) view).getHint()));
            name.setText(title);
            named(editor, "Указать время окончания").performClick();
            ((Spinner) require(editor, view -> view instanceof Spinner)).setSelection(2);
            require(editor, view -> "Хвоя".contentEquals(description(view))).performClick();
        });
        getInstrumentation().waitForIdleSync();
        Instrumentation.ActivityMonitor returning = getInstrumentation().addMonitor(CalendarActivity.class.getName(), null, false);
        runTestOnUiThread(() -> {
            ((EditText) require(editor, view -> "Интервал в днях".contentEquals(description(view)))).setText("3");
            named(editor, "Сохранить").performClick();
        });
        Activity agenda = getInstrumentation().waitForMonitorWithTimeout(returning, 10000);
        assertNotNull("Calendar should resume after saving", agenda);
        if (agenda != calendar) activities.add(agenda);
        getInstrumentation().waitForIdleSync();
        Event saved = store.all().stream().filter(e -> title.equals(e.title)).findFirst().orElse(null);
        assertNotNull(saved);
        fixtures.add(saved.id);
        assertEquals(3, saved.interval);
        assertEquals(Labels.COLORS[4], saved.color);
        assertEquals(9 * 60, saved.start);
        assertEquals(10 * 60, saved.end);
        runTestOnUiThread(() -> {
            CheckBox box = (CheckBox) require(agenda, view -> view instanceof CheckBox
                    && ("Выполнено, " + title).contentEquals(description(view)));
            assertFalse(box.isChecked());
            box.performClick();
        });
        assertTrue(store.completed(day).contains(saved.id));
        assertTrue(saved.occursOn(day.plusDays(3)));
        assertFalse(store.completed(day.plusDays(3)).contains(saved.id));
        runTestOnUiThread(() -> {
            CheckBox box = (CheckBox) require(agenda, view -> view instanceof CheckBox
                    && ("Выполнено, " + title).contentEquals(description(view)));
            assertTrue(box.isChecked());
            box.performClick();
        });
        assertFalse(store.completed(day).contains(saved.id));
    }

    public void testAndroidDeliversBothAlarmPhasesAndHonorsCompletion() throws Exception {
        assertTrue("Android notification permission is required", ReminderReceiver.notificationsEnabled(context));
        assertTrue("Android exact-alarm access is required", ReminderReceiver.exactAllowed(context));
        ZonedDateTime fire = ZonedDateTime.now().plusMinutes(1).plusSeconds(5).truncatedTo(ChronoUnit.MINUTES);
        String suffix = Long.toString(SystemClock.uptimeMillis());
        Event advance = fixture("Скоро " + suffix, fire.plusMinutes(15));
        Event start = fixture("Начало " + suffix, fire);
        Event checked = fixture("Отмечено " + suffix, fire);
        ReminderReceiver.setDone(context, checked.id, checked.firstDay, true);
        assertEquals(fire.toInstant().toEpochMilli(), store.nextAlarm().longValue());
        ReminderReceiver.arm(context);
        await(() -> notice(advance) != null && notice(start) != null, 85000);
        assertTrue(notice(advance).extras.getCharSequence(Notification.EXTRA_TEXT).toString().contains("Скоро начало"));
        assertTrue(notice(start).extras.getCharSequence(Notification.EXTRA_TEXT).toString().contains("Пора выполнить"));
        assertNull(notice(checked));
        notice(advance).actions[0].actionIntent.send();
        await(() -> store.completed(advance.firstDay).contains(advance.id) && notice(advance) == null, 5000);
        assertFalse(store.completed(advance.firstDay.plusDays(1)).contains(advance.id));
        assertNotNull(notice(start));
        ReminderReceiver.setDone(context, advance.id, advance.firstDay, false);
        assertEquals(fire.plusMinutes(15).toInstant().toEpochMilli(), store.nextAlarm().longValue());
    }

    public void testBothPhasesForSameEventAcrossMidnightAndScheduleRebuild() {
        ZoneId zone = ZoneId.systemDefault();
        LocalDate day = LocalDate.now().plusDays(3);
        Event event = fixture("Полуночное событие", day.atTime(0, 5).atZone(zone));
        Instant early = event.trigger(day, Event.ADVANCE, zone);
        Instant start = event.trigger(day, Event.START, zone);
        List<Integer> phases = new ArrayList<>();
        CalendarStore.Delivery delivery = (found, occurrence, lead) -> {
            assertEquals(event.id, found.id);
            assertEquals(day, occurrence);
            phases.add(lead);
        };
        store.rebuild(early.minusSeconds(1), zone);
        assertEquals(early.toEpochMilli(), store.nextAlarm().longValue());
        store.deliverDue(early, zone, delivery);
        store.rebuild(early.minusSeconds(1), zone);
        assertEquals(start.toEpochMilli(), store.nextAlarm().longValue());
        store.deliverDue(start, zone, delivery);
        store.deliverDue(start.plusSeconds(1), zone, delivery);
        assertEquals(java.util.Arrays.asList(Event.ADVANCE, Event.START), phases);
        assertEquals(event.trigger(day.plusDays(1), Event.ADVANCE, zone).toEpochMilli(), store.nextAlarm().longValue());
    }

    private Event fixture(String title, ZonedDateTime time) {
        long id = store.save(new Event(0, title, time.toLocalDate(), time.getHour() * 60 + time.getMinute(),
                -1, 1, 0, Labels.COLORS[0]));
        fixtures.add(id);
        return store.find(id);
    }

    private Notification notice(Event event) {
        for (StatusBarNotification item : context.getSystemService(NotificationManager.class).getActiveNotifications()) {
            if (event.title.contentEquals(item.getNotification().extras.getCharSequence(Notification.EXTRA_TITLE, ""))) {
                return item.getNotification();
            }
        }
        return null;
    }

    private static void await(BooleanSupplier condition, long timeout) {
        long limit = SystemClock.elapsedRealtime() + timeout;
        while (!condition.getAsBoolean() && SystemClock.elapsedRealtime() < limit) SystemClock.sleep(150);
        assertTrue("Timed out waiting for Android", condition.getAsBoolean());
    }

    private void assertFillsWindow(Activity activity) {
        String orientation = ((InstrumentationTestRunner) getInstrumentation()).getArguments().getString("orientation");
        if (orientation != null) {
            assertEquals("portrait".equals(orientation) ? Configuration.ORIENTATION_PORTRAIT
                    : Configuration.ORIENTATION_LANDSCAPE, activity.getResources().getConfiguration().orientation);
        }
        if (Build.VERSION.SDK_INT >= 30) {
            Rect bounds = activity.getWindowManager().getCurrentWindowMetrics().getBounds();
            View content = activity.findViewById(android.R.id.content);
            assertEquals(bounds.width(), content.getWidth());
            assertEquals(bounds.height(), content.getHeight());
        }
    }

    private static CharSequence description(View view) {
        return view.getContentDescription() == null ? "" : view.getContentDescription();
    }

    private static View named(Activity activity, String name) {
        return require(activity, view -> view instanceof TextView && name.contentEquals(((TextView) view).getText()));
    }

    private static View require(Activity activity, Predicate<View> match) {
        View view = search(activity.getWindow().getDecorView(), match);
        assertNotNull("Expected view in " + activity.getClass().getSimpleName(), view);
        return view;
    }

    private static View search(View view, Predicate<View> match) {
        if (match.test(view)) return view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = search(group.getChildAt(i), match);
                if (found != null) return found;
            }
        }
        return null;
    }
}
