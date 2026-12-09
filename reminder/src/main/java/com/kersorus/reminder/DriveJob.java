package com.kersorus.reminder;

import android.app.job.JobParameters;
import android.app.job.JobService;
import android.os.Handler;
import android.os.Looper;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

public final class DriveJob extends JobService {
    private final Map<Integer, AtomicBoolean> running = new HashMap<>();

    @Override public boolean onStartJob(JobParameters params) {
        AtomicBoolean stopped = new AtomicBoolean();
        int id = params.getJobId();
        running.put(id, stopped);
        String session = CloudSync.state(this).getString("session", "");
        CloudSync.IO.execute(() -> {
            boolean ok = CloudSync.run(this, session, stopped::get);
            new Handler(Looper.getMainLooper()).post(() -> {
                if (running.remove(id, stopped)) jobFinished(params, !ok);
            });
        });
        return true;
    }

    @Override public boolean onStopJob(JobParameters params) {
        AtomicBoolean stopped = running.remove(params.getJobId());
        if (stopped != null) stopped.set(true);
        return !CloudSync.account(this).isEmpty();
    }
}
