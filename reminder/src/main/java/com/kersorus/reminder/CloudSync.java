package com.kersorus.reminder;

import android.accounts.Account;
import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;

import com.google.android.gms.auth.api.identity.AuthorizationRequest;
import com.google.android.gms.auth.api.identity.AuthorizationResult;
import com.google.android.gms.auth.api.identity.ClearTokenRequest;
import com.google.android.gms.auth.api.identity.Identity;
import com.google.android.gms.common.api.Scope;
import com.google.android.gms.tasks.Tasks;

import org.json.JSONArray;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.text.DateFormat;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

final class CloudSync {
    static final ExecutorService IO = Executors.newSingleThreadExecutor();
    private static final int CHANGED = 12001, PERIODIC = 12002;

    static SharedPreferences state(Context c) {
        return c.getSharedPreferences("drive", Context.MODE_PRIVATE);
    }

    static String account(Context c) {
        return state(c).getString("account", "");
    }

    static AuthorizationRequest access(String name) {
        return AuthorizationRequest.builder().setAccount(new Account(name, "com.google"))
                .setRequestedScopes(Collections.singletonList(new Scope(DriveCalendar.SCOPE))).build();
    }

    static void connect(Context c, String name) {
        state(c).edit().putString("account", name).putString("session", UUID.randomUUID().toString())
                .remove("error").remove("last").remove("synced").apply();
        schedulePeriodic(c);
        changed(c);
    }

    static void disconnect(Context c) {
        state(c).edit().remove("account").remove("session").remove("error").remove("last")
                .remove("dirty").remove("synced").apply();
        JobScheduler jobs = c.getSystemService(JobScheduler.class);
        jobs.cancel(CHANGED);
        jobs.cancel(PERIODIC);
    }

    private static JobInfo.Builder job(Context c, int id) {
        return new JobInfo.Builder(id, new ComponentName(c, DriveJob.class))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPersisted(true);
    }

    static void schedulePeriodic(Context c) {
        if (account(c).isEmpty()) return;
        JobScheduler jobs = c.getSystemService(JobScheduler.class);
        if (jobs.getPendingJob(PERIODIC) == null)
            jobs.schedule(job(c, PERIODIC).setPeriodic(TimeUnit.HOURS.toMillis(3)).build());
    }

    static void changed(Context c) {
        if (!account(c).isEmpty()) c.getSystemService(JobScheduler.class)
                .schedule(job(c, CHANGED).setMinimumLatency(2500).build());
    }

    static void edited(Context c) {
        if (account(c).isEmpty()) return;
        state(c).edit().putString("dirty", UUID.randomUUID().toString()).apply();
        changed(c);
    }

    private enum Problem {
        PERMISSION(R.string.sync_permission), NETWORK(R.string.sync_network),
        DENIED(R.string.sync_denied), FORMAT(R.string.sync_format);

        final int text;
        Problem(int text) { this.text = text; }

        static int fromStorage(Context context, String value) {
            for (Problem problem : values()) if (value.equals(problem.name())) return problem.text;
            // Version 1.2 stored the Russian message itself in this preference.
            Configuration config = new Configuration();
            config.setLocale(java.util.Locale.forLanguageTag("ru"));
            Context oldLanguage = context.createConfigurationContext(config);
            for (Problem problem : values()) if (value.equals(oldLanguage.getString(problem.text))) return problem.text;
            return R.string.sync_network;
        }
    }

