package com.kersorus.reminder;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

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
            + "last_day,meal,note,title_order";
    private static CalendarStore instance;

    static synchronized CalendarStore get(Context context) {
        if (instance == null) instance = new CalendarStore(context.getApplicationContext(), "reminders.db");
        return instance;
    }

    CalendarStore(Context context, String filename) {
        super(context, filename, null, 2);
    }

    @Override public void onConfigure(SQLiteDatabase db) {
        db.setForeignKeyConstraintsEnabled(true);
    }

    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE events (id INTEGER PRIMARY KEY AUTOINCREMENT, title TEXT NOT NULL,"
                + "first_day INTEGER NOT NULL, start_min INTEGER NOT NULL, end_min INTEGER NOT NULL,"
                + "interval_days INTEGER NOT NULL, weekdays INTEGER NOT NULL, color INTEGER NOT NULL,"
                + "last_day INTEGER, meal INTEGER NOT NULL DEFAULT 0, note TEXT NOT NULL DEFAULT '',"
                + "title_order INTEGER NOT NULL DEFAULT 0)");
        db.execSQL("CREATE TABLE progress (event INTEGER NOT NULL REFERENCES events(id) ON DELETE CASCADE,"
                + "day INTEGER NOT NULL, done INTEGER NOT NULL DEFAULT 0, sent INTEGER NOT NULL DEFAULT 0,"
                + "PRIMARY KEY(event,day))");
        db.execSQL("CREATE TABLE alarms (event INTEGER NOT NULL REFERENCES events(id) ON DELETE CASCADE,"
                + "lead INTEGER NOT NULL, due INTEGER NOT NULL, PRIMARY KEY(event,lead))");
        db.execSQL("CREATE INDEX alarms_due ON alarms(due)");
        createPalette(db);
    }

    @Override public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE events ADD COLUMN last_day INTEGER");
            db.execSQL("ALTER TABLE events ADD COLUMN meal INTEGER NOT NULL DEFAULT 0");
            db.execSQL("ALTER TABLE events ADD COLUMN note TEXT NOT NULL DEFAULT ''");
            db.execSQL("ALTER TABLE events ADD COLUMN title_order INTEGER NOT NULL DEFAULT 0");
            createPalette(db);
            renumberTitles(db);
        }
    }

    private static void createPalette(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE palette (id INTEGER PRIMARY KEY, color INTEGER NOT NULL UNIQUE, name TEXT NOT NULL)");
    }

    Map<Integer, String> palette() {
        Map<Integer, String> result = new LinkedHashMap<>();
        for (int i = 0; i < Labels.COLORS.length; i++) result.put(Labels.COLORS[i], Labels.COLOR_NAMES[i]);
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
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    private static Event read(Cursor c) {
        return new Event(c.getLong(0), c.getString(1), LocalDate.ofEpochDay(c.getLong(2)),
                c.getInt(3), c.getInt(4), c.getInt(5), c.getInt(6), c.getInt(7),
                c.isNull(8) ? null : LocalDate.ofEpochDay(c.getLong(8)), c.getInt(9), c.getString(10), c.getInt(11));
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
        return lead == Event.ADVANCE ? 1 : 2;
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
        planPhase(event, Event.ADVANCE, now, zone);
        planPhase(event, Event.START, now, zone);
    }

    long save(Event event) {
        if (event.onOrAfter(event.firstDay) == null) throw new IllegalArgumentException("Пустой период события");
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            ContentValues row = new ContentValues();
            row.put("title", event.title);
            row.put("first_day", event.firstDay.toEpochDay());
            row.put("start_min", event.start);
            row.put("end_min", event.end);
            row.put("interval_days", event.interval);
            row.put("weekdays", event.weekdays);
            row.put("color", event.color);
            if (event.lastDay == null) row.putNull("last_day");
            else row.put("last_day", event.lastDay.toEpochDay());
            row.put("meal", event.meal);
            row.put("note", event.note);
            long id = event.id;
            if (id == 0) {
                id = db.insertOrThrow("events", null, row);
            } else {
                Event previous = find(id);
                if (previous == null) return 0;
                db.update("events", row, "id=?", new String[]{Long.toString(id)});
                if (previous.start != event.start) {
                    db.execSQL("UPDATE progress SET sent=0 WHERE event=? AND day>=?",
                            new Object[]{id, LocalDate.now().toEpochDay()});
                }
            }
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
