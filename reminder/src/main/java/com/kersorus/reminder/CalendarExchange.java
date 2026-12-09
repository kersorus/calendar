package com.kersorus.reminder;

import android.content.ContentValues;
import android.database.Cursor;
import android.database.DatabaseUtils;
import android.database.sqlite.SQLiteDatabase;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.json.JSONTokener;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

/** The portable calendar contains user edits. Device alarms and notification receipts stay local. */
final class CalendarExchange {
    static final int EVENT = 0, MARK = 1, COLOR = 2;
    static final int LIMIT = 16 * 1024 * 1024;
    private static final String FORMAT = "tvoya-napominalka";
    private static final String UUID_PATTERN = "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}";
    private static final Pattern TAG = Pattern.compile(UUID_PATTERN);
    private static final Pattern KEY = Pattern.compile("[0-9]{15}-" + UUID_PATTERN);

    static void create(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE edits(kind INTEGER,k TEXT,day INTEGER,rev INTEGER NOT NULL,"
                + "tag TEXT NOT NULL,value TEXT NOT NULL,PRIMARY KEY(kind,k,day))");
        db.execSQL("CREATE INDEX edits_rev ON edits(rev)");
        db.execSQL("CREATE UNIQUE INDEX events_sync ON events(sync_key)");
    }

    private static long nextRevision(SQLiteDatabase db) {
        return Math.max(System.currentTimeMillis(), 1 + DatabaseUtils.longForQuery(db,
                "SELECT coalesce(max(rev),0) FROM edits", null));
    }

    static String newKey(SQLiteDatabase db) {
        return String.format(Locale.ROOT, "%015d-%s", nextRevision(db), UUID.randomUUID());
    }

    static void record(SQLiteDatabase db, int kind, String key, long day, Object value) {
        put(db, kind, key, day, nextRevision(db), UUID.randomUUID().toString(), value);
    }

    private static void put(SQLiteDatabase db, int kind, String key, long day, long rev, String tag, Object value) {
        db.execSQL("INSERT OR REPLACE INTO edits(kind,k,day,rev,tag,value) VALUES(?,?,?,?,?,?)",
                new Object[]{kind, key, day, rev, tag, new JSONArray().put(value).toString()});
    }

    static JSONArray eventData(Event e) {
        return new JSONArray().put(e.title).put(e.firstDay.toEpochDay()).put(e.start).put(e.end)
                .put(e.interval).put(e.weekdays).put(e.color)
                .put(e.lastDay == null ? JSONObject.NULL : (Object)e.lastDay.toEpochDay()).put(e.meal).put(e.note);
    }

    static Event decodeEvent(JSONArray a) throws JSONException {
        require(a.length() == 10 && a.get(0) instanceof String && a.get(9) instanceof String);
        String title = a.getString(0), note = a.getString(9);
        require(!title.trim().isEmpty() && title.length() <= 180 && note.length() <= 500);
        LocalDate first = LocalDate.ofEpochDay(integer(a, 1, -3650000, 3650000));
        int start = (int)integer(a, 2, 0, 1439), end = (int)integer(a, 3, -1, 1439);
        int interval = (int)integer(a, 4, 0, 99999), weekdays = (int)integer(a, 5, 0, 127);
        int color = (int)integer(a, 6, 0xFF000000, -1);
        LocalDate last = a.isNull(7) ? null : LocalDate.ofEpochDay(integer(a, 7, -3650000, 3650000));
        int meal = (int)integer(a, 8, 0, Labels.MEALS.length - 1);
        require((end == -1 || end > start) && (interval == 0 || weekdays == 0));
        Event event = new Event(0, title, first, start, end, interval, weekdays, color, last, meal, note, 0);
        require(event.onOrAfter(first) != null);
        return event;
    }