    static String status(Context c) {
        SharedPreferences state = state(c);
        long last = state.getLong("last", 0);
        String time = last == 0 ? c.getString(R.string.first_sync_pending) : c.getString(R.string.last_sync,
                DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT, Labels.locale(c)).format(new Date(last)));
        if (last > 0 && !state.getString("dirty", "").equals(state.getString("synced", "")))
            time += "\n" + c.getString(R.string.pending_changes);
        String error = state.getString("error", "");
        return error.isEmpty() ? time : time + "\n" + c.getString(Problem.fromStorage(c, error));
    }

    static void apply(Context c, List<JSONArray> rows) throws Exception {
        CalendarStore.MergeResult result = CalendarStore.get(c).merge(rows);
        for (long id : result.editedEvents) ReminderReceiver.clearVisible(c, id);
        result.completedDates.forEach((id, dates) -> {
            for (long day : dates) ReminderReceiver.clearDate(c, id, java.time.LocalDate.ofEpochDay(day));
        });
        if (result.changed) {
            ReminderReceiver.refreshVisibleTitles(c);
            ReminderReceiver.arm(c);
            state(c).edit().putString("updated", UUID.randomUUID().toString()).apply();
        }
    }

    private static String deviceName(Context c) throws IOException {
        File file = new File(c.getNoBackupFilesDir(), "drive-installation");
        if (!file.exists()) {
            File tmp = File.createTempFile("drive", ".tmp", c.getNoBackupFilesDir());
            try {
                Files.write(tmp.toPath(), UUID.randomUUID().toString().getBytes(StandardCharsets.US_ASCII));
                Files.move(tmp.toPath(), file.toPath(), java.nio.file.StandardCopyOption.ATOMIC_MOVE);
            } finally { tmp.delete(); }
        }
        String id = UUID.fromString(new String(Files.readAllBytes(file.toPath()), StandardCharsets.US_ASCII)).toString();
        return DriveCalendar.PREFIX + id + ".json";
    }

    // Runs on IO. All devices pull and merge before uploading, including on first connection.
    static boolean run(Context c, String session, BooleanSupplier canceled) {
        SharedPreferences prefs = state(c);
        String account = account(c);
        BooleanSupplier inactive = () -> canceled.getAsBoolean() || !session.equals(prefs.getString("session", ""));
        if (account.isEmpty() || inactive.getAsBoolean()) return true;
        String token = null;
        try {
            AuthorizationResult result = Tasks.await(Identity.getAuthorizationClient(c).authorize(access(account)), 35, TimeUnit.SECONDS);
            token = result.getAccessToken();
            if (result.hasResolution() || token == null) {
                if (!inactive.getAsBoolean()) prefs.edit().putString("error", Problem.PERMISSION.name()).apply();
                return true;
            }
            DriveCalendar drive = new DriveCalendar(token);
            String name = deviceName(c);
            DriveCalendar.RemoteFile own = null;
            CalendarStore store = CalendarStore.get(c);
            String localDigest = DriveCalendar.checksum(store.snapshot());
            for (DriveCalendar.RemoteFile file : drive.list()) {
                if (inactive.getAsBoolean()) return true;
                if (file.name.equals(name) && (own == null || file.id.compareTo(own.id) < 0)) own = file;
                if (localDigest.equals(file.checksum)) continue;
                byte[] bytes = drive.read(file.id);
                if (!DriveCalendar.checksum(bytes).equals(file.checksum)) throw new IOException("Копия изменилась во время загрузки");
                List<JSONArray> edits = CalendarExchange.parse(bytes);
                if (inactive.getAsBoolean()) return true;
                apply(c, edits);
            }
            if (inactive.getAsBoolean()) return true;
            String generation = prefs.getString("dirty", "");
            byte[] merged = store.snapshot();
            if (merged.length > CalendarExchange.LIMIT) throw new IOException("Копия больше 16 МБ");
            if (own != null || !CalendarExchange.parse(merged).isEmpty()) drive.write(name, own, merged);
            if (!inactive.getAsBoolean()) {
                prefs.edit().putLong("last", System.currentTimeMillis()).putString("synced", generation).remove("error").apply();
                if (!generation.equals(prefs.getString("dirty", "")) || !Arrays.equals(merged, store.snapshot())) changed(c);
            }
            return true;
        } catch (Exception e) {
            if (inactive.getAsBoolean()) return true;
            Problem problem = Problem.NETWORK;
            if (e instanceof DriveCalendar.HttpFailure) {
                int status = ((DriveCalendar.HttpFailure)e).status;
                if (status == 401 && token != null) Identity.getAuthorizationClient(c)
                        .clearToken(ClearTokenRequest.builder().setToken(token).build());
                if (status == 401 || status == 403)
                    problem = Problem.DENIED;
            } else if (e instanceof org.json.JSONException) {
                problem = Problem.FORMAT;
            }
            prefs.edit().putString("error", problem.name()).apply();
            return false;
        }
    }
}
