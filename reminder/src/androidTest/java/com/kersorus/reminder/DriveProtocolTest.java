package com.kersorus.reminder;

import android.test.AndroidTestCase;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

public final class DriveProtocolTest extends AndroidTestCase {
    public void testPrivateFolderPaginationMediaAndUploads() throws Exception {
        byte[] sample = "{\"version\":1}".getBytes(StandardCharsets.UTF_8);
        String digest = DriveCalendar.checksum(sample);
        String name = DriveCalendar.PREFIX + "device.json";
        JSONObject file = new JSONObject().put("id", "sample").put("name", name).put("md5Checksum", digest);
        String page = new JSONObject().put("nextPageToken", "page-2").put("files", new JSONArray().put(file)).toString();
        String last = new JSONObject().put("files", new JSONArray()).toString();
        String upload = new JSONObject().put("md5Checksum", digest).toString();
        String[] responses = {page, last, new String(sample, StandardCharsets.UTF_8), upload, upload};
        List<Reply> calls = new ArrayList<>();
        DriveCalendar drive = new DriveCalendar("fixture", url -> {
            Reply reply = new Reply(url, responses[calls.size()]);
            calls.add(reply);
            return reply;
        });
        List<DriveCalendar.RemoteFile> files = drive.list();
        assertEquals(1, files.size());
        assertTrue(calls.get(0).getURL().getQuery().contains("spaces=appDataFolder"));
        assertTrue(calls.get(1).getURL().getQuery().contains("pageToken=page-2"));
        assertEquals(digest, DriveCalendar.checksum(drive.read(files.get(0).id)));
        drive.write(name, null, sample);
        assertTrue(calls.get(3).body.toString("UTF-8").contains("\"parents\":[\"appDataFolder\"]"));
        assertTrue(calls.get(3).body.toString("UTF-8").contains(new String(sample, StandardCharsets.UTF_8)));
        drive.write(name, files.get(0), sample);
        assertEquals(4, calls.size());
        file.put("md5Checksum", "previous");
        drive.write(name, new DriveCalendar.RemoteFile(file), sample);
        assertEquals("PATCH", calls.get(4).getRequestProperty("X-HTTP-Method-Override"));
        assertTrue(java.util.Arrays.equals(sample, calls.get(4).body.toByteArray()));
        for (Reply call : calls) {
            assertEquals("www.googleapis.com", call.getURL().getHost());
            assertEquals("Bearer fixture", call.getRequestProperty("Authorization"));
        }
    }

    private static final class Reply extends HttpURLConnection {
        final ByteArrayOutputStream body = new ByteArrayOutputStream();
        final byte[] response;
        Reply(URL url, String result) {
            super(url);
            response = result.getBytes(StandardCharsets.UTF_8);
        }
        @Override public int getResponseCode() { return 200; }
        @Override public InputStream getInputStream() { return new ByteArrayInputStream(response); }
        @Override public OutputStream getOutputStream() { return body; }
        @Override public void connect() {}
        @Override public void disconnect() {}
        @Override public boolean usingProxy() { return false; }
    }
}
