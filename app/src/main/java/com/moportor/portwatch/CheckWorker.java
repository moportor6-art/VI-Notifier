package com.moportor.portwatch;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.work.Constraints;
import androidx.work.ExistingPeriodicWorkPolicy;
import androidx.work.NetworkType;
import androidx.work.PeriodicWorkRequest;
import androidx.work.WorkManager;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import java.util.List;
import java.util.concurrent.TimeUnit;

/** Revisa PortWatch VI en segundo plano (aunque la app esté cerrada) y avisa de los cambios. */
public class CheckWorker extends Worker {
    public CheckWorker(@NonNull Context c, @NonNull WorkerParameters p) { super(c, p); }

    @NonNull
    @Override
    public Result doWork() {
        try {
            String json = Tracker.download();
            Tracker.saveCache(getApplicationContext(), json);
            List<Tracker.Alert> alerts = Tracker.diff(getApplicationContext(), json);
            Notifier.post(getApplicationContext(), alerts);
            return Result.success();
        } catch (Exception e) {
            return Result.retry();
        }
    }

    public static void schedule(Context c, boolean replace) {
        int minutes = Math.max(15, Tracker.prefs(c).getInt(Tracker.P_INTERVAL, 30));
        PeriodicWorkRequest req = new PeriodicWorkRequest.Builder(CheckWorker.class, minutes, TimeUnit.MINUTES)
                .setConstraints(new Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build();
        WorkManager.getInstance(c).enqueueUniquePeriodicWork("portwatch-check",
                replace ? ExistingPeriodicWorkPolicy.UPDATE : ExistingPeriodicWorkPolicy.KEEP, req);
    }
}
