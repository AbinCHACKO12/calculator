package com.abin.unreadwidget;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.service.notification.NotificationListenerService;

/**
 * Some phones (Xiaomi, Oppo, Vivo…) stop the notification listener in the background without
 * telling it. This checks every ~15 minutes, and whenever the widget is used: if the listener
 * is gone it asks Android to start it again, otherwise it re-reads the notification shade so
 * nothing that arrived meanwhile is missed.
 */
public class KeepAlive extends JobService {

    private static final int JOB_ID = 4711;

    /** Restart the listener if it's gone, else re-read what's in the shade. */
    static void ensureListening(Context ctx) {
        if (!MainActivity.hasNotificationAccess(ctx)) return;
        if (!WhatsAppListener.rescanNow()) {
            Diagnostics.rebindRequested(ctx);
            try {
                NotificationListenerService.requestRebind(new ComponentName(ctx, WhatsAppListener.class));
            } catch (Throwable t) {
                Diagnostics.error(ctx, t);
            }
        }
    }

    static void schedule(Context ctx) {
        JobScheduler js = ctx.getSystemService(JobScheduler.class);
        if (js == null || js.getPendingJob(JOB_ID) != null) return;
        js.schedule(new JobInfo.Builder(JOB_ID, new ComponentName(ctx, KeepAlive.class))
                .setPeriodic(15 * 60 * 1000L)
                .setPersisted(true) // survives a restart of the phone
                .build());
    }

    @Override
    public boolean onStartJob(JobParameters params) {
        ensureListening(this);
        WorkHours.apply(this); // in case the work-hours alarm came late or was lost
        StayRunning.start(this);
        Forwarder.flush(this); // retry anything queued while offline
        return false;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        return true;
    }
}
