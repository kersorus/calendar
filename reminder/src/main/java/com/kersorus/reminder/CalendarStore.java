package com.kersorus.reminder;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class CalendarStore extends SQLiteOpenHelper {
    private static final String COLUMNS = "id,title,first_day,start_min,end_min,interval_days,weekdays,color,"
            + "last_day,meal,note,title_order,sync_key";
    private static CalendarStore instance;
    private final Context context;

    static synchronized CalendarStore get(Context context) {
        if (instance == null) instance = new CalendarStore(context.getApplicationContext(), "reminders.db");
        return instance;
    }

    CalendarStore(Context context, String filename) {
        super(context, filename, null, 3);
        this.context = context.getApplicationContext();
    }

    @Override public void onConfigure(SQLiteDatabase db) {
        db.setForeignKeyConstraintsEnabled(true);
    }

    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE events (id INTEGER PRIMARY KEY AUTOINCREMENT, title TEXT NOT NULL,"
                + "first_day INTEGER NOT NULL, start_min INTEGER NOT NULL, end_min INTEGER NOT NULL,"
                + "interval_days INTEGER NOT NULL, weekdays INTEGER NOT NULL, color INTEGER NOT NULL,"
                + "last_day INTEGER, meal INTEGER NOT NULL DEFAULT 0, note TEXT NOT NULL DEFAULT '',"
                + "title_order INTEGER NOT NULL DEFAULT 0,sync_key TEXT NOT NULL)");
        db.execSQL("CREATE TABLE progress (event INTEGER NOT NULL REFERENCES events(id) ON DELETE CASCADE,"
                + "day INTEGER NOT NULL, done INTEGER NOT NULL DEFAULT 0, sent INTEGER NOT NULL DEFAULT 0,"
                + "PRIMARY KEY(event,day))");
        db.execSQL("CREATE TABLE alarms (event INTEGER NOT NULL REFERENCES events(id) ON DELETE CASCADE,"
                + "lead INTEGER NOT NULL, due INTEGER NOT NULL, PRIMARY KEY(event,lead))");
        db.execSQL("CREATE INDEX alarms_due ON alarms(due)");
        createPalette(db);
        CalendarExchange.create(db);
    }

    @Override public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE events ADD COLUMN last_day INTEGER");
            db.execSQL("ALTER TABLE events ADD COLUMN meal INTEGER NOT NULL DEFAULT 0");
            db.execSQL("ALTER TABLE events ADD COLUMN note TEXT NOT NULL DEFAULT ''");
            db.execSQL("ALTER TABLE events ADD COLUMN title_order INTEGER NOT NULL DEFAULT 0");
            createPalette(db);
        }
        if (oldVersion < 3) {
            db.execSQL("ALTER TABLE events ADD COLUMN sync_key TEXT");
            CalendarExchange.create(db);
            List<Event> legacy = readAll(db);
            legacy.sort(java.util.Comparator.comparingLong(e -> e.id));
            for (Event e : legacy) {
                String key = CalendarExchange.newKey(db);
                db.execSQL("UPDATE events SET sync_key=? WHERE id=?", new Object[]{key, e.id});
                CalendarExchange.record(db, CalendarExchange.EVENT, key, 0, CalendarExchange.eventData(e));
            }
            try (Cursor c = db.rawQuery("SELECT sync_key,day FROM events JOIN progress ON event=id WHERE done=1", null)) {
                while (c.moveToNext()) CalendarExchange.record(db, CalendarExchange.MARK, c.getString(0), c.getLong(1), true);
            }
            try (Cursor c = db.rawQuery("SELECT color,name FROM palette", null)) {
                while (c.moveToNext()) CalendarExchange.record(db, CalendarExchange.COLOR, Labels.hex(c.getInt(0)), 0, c.getString(1));
            }
            renumberTitles(db);
        }
    }

    private static void createPalette(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE palette (id INTEGER PRIMARY KEY, color INTEGER NOT NULL UNIQUE, name TEXT NOT NULL)");
    }

    Map<Integer, String> palette() {
        Map<Integer, String> result = new LinkedHashMap<>();
        String[] presets = AppLanguage.localized(context).getResources().getStringArray(R.array.preset_colors);
        for (int i = 0; i < Labels.COLORS.length; i++) result.put(Labels.COLORS[i], presets[i]);
        try (Cursor c = getReadableDatabase().rawQuery("SELECT color,name FROM palette ORDER BY id", null)) {
            while (c.moveToNext()) {
                int color = c.getInt(0);
                String name = c.getString(1);
                result.put(color, name.isEmpty() ? Labels.hex(color) : name);
            }
        }
        return result;
    }

    void saveColor(int color, String name) {
        for (int preset : Labels.COLORS) if (preset == color) return;
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            String label = name.trim();
            db.execSQL("INSERT OR IGNORE INTO palette(color,name) VALUES(?,?)", new Object[]{color, label});
            if (!label.isEmpty()) db.execSQL("UPDATE palette SET name=? WHERE color=?", new Object[]{label, color});
            try (Cursor c = db.rawQuery("SELECT name FROM palette WHERE color=?", new String[]{Integer.toString(color)})) {
                c.moveToFirst();
                CalendarExchange.record(db, CalendarExchange.COLOR, Labels.hex(color), 0, c.getString(0));
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    private static Event read(Cursor c) {
        Event event = new Event(c.getLong(0), c.getString(1), LocalDate.ofEpochDay(c.getLong(2)),
                c.getInt(3), c.getInt(4), c.getInt(5), c.getInt(6), c.getInt(7),
                c.isNull(8) ? null : LocalDate.ofEpochDay(c.getLong(8)), c.getInt(9), c.getString(10), c.getInt(11));
        event.syncKey = c.isNull(12) ? "" : c.getString(12);
        return event;
    }

    List<Event> all() {
        return readAll(getReadableDatabase());
    }

    private static List<Event> readAll(SQLiteDatabase db) {
        List<Event> result = new ArrayList<>();
        try (Cursor c = db.rawQuery("SELECT " + COLUMNS
                + " FROM events ORDER BY start_min,title,id", null)) {
            while (c.moveToNext()) result.add(read(c));
        }
        return result;
    }

    private static void renumberTitles(SQLiteDatabase db) {
        Map<String, List<Event>> groups = new HashMap<>();
        for (Event event : readAll(db)) {
            groups.computeIfAbsent(event.titleKey(), key -> new ArrayList<>()).add(event);
        }
        for (List<Event> group : groups.values()) {
            group.sort(Event.CHRONOLOGICAL);
            for (int i = 0; i < group.size(); i++) {
                Event event = group.get(i);
                int order = group.size() == 1 ? 0 : i + 1;
                if (order != event.titleOrder) db.execSQL("UPDATE events SET title_order=? WHERE id=?",
                        new Object[]{order, event.id});
            }
        }
    }

    Event find(long id) {
        try (Cursor c = getReadableDatabase().rawQuery("SELECT " + COLUMNS
                + " FROM events WHERE id=?", new String[]{Long.toString(id)})) {
            return c.moveToFirst() ? read(c) : null;
        }
    }

    Set<Long> completed(LocalDate day) {
        Set<Long> result = new HashSet<>();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT event FROM progress WHERE day=? AND done=1",
                new String[]{Long.toString(day.toEpochDay())})) {
            while (c.moveToNext()) result.add(c.getLong(0));
        }
        return result;
    }

    private static int phaseBit(int lead) {
        return lead > 0 ? 1 : 2;
    }

    private boolean alreadyHandled(long id, LocalDate day, int lead) {
        try (Cursor c = getReadableDatabase().rawQuery("SELECT done,sent FROM progress WHERE event=? AND day=?",
                new String[]{Long.toString(id), Long.toString(day.toEpochDay())})) {
            return c.moveToFirst() && (c.getInt(0) != 0 || (c.getInt(1) & phaseBit(lead)) != 0);
        }
    }

    private void planPhase(Event event, int lead, Instant now, ZoneId zone) {
        SQLiteDatabase db = getWritableDatabase();
        LocalDate day = event.nextAlarmDay(now, zone, lead, d -> alreadyHandled(event.id, d, lead));
        if (day == null) {
            db.execSQL("DELETE FROM alarms WHERE event=? AND lead=?", new Object[]{event.id, lead});
        } else {
            db.execSQL("INSERT OR REPLACE INTO alarms(event,lead,due) VALUES(?,?,?)",
                    new Object[]{event.id, lead, event.trigger(day, lead, zone).toEpochMilli()});
        }
    }

    private void plan(Event event, Instant now, ZoneId zone) {
        getWritableDatabase().delete("alarms", "event=?", new String[]{Long.toString(event.id)});
        if (!ReminderOptions.enabled(context)) return;
        int advance = ReminderOptions.advance(context);
        if (advance > 0) planPhase(event, advance, now, zone);
        if (ReminderOptions.atStart(context)) planPhase(event, Event.START, now, zone);
    }

    long save(Event event) {
        if (event.onOrAfter(event.firstDay) == null) throw new IllegalArgumentException("Пустой период события");
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            ContentValues row = CalendarExchange.eventValues(event);
            long id = event.id;
            String key;
            if (id == 0) {
                key = CalendarExchange.newKey(db);
                row.put("sync_key", key);
                id = db.insertOrThrow("events", null, row);
            } else {
                Event previous = find(id);
                if (previous == null) return 0;
                key = previous.syncKey;
                db.update("events", row, "id=?", new String[]{Long.toString(id)});
                if (previous.start != event.start) {
                    db.execSQL("UPDATE progress SET sent=0 WHERE event=? AND day>=?",
                            new Object[]{id, LocalDate.now().toEpochDay()});
                }
            }
            CalendarExchange.record(db, CalendarExchange.EVENT, key, 0, CalendarExchange.eventData(event));
            renumberTitles(db);
            plan(find(id), Instant.now(), ZoneId.systemDefault());
            db.setTransactionSuccessful();
            return id;
        } finally {
            db.endTransaction();
        }
    }

    void remove(long id) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            Event original = find(id);
            if (original == null) return;
            CalendarExchange.record(db, CalendarExchange.EVENT, original.syncKey, 0, JSONObject.NULL);
            db.delete("events", "id=?", new String[]{Long.toString(id)});
            renumberTitles(db);
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    void setDone(long id, LocalDate day, boolean done) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            Event event = find(id);
            if (event == null || !event.occursOn(day)) return;
            CalendarExchange.record(db, CalendarExchange.MARK, event.syncKey, day.toEpochDay(), done);
            Object[] key = {id, day.toEpochDay()};
            db.execSQL("INSERT OR IGNORE INTO progress(event,day) VALUES(?,?)", key);
            db.execSQL("UPDATE progress SET done=? WHERE event=? AND day=?",
                    new Object[]{done ? 1 : 0, id, key[1]});
            plan(event, Instant.now(), ZoneId.systemDefault());
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    byte[] snapshot() {
        return CalendarExchange.snapshot(getReadableDatabase());
    }

    private Event byKey(SQLiteDatabase db, String key) {
        try (Cursor c = db.rawQuery("SELECT " + COLUMNS + " FROM events WHERE sync_key=?", new String[]{key})) {
            return c.moveToFirst() ? read(c) : null;
        }
    }

    static final class MergeResult {
        final Set<Long> editedEvents = new HashSet<>();
        final Map<Long, Set<Long>> completedDates = new HashMap<>();
        boolean changed;
    }

    // Incoming edits and the associated reminder schedule become visible together.
    MergeResult merge(List<JSONArray> rows) throws JSONException {
        MergeResult changes = new MergeResult();
        Set<Long> affected = new HashSet<>();
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            for (JSONArray row : rows) {
                if (!CalendarExchange.accept(db, row)) continue;
                changes.changed = true;
                String key = row.getString(1);
                int kind = row.getInt(0);
                if (kind == CalendarExchange.COLOR) {
                    int color = android.graphics.Color.parseColor(key);
                    db.execSQL("INSERT OR REPLACE INTO palette(color,name) VALUES(?,?)", new Object[]{color, row.getString(5)});
                    continue;
                }
                Event old = byKey(db, key);
                if (old != null) affected.add(old.id);
                if (kind == CalendarExchange.MARK) {
                    if (old != null) {
                        long day = row.getLong(2);
                        boolean done = row.getBoolean(5);
                        CalendarExchange.applyMark(db, old.id, day, done);
                        if (done) changes.completedDates.computeIfAbsent(old.id, unused -> new HashSet<>()).add(day);
                        else if (changes.completedDates.containsKey(old.id)) changes.completedDates.get(old.id).remove(day);
                    }
                } else if (row.isNull(5)) {
                    if (old != null) changes.editedEvents.add(old.id);
                    db.delete("events", "sync_key=?", new String[]{key});
                } else {
                    Event event = CalendarExchange.decodeEvent(row.getJSONArray(5));
                    ContentValues values = CalendarExchange.eventValues(event);
                    if (old == null) {
                        values.put("sync_key", key);
                        long id = db.insertOrThrow("events", null, values);
                        affected.add(id);
                        CalendarExchange.applyMarks(db, key, id);
                    } else {
                        changes.editedEvents.add(old.id);
                        db.update("events", values, "sync_key=?", new String[]{key});
                        if (old.start != event.start) db.execSQL("UPDATE progress SET sent=0 WHERE event=? AND day>=?",
                                new Object[]{old.id, LocalDate.now().toEpochDay()});
                    }
                }
            }
            if (!affected.isEmpty()) {
                renumberTitles(db);
                Instant now = Instant.now();
                ZoneId zone = ZoneId.systemDefault();
                for (long id : affected) {
                    Event event = find(id);
                    if (event != null) plan(event, now, zone);
                }
            }
            db.setTransactionSuccessful();
            return changes;
        } finally {
            db.endTransaction();
        }
    }

    void rebuild(Instant now, ZoneId zone) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            for (Event event : all()) plan(event, now, zone);
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    Long nextAlarm() {
        try (Cursor c = getReadableDatabase().rawQuery("SELECT due FROM alarms ORDER BY due LIMIT 1", null)) {
            return c.moveToFirst() ? c.getLong(0) : null;
        }
    }

    interface Delivery {
        void show(Event event, LocalDate day, int lead);
    }

    void deliverDue(Instant now, ZoneId zone, Delivery delivery) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            // Snapshot before replacing rows, including events that share the same minute.
            List<long[]> due = new ArrayList<>();
            try (Cursor c = db.rawQuery("SELECT event,lead FROM alarms WHERE due<=? ORDER BY due",
                    new String[]{Long.toString(now.toEpochMilli())})) {
                while (c.moveToNext()) due.add(new long[]{c.getLong(0), c.getInt(1)});
            }
            for (long[] row : due) {
                Event event = find(row[0]);
                int lead = (int) row[1];
                // After a power-off, an older pending row may cover several missed occurrences.
                LocalDate day = event.latestAlarmDay(now, zone, lead);
                if (day != null && !alreadyHandled(event.id, day, lead) && event.stillRelevant(day, lead, now, zone)) {
                    delivery.show(event, day, lead);
                    db.execSQL("INSERT OR IGNORE INTO progress(event,day) VALUES(?,?)", new Object[]{event.id, day.toEpochDay()});
                    db.execSQL("UPDATE progress SET sent=(sent | ?) WHERE event=? AND day=?",
                            new Object[]{phaseBit(lead), event.id, day.toEpochDay()});
                }
                planPhase(event, lead, now, zone);
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }
}
