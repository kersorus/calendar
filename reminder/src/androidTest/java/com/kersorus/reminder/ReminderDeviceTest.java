package com.kersorus.reminder;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.app.Instrumentation;
import android.app.Notification;
import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.database.sqlite.SQLiteDatabase;
import android.graphics.Rect;
import android.graphics.Bitmap;
import android.graphics.Color;
import org.json.JSONArray;
import org.json.JSONException;
import java.io.FileOutputStream;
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
        screenshot("editor-" + editor.getResources().getConfiguration().orientation);
        String title = "Полить цветы " + SystemClock.uptimeMillis();
        String note = "Зелёная лейка на балконе";
        LocalDate cutoff = day.plusDays(6);
        runTestOnUiThread(() -> {
            assertFillsWindow(editor);
            TextView label = (TextView)named(editor, "Название");
            assertTrue("Labels must be bold", label.getTypeface().isBold());
            EditText name = editor.findViewById(label.getLabelFor());
            assertNotNull(name);
            name.setText(title);
            named(editor, "Указать время окончания").performClick();
            ((Spinner) require(editor, view -> "Периодичность".contentEquals(description(view)))).setSelection(2);
            ((Spinner) require(editor, view -> "Приём пищи".contentEquals(description(view)))).setSelection(2);
            ((EditText) require(editor, view -> "Заметка".contentEquals(description(view)))).setText(note);
            named(editor, "Без окончания").performClick();
        });
        getInstrumentation().waitForIdleSync();
        runTestOnUiThread(() -> {
            EditorActivity.LastDayPicker fragment = (EditorActivity.LastDayPicker) editor.getFragmentManager()
                    .findFragmentByTag("last-day");
            DatePickerDialog picker = (DatePickerDialog) fragment.getDialog();
            picker.getDatePicker().updateDate(cutoff.getYear(), cutoff.getMonthValue() - 1, cutoff.getDayOfMonth());
            picker.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        });
        getInstrumentation().waitForIdleSync();
        runTestOnUiThread(() -> named(editor, "Добавить свой цвет").performClick());
        getInstrumentation().waitForIdleSync();
        runTestOnUiThread(() -> {
            ColorPickerDialog fragment = (ColorPickerDialog) editor.getFragmentManager().findFragmentByTag("color-picker");
            AlertDialog picker = (AlertDialog) fragment.getDialog();
            View fields = picker.getWindow().getDecorView();
            ((EditText) search(fields, v -> "Код цвета".contentEquals(description(v)))).setText("#A4D9C1");
            ((EditText) search(fields, v -> v instanceof EditText
                    && "Название цвета (необязательно)".equals(String.valueOf(((EditText) v).getHint())))).setText("Шалфей");
            picker.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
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
        assertEquals(0xFFA4D9C1, saved.color);
        assertEquals("Шалфей", store.palette().get(saved.color));
        assertEquals(2, saved.meal);
        assertEquals(note, saved.note);
        assertEquals(cutoff, saved.lastDay);
        assertTrue(saved.occursOn(cutoff));
        assertFalse(saved.occursOn(cutoff.plusDays(3)));
        assertEquals(9 * 60, saved.start);
        assertEquals(10 * 60, saved.end);
        runTestOnUiThread(() -> {
            assertNotNull(named(agenda, "Во время еды\n" + note));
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
        String title = "Напоминание " + suffix;
        Event advance = fixture(title, fire.plusMinutes(15));
        Event start = fixture(title, fire);
        Event checked = fixture("Отмечено " + suffix, fire);
        ReminderReceiver.setDone(context, checked.id, checked.firstDay, true);
        assertEquals(fire.toInstant().toEpochMilli(), store.nextAlarm().longValue());
        ReminderReceiver.arm(context);
        await(() -> notice(advance) != null && notice(start) != null, 85000);
        assertTrue(notice(advance).extras.getCharSequence(Notification.EXTRA_TEXT).toString().contains("Скоро начало"));
        assertTrue(notice(start).extras.getCharSequence(Notification.EXTRA_TEXT).toString().contains("Пора выполнить"));
        assertEquals(title + " 1", notice(start).extras.getCharSequence(Notification.EXTRA_TITLE).toString());
        assertEquals(title + " 2", notice(advance).extras.getCharSequence(Notification.EXTRA_TITLE).toString());
        assertTrue(notice(advance).extras.getCharSequence(Notification.EXTRA_BIG_TEXT).toString().contains("После еды\nНа кухне"));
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

    public void testRenumberOnCreateEditAndDeleteKeepsOccurrenceHistory() {
        LocalDate monday = LocalDate.now().plusWeeks(1).with(java.time.DayOfWeek.MONDAY);
        Event late = fixture("Витамин B12", monday.plusDays(2).atTime(20, 0).atZone(ZoneId.systemDefault()));
        store.setDone(late.id, late.firstDay, true);
        Event early = fixture("витамин   b12", monday.plusDays(2).atTime(8, 0).atZone(ZoneId.systemDefault()));
        // The first Friday is after Wednesday, although the series starts from Monday.
        long friday = store.save(new Event(0, "Витамин B12", monday, 1, -1, 0, 16, Labels.COLORS[0]));
        fixtures.add(friday);
        assertEquals("витамин   b12 1", store.find(early.id).displayTitle());
        assertEquals("Витамин B12 2", store.find(late.id).displayTitle());
        assertEquals("Витамин B12 3", store.find(friday).displayTitle());
        store.save(new Event(late.id, late.title, late.firstDay, early.start, -1, 1, 0, late.color));
        assertEquals(1, store.find(late.id).titleOrder); // same time, earlier creation
        assertEquals(2, store.find(early.id).titleOrder);
        store.save(new Event(early.id, "Другое", early.firstDay, early.start, -1, 1, 0, early.color));
        assertEquals(0, store.find(early.id).titleOrder);
        assertEquals(2, store.find(friday).titleOrder);
        store.remove(friday);
        assertEquals(late.title, store.find(late.id).displayTitle());
        assertTrue(store.completed(late.firstDay).contains(late.id));
    }

    public void testUpgradeFromVersionOneAndPalettePersistence() {
        String file = "upgrade-" + SystemClock.uptimeMillis() + ".db";
        long epoch = LocalDate.now().toEpochDay();
        try {
            try (SQLiteDatabase old = context.openOrCreateDatabase(file, 0, null)) {
                old.execSQL("CREATE TABLE events (id INTEGER PRIMARY KEY AUTOINCREMENT, title TEXT NOT NULL,"
                        + "first_day INTEGER NOT NULL,start_min INTEGER NOT NULL,end_min INTEGER NOT NULL,"
                        + "interval_days INTEGER NOT NULL,weekdays INTEGER NOT NULL,color INTEGER NOT NULL)");
                old.execSQL("CREATE TABLE progress (event INTEGER,day INTEGER,done INTEGER DEFAULT 0,sent INTEGER DEFAULT 0,PRIMARY KEY(event,day))");
                old.execSQL("CREATE TABLE alarms (event INTEGER,lead INTEGER,due INTEGER,PRIMARY KEY(event,lead))");
                old.execSQL("INSERT INTO events VALUES(1,'Полив',?,900,-1,1,0,?), (2,'Полив',?,600,-1,1,0,?)",
                        new Object[]{epoch, Labels.COLORS[0], epoch, Labels.COLORS[1]});
                old.execSQL("INSERT INTO progress VALUES(1,?,1,3)", new Object[]{epoch});
                old.execSQL("INSERT INTO alarms VALUES(1,15,12345)");
                old.setVersion(1);
            }
            try (CalendarStore upgraded = new CalendarStore(context, file)) {
                Event first = upgraded.find(1);
                assertNull(first.lastDay);
                assertEquals(0, first.meal);
                assertEquals("", first.note);
                assertEquals("Полив 2", first.displayTitle());
                assertEquals("Полив 1", upgraded.find(2).displayTitle());
                assertTrue(upgraded.completed(LocalDate.ofEpochDay(epoch)).contains(1L));
                assertEquals(12345L, upgraded.nextAlarm().longValue());
                upgraded.saveColor(0xFFFFFFFE, "Светлый");
                upgraded.saveColor(0xFFFFFFFE, "");
                upgraded.saveColor(Labels.COLORS[0], "Другой");
            }
            try (CalendarStore reopened = new CalendarStore(context, file)) {
                assertEquals(7, reopened.palette().size());
                assertEquals("Светлый", reopened.palette().get(0xFFFFFFFE));
                assertEquals("Терракота", reopened.palette().get(Labels.COLORS[0]));
            }
        } finally {
            context.deleteDatabase(file);
        }
    }

    public void testLanguageSwitchUpdatesSupportAndReminders() throws Throwable {
        String original = AppLanguage.selected(context);
        String oldError = CloudSync.state(context).getString("error", null);
        try {
            runTestOnUiThread(() -> AppLanguage.select(context, "ru"));
            SettingsActivity russian = (SettingsActivity)getInstrumentation().startActivitySync(
                    new Intent(context, SettingsActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            activities.add(russian);
            getInstrumentation().waitForIdleSync();
            assertEquals("Твоя напоминалка", russian.getString(R.string.app_name));
            assertTrue(Labels.date(russian, LocalDate.of(2027, 6, 7), false).contains("июня"));
            android.net.Uri link = android.net.Uri.parse(russian.getString(R.string.support_url));
            android.content.IntentFilter filter = new android.content.IntentFilter(Intent.ACTION_VIEW);
            filter.addDataScheme("https");
            filter.addDataAuthority(link.getHost(), null);
            filter.addDataPath(link.getPath(), android.os.PatternMatcher.PATTERN_LITERAL);
            Instrumentation.ActivityMonitor browser = getInstrumentation().addMonitor(filter,
                    new Instrumentation.ActivityResult(Activity.RESULT_CANCELED, null), true);
            try {
                runTestOnUiThread(() -> named(russian, "Поддержать автора").performClick());
                assertEquals(1, browser.getHits());
            } finally { getInstrumentation().removeMonitor(browser); }

            ZonedDateTime minute = ZonedDateTime.now().truncatedTo(ChronoUnit.MINUTES);
            Event watering = fixture("Полить базилик", minute.plusMinutes(15));
            store.setDone(watering.id, watering.firstDay.plusDays(1), true);
            store.rebuild(minute.minusSeconds(1).toInstant(), minute.getZone());
            ReminderReceiver.deliverAndArm(context);
            await(() -> notice(watering) != null, 5000);
            assertEquals("Выполнено", notice(watering).actions[0].title.toString());
            byte[] calendar = store.snapshot();

            SettingsActivity english = switchLanguage(russian, 2);
            assertEquals("Your Reminder", english.getString(R.string.app_name));
            assertNotNull(named(english, "Settings"));
            assertNotNull(named(english, "Connect Google Drive"));
            assertNull(search(english.root, v -> v instanceof TextView
                    && "Support the developer".contentEquals(((TextView)v).getText())));
            assertNull(search(english.root, v -> v instanceof TextView
                    && "Поддержать автора".contentEquals(((TextView)v).getText())));
            assertEquals("Terracotta", store.palette().get(Labels.COLORS[0]));
            assertTrue(Labels.date(english, LocalDate.of(2027, 6, 7), false).contains("June"));
            assertTrue(java.util.Arrays.equals(calendar, store.snapshot()));
            CloudSync.state(context).edit().putString("error", "Подтвердите доступ к Google Диску в настройках.").commit();
            assertTrue(CloudSync.status(english).contains("Confirm Google Drive access"));
            await(() -> notice(watering) != null && "Mark done".contentEquals(notice(watering).actions[0].title), 5000);
            Notification updated = notice(watering);
            assertEquals("Полить базилик", updated.extras.getCharSequence(Notification.EXTRA_TITLE).toString());
            assertTrue(updated.extras.getCharSequence(Notification.EXTRA_BIG_TEXT).toString().contains("After a meal\nНа кухне"));
            assertTrue(updated.extras.getCharSequence(Notification.EXTRA_TEXT).toString().startsWith("Starting soon"));
            assertTrue((updated.flags & Notification.FLAG_ONLY_ALERT_ONCE) != 0);
            ReminderReceiver.clearDate(context, watering.id, watering.firstDay);

            minute = ZonedDateTime.now().truncatedTo(ChronoUnit.MINUTES);
            Event current = fixture("Stretch", minute);
            store.rebuild(minute.minusSeconds(1).toInstant(), minute.getZone());
            ReminderReceiver.deliverAndArm(context);
            await(() -> notice(current) != null, 5000);
            assertTrue(notice(current).extras.getCharSequence(Notification.EXTRA_TEXT).toString().startsWith("Time to start"));
            notice(current).actions[0].actionIntent.send();
            await(() -> store.completed(current.firstDay).contains(current.id), 5000);
            screenshot("settings-en");

            // Both CI emulators use an English system locale.
            SettingsActivity russianAgain = switchLanguage(english, 1);
            assertNotNull(named(russianAgain, "Поддержать автора"));
            SettingsActivity automatic = switchLanguage(russianAgain, 0);
            assertEquals("", AppLanguage.selected(context));
            assertEquals("Your Reminder", automatic.getString(R.string.app_name));
            assertEquals(0, ((Spinner)require(automatic, v -> "App language".contentEquals(description(v)))).getSelectedItemPosition());
        } finally {
            CloudSync.state(context).edit().putString("error", oldError).commit();
            runTestOnUiThread(() -> {
                for (Activity activity : activities) if (!activity.isDestroyed()) activity.finish();
                AppLanguage.select(context, original);
            });
        }
    }

    private SettingsActivity switchLanguage(SettingsActivity current, int index) throws Throwable {
        Instrumentation.ActivityMonitor monitor = getInstrumentation().addMonitor(SettingsActivity.class.getName(), null, false);
        try {
            runTestOnUiThread(() -> ((Spinner) require(current, v ->
                    current.getString(R.string.language).contentEquals(description(v)))).setSelection(index));
            SettingsActivity updated = (SettingsActivity)getInstrumentation().waitForMonitorWithTimeout(monitor, 10000);
            assertNotNull("Settings should reopen in the selected language", updated);
            activities.add(updated);
            getInstrumentation().waitForIdleSync();
            return updated;
        } finally { getInstrumentation().removeMonitor(monitor); }
    }

    public void testSettingsThemeAndNotificationChanges() throws Throwable {
        LocalDate day = LocalDate.now().plusDays(4);
        Event event = fixture("Проверка настроек", day.atTime(0, 7).atZone(ZoneId.systemDefault()));
        CalendarActivity calendar = (CalendarActivity)getInstrumentation().startActivitySync(
                new Intent(context, CalendarActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        activities.add(calendar);
        Instrumentation.ActivityMonitor open = getInstrumentation().addMonitor(SettingsActivity.class.getName(), null, false);
        runTestOnUiThread(() -> require(calendar, v -> "Настройки".contentEquals(description(v))).performClick());
        SettingsActivity settings = (SettingsActivity)getInstrumentation().waitForMonitorWithTimeout(open, 8000);
        assertNotNull(settings);
        activities.add(settings);
        getInstrumentation().waitForIdleSync();
        try {
            runTestOnUiThread(() -> {
                assertFillsWindow(settings);
                ((Spinner)require(settings, v -> "Когда предупредить заранее".contentEquals(description(v)))).setSelection(7);
                named(settings, "В момент начала").performClick();
            });
            getInstrumentation().waitForIdleSync();
            assertEquals(1440, ReminderOptions.advance(context));
            assertFalse(ReminderOptions.atStart(context));
            assertEquals(event.trigger(day, 1440, ZoneId.systemDefault()).toEpochMilli(), store.nextAlarm().longValue());
            runTestOnUiThread(() -> named(settings, "Присылать напоминания").performClick());
            assertNull(store.nextAlarm());
            runTestOnUiThread(() -> named(settings, "Присылать напоминания").performClick());
            getInstrumentation().waitForIdleSync();
            assertNotNull(store.nextAlarm());
            Instrumentation.ActivityMonitor themed = getInstrumentation().addMonitor(SettingsActivity.class.getName(), null, false);
            runTestOnUiThread(() -> ((Spinner)require(settings, v -> "Тема приложения".contentEquals(description(v)))).setSelection(2));
            SettingsActivity dark = (SettingsActivity)getInstrumentation().waitForMonitorWithTimeout(themed, 8000);
            assertNotNull(dark);
            activities.add(dark);
            getInstrumentation().waitForIdleSync();
            assertTrue(ReminderOptions.dark(context));
            assertTrue(Color.luminance(dark.surface) < 0.1);
            assertTrue(Color.luminance(dark.ink) > 0.65);
            await(() -> {
                Bitmap screen = getInstrumentation().getUiAutomation().takeScreenshot();
                if (screen == null) return false;
                try {
                    int bright = 0;
                    int top = dark.root.getPaddingTop();
                    for (int y = 0; y < top; y += 3)
                        for (int x = 0; x < screen.getWidth(); x += 3)
                            if (Color.luminance(screen.getPixel(x, y)) > 0.35) bright++;
                    return bright > 15;
                } finally { screen.recycle(); }
            }, 5000);
            screenshot("settings-dark");
            // Verify that the optional sign-in enters Android's account picker and that cancellation is harmless.
            Intent pickerIntent = android.accounts.AccountManager.newChooseAccountIntent(null, null,
                    new String[]{"com.google"}, null, null, null, null);
            Instrumentation.ActivityMonitor picker = getInstrumentation().addMonitor(pickerIntent.getComponent().getClassName(),
                    new Instrumentation.ActivityResult(Activity.RESULT_CANCELED, null), true);
            runTestOnUiThread(() -> named(dark, "Подключить Google Диск").performClick());
            getInstrumentation().waitForIdleSync();
            assertEquals(1, picker.getHits());
            assertTrue(CloudSync.account(context).isEmpty());
            getInstrumentation().removeMonitor(picker);
            getInstrumentation().removeMonitor(themed);
        } finally {
            getInstrumentation().removeMonitor(open);
            ReminderOptions.prefs(context).edit().clear().commit();
            ReminderReceiver.updateOptions(context);
        }
    }

    public void testTwoOfflineCalendarsMergeMarksColorsDeletionAndInvalidBackup() throws Exception {
        try (CalendarStore phone = new CalendarStore(context, null); CalendarStore tablet = new CalendarStore(context, null)) {
            LocalDate day = LocalDate.now().plusDays(5);
            long id = phone.save(new Event(0, "Полив", day, 540, -1, 1, 0, Labels.COLORS[0]));
            phone.saveColor(0xFF84AB99, "Лист");
            byte[] baseline = phone.snapshot();
            tablet.merge(CalendarExchange.parse(baseline));
            long other = tablet.all().get(0).id;
            tablet.setDone(other, day, true);
            phone.save(new Event(id, "Полив утром", day, 480, -1, 1, 0, Labels.COLORS[0]));
            long second = tablet.save(new Event(0, "Витамины", day, 660, -1, 1, 0, Labels.COLORS[1]));
            byte[] tabletEdits = tablet.snapshot();
            tablet.merge(CalendarExchange.parse(phone.snapshot()));
            CalendarStore.MergeResult applied = phone.merge(CalendarExchange.parse(tabletEdits));
            assertFalse(applied.editedEvents.contains(id));
            assertEquals(java.util.Collections.singleton(day.toEpochDay()), applied.completedDates.get(id));
            assertTrue(java.util.Arrays.equals(phone.snapshot(), tablet.snapshot()));
            assertEquals(2, phone.all().size());
            assertEquals("Полив утром", tablet.find(other).title);
            assertTrue(phone.completed(day).contains(id));
            assertEquals("Лист", tablet.palette().get(0xFF84AB99));
            tablet.remove(second);
            tablet.setDone(other, day, false);
            phone.merge(CalendarExchange.parse(tablet.snapshot()));
            phone.merge(CalendarExchange.parse(tabletEdits));
            phone.merge(CalendarExchange.parse(baseline));
            assertEquals(1, phone.all().size());
            assertTrue(phone.completed(day).isEmpty());
            byte[] before = phone.snapshot();
            org.json.JSONObject bad = new org.json.JSONObject(new String(before, java.nio.charset.StandardCharsets.UTF_8));
            bad.getJSONArray("records").put(new JSONArray().put(99));
            try {
                phone.merge(CalendarExchange.parse(bad.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8)));
                fail("Malformed data must be rejected before importing any rows");
            } catch (JSONException expected) { }
            assertTrue(java.util.Arrays.equals(before, phone.snapshot()));
        }
    }

    public void testReadableRepeatControls() throws Throwable {
        EditorActivity editor = (EditorActivity)getInstrumentation().startActivitySync(
                new Intent(context, EditorActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        activities.add(editor);
        getInstrumentation().waitForIdleSync();
        Spinner repeat = (Spinner)require(editor, v -> "Периодичность".contentEquals(description(v)));
        runTestOnUiThread(() -> repeat.setSelection(2));
        getInstrumentation().waitForIdleSync();
        runTestOnUiThread(() -> {
            TextView label = (TextView)named(editor, "Интервал в днях");
            assertTrue(label.getTypeface().isBold());
            assertTrue(repeat.getHeight() >= editor.dp(48));
            View field = require(editor, v -> "Интервал в днях".contentEquals(description(v)));
            android.widget.ScrollView viewport = (android.widget.ScrollView)require(editor,
                    view -> view instanceof android.widget.ScrollView);
            Rect bounds = new Rect(0, 0, field.getWidth(), field.getHeight());
            viewport.offsetDescendantRectToMyCoords(field, bounds);
            viewport.scrollTo(0, bounds.centerY() - viewport.getHeight() / 2);
            assertTrue(field.getWidth() > 0);
            Rect visible = new Rect();
            assertTrue(field.getGlobalVisibleRect(visible));
            assertEquals(field.getHeight(), visible.height());
            assertTrue(named(editor, "Сохранить").getGlobalVisibleRect(new Rect()));
        });
        getInstrumentation().waitForIdleSync();
        screenshot("repeat-" + (editor.getResources().getConfiguration().fontScale > 1.2f ? "large" : "normal"));
    }

    private void screenshot(String name) throws Exception {
        Bitmap bitmap = getInstrumentation().getUiAutomation().takeScreenshot();
        assertNotNull(bitmap);
        try (FileOutputStream stream = context.openFileOutput("review-" + name + ".png", Context.MODE_PRIVATE)) {
            assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream));
        } finally { bitmap.recycle(); }
    }

    private Event fixture(String title, ZonedDateTime time) {
        long id = store.save(new Event(0, title, time.toLocalDate(), time.getHour() * 60 + time.getMinute(),
                -1, 1, 0, Labels.COLORS[0], null, 3, "На кухне", 0));
        fixtures.add(id);
        return store.find(id);
    }

    private Notification notice(Event event) {
        for (StatusBarNotification item : context.getSystemService(NotificationManager.class).getActiveNotifications()) {
            if (("event/" + event.id + "/" + event.firstDay.toEpochDay()).equals(item.getTag())) {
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
