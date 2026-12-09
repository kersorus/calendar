package com.kersorus.reminder;

import android.net.Uri;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/** Each installation writes its own file, so an offline phone cannot overwrite another phone's edits. */
final class DriveCalendar {
    static final String SCOPE = "https://www.googleapis.com/auth/drive.appdata";
    private static final String API = "https://www.googleapis.com/drive/v3/files";
    private static final String UPLOAD = "https://www.googleapis.com/upload/drive/v3/files";
    static final String PREFIX = "napominalka-v1-";
    private final String token;
    interface Connections { HttpURLConnection open(URL url) throws IOException; }
    private final Connections connections;

    DriveCalendar(String token) {
        this(token, url -> (HttpURLConnection)url.openConnection());
    }

    DriveCalendar(String token, Connections connections) {
        this.token = token;
        this.connections = connections;
    }

    static final class RemoteFile {
        final String id, name, checksum;
        RemoteFile(JSONObject item) throws JSONException {
            id = item.getString("id");
            name = item.getString("name");
            checksum = item.getString("md5Checksum");
        }
    }

    List<RemoteFile> list() throws Exception {
        List<RemoteFile> all = new ArrayList<>();
        String page = "";
        do {
            Uri.Builder url = Uri.parse(API).buildUpon().appendQueryParameter("spaces", "appDataFolder")
                    .appendQueryParameter("q", "trashed = false and name contains '" + PREFIX + "'")
                    .appendQueryParameter("pageSize", "100")
                    .appendQueryParameter("fields", "nextPageToken,files(id,name,md5Checksum)");
            if (!page.isEmpty()) url.appendQueryParameter("pageToken", page);
            JSONObject result = new JSONObject(new String(call("GET", url.toString(), null, null), StandardCharsets.UTF_8));
            JSONArray files = result.getJSONArray("files");
            for (int i = 0; i < files.length(); i++) all.add(new RemoteFile(files.getJSONObject(i)));
            page = result.optString("nextPageToken");
        } while (!page.isEmpty());
        return all;
    }

    byte[] read(String id) throws IOException {
        return call("GET", API + "/" + Uri.encode(id) + "?alt=media", null, null);
    }

    static String checksum(byte[] bytes) throws Exception {
        // Drive supplies MD5 for binary file comparison. Transport authentication uses HTTPS.
        byte[] digest = MessageDigest.getInstance("MD5").digest(bytes);
        StringBuilder text = new StringBuilder(32);
        for (byte b : digest) text.append(String.format(Locale.ROOT, "%02x", b & 255));
        return text.toString();
    }

    void write(String name, RemoteFile own, byte[] bytes) throws Exception {
        String digest = checksum(bytes);
        if (own != null && digest.equals(own.checksum)) return;
        byte[] response;
        if (own == null) {
            String boundary = UUID.randomUUID().toString();
            JSONObject metadata = new JSONObject().put("name", name).put("mimeType", "application/json")
                    .put("parents", new JSONArray().put("appDataFolder"));
            ByteArrayOutputStream body = new ByteArrayOutputStream();
            body.write(("--" + boundary + "\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n" + metadata
                    + "\r\n--" + boundary + "\r\nContent-Type: application/json\r\n\r\n").getBytes(StandardCharsets.UTF_8));
            body.write(bytes);
            body.write(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
            response = call("POST", UPLOAD + "?uploadType=multipart&fields=md5Checksum", "multipart/related; boundary=" + boundary, body.toByteArray());
        } else {
            response = call("PATCH", UPLOAD + "/" + Uri.encode(own.id) + "?uploadType=media&fields=md5Checksum",
                    "application/json", bytes);
        }
        String uploaded = new JSONObject(new String(response, StandardCharsets.UTF_8)).getString("md5Checksum");
        if (!digest.equals(uploaded)) throw new IOException("Google Диск не подтвердил содержимое копии");
    }

    private byte[] call(String method, String url, String type, byte[] body) throws IOException {
        HttpURLConnection conn = connections.open(new URL(url));
        try {
            conn.setInstanceFollowRedirects(false);
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(30000);
            conn.setRequestMethod(method.equals("PATCH") ? "POST" : method);
            if (method.equals("PATCH")) conn.setRequestProperty("X-HTTP-Method-Override", "PATCH");
            conn.setRequestProperty("Authorization", "Bearer " + token);
            if (body != null) {
                conn.setDoOutput(true);
                conn.setFixedLengthStreamingMode(body.length);
                conn.setRequestProperty("Content-Type", type);
                try (OutputStream out = conn.getOutputStream()) { out.write(body); }
            }
            int status = conn.getResponseCode();
            if (status < 200 || status >= 300) throw new HttpFailure(status);
            return CalendarExchange.read(conn.getInputStream());
        } finally {
            conn.disconnect();
        }
    }

    static final class HttpFailure extends IOException {
        final int status;
        HttpFailure(int status) {
            super("Google Диск вернул код " + status);
            this.status = status;
        }
    }
}