    static byte[] snapshot(SQLiteDatabase db) {
        JSONArray records = new JSONArray();
        try (Cursor c = db.rawQuery("SELECT kind,k,day,rev,tag,value FROM edits ORDER BY kind,k,day", null)) {
            while (c.moveToNext()) {
                records.put(new JSONArray().put(c.getInt(0)).put(c.getString(1)).put(c.getLong(2))
                        .put(c.getLong(3)).put(c.getString(4)).put(new JSONArray(c.getString(5)).get(0)));
            }
            return new JSONObject().put("format", FORMAT).put("version", 1).put("records", records)
                    .toString().getBytes(StandardCharsets.UTF_8);
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    static byte[] read(InputStream input) throws IOException {
        if (input == null) throw new IOException("Не удалось открыть файл");
        try (InputStream stream = input; ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[16384];
            for (int n; (n = stream.read(buffer)) != -1;) {
                if (bytes.size() + n > LIMIT) throw new IOException("Файл больше 16 МБ");
                bytes.write(buffer, 0, n);
            }
            return bytes.toByteArray();
        }
    }

    static List<JSONArray> parse(byte[] bytes) throws JSONException {
        require(bytes.length <= LIMIT);
        JSONTokener tokens = new JSONTokener(new String(bytes, StandardCharsets.UTF_8));
        Object input = tokens.nextValue();
        require(input instanceof JSONObject && tokens.nextClean() == 0);
        JSONObject root = (JSONObject)input;
        require(FORMAT.equals(root.optString("format")) && root.getInt("version") == 1);
        JSONArray rows = root.getJSONArray("records");
        List<JSONArray> result = new ArrayList<>(rows.length());
        for (int i = 0; i < rows.length(); i++) {
            JSONArray row = rows.getJSONArray(i);
            require(row.length() == 6);
            int kind = (int)integer(row, 0, EVENT, COLOR);
            String key = row.getString(1);
            require(kind == COLOR ? key.matches("#[0-9A-F]{6}") : KEY.matcher(key).matches());
            long day = integer(row, 2, -3650000, 3650000);
            require(kind == MARK || day == 0);
            integer(row, 3, 1, 253402300799999L);
            require(TAG.matcher(row.getString(4)).matches());
            Object data = row.get(5);
            if (kind == EVENT && data != JSONObject.NULL) decodeEvent(row.getJSONArray(5));
            if (kind == MARK) require(data instanceof Boolean);
            if (kind == COLOR) require(data instanceof String && ((String)data).length() <= 40);
            result.add(row);
        }
        return result;
    }

    private static long integer(JSONArray row, int i, long min, long max) throws JSONException {
        Object value = row.get(i);
        require(value instanceof Integer || value instanceof Long);
        long number = ((Number)value).longValue();
        require(number >= min && number <= max);
        return number;
    }

    private static void require(boolean valid) throws JSONException {
        if (!valid) throw new JSONException("Формат копии календаря не поддерживается");
    }

    // One writer per Drive file. Revisions and tie breakers also converge for offline edits
    // to the same event. A deletion keeps its revision, including after a manual restore.
    static boolean accept(SQLiteDatabase db, JSONArray row) throws JSONException {
        int kind = row.getInt(0);
        String key = row.getString(1), tag = row.getString(4);
        long day = row.getLong(2), rev = row.getLong(3);
        try (Cursor c = db.rawQuery("SELECT rev,tag FROM edits WHERE kind=? AND k=? AND day=?",
                new String[]{Integer.toString(kind), key, Long.toString(day)})) {
            if (c.moveToFirst() && (rev < c.getLong(0) || rev == c.getLong(0) && tag.compareTo(c.getString(1)) <= 0))
                return false;
        }
        put(db, kind, key, day, rev, tag, row.get(5));
        return true;
    }

    static void applyMarks(SQLiteDatabase db, String key, long id) throws JSONException {
        try (Cursor c = db.rawQuery("SELECT day,value FROM edits WHERE kind=1 AND k=?", new String[]{key})) {
            while (c.moveToNext()) applyMark(db, id, c.getLong(0), new JSONArray(c.getString(1)).getBoolean(0));
        }
    }

    static void applyMark(SQLiteDatabase db, long id, long day, boolean done) {
        db.execSQL("INSERT OR IGNORE INTO progress(event,day) VALUES(?,?)", new Object[]{id, day});
        db.execSQL("UPDATE progress SET done=? WHERE event=? AND day=?", new Object[]{done ? 1 : 0, id, day});
    }

    static ContentValues eventValues(Event event) {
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
        return row;
    }
}
