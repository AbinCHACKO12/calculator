package com.abin.unreadwidget;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;

/**
 * A do-nothing foreground service. Its only job is to make HyperOS (and other strict
 * battery managers) leave the app alone, so the notification listener keeps running and
 * the "open exact chat" / "Mark as read" actions it holds in memory aren't wiped.
 *
 * <p>Android requires a notification for it; it's silent and minimised, and can be hidden
 * by long-pressing it and turning that category off.
 */
public class StayRunning extends Service {

    private static final String CHANNEL = "stay_running";
    private static final int NOTIFICATION_ID = 1;
    private static final String PREFS = "stay_running";
    static volatile boolean running;

    static boolean enabled(Context c) {
        return prefs(c).getBoolean("enabled", true);
    }

    static void setEnabled(Context c, boolean on) {
        prefs(c).edit().putBoolean("enabled", on).apply();
        if (on) start(c); else c.stopService(new Intent(c, StayRunning.class));
    }

    /** Starts it if it's switched on. Safe to call often, and from the background. */
    static void start(Context c) {
        if (!enabled(c) || !MainActivity.hasNotificationAccess(c)) return;
        try {
            c.startForegroundService(new Intent(c, StayRunning.class));
        } catch (Throwable t) {
            // Android refuses this from the background unless battery limits are off for the
            // app; it is started again the next time the app or widget is used.
            Diagnostics.error(c, t);
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        NotificationManager nm = getSystemService(NotificationManager.class);
        NotificationChannel ch = new NotificationChannel(CHANNEL,
                getString(R.string.stay_channel), NotificationManager.IMPORTANCE_MIN);
        ch.setShowBadge(false);
        nm.createNotificationChannel(ch);

        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class),
                PendingIntent.FLAG_IMMUTABLE);
        Notification n = new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_chat)
                .setContentTitle(getString(R.string.stay_title))
                .setContentText(getString(R.string.stay_text))
                .setContentIntent(open)
                .setOngoing(true)
                .setShowWhen(false)
                .build();
        try {
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(NOTIFICATION_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            } else {
                startForeground(NOTIFICATION_ID, n);
            }
        } catch (Throwable t) {
            Diagnostics.error(this, t);
            stopSelf();
            return START_NOT_STICKY;
        }
        running = true;
        // The listener lives in this same process; make sure it's connected too.
        KeepAlive.ensureListening(this);
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        running = false;
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
