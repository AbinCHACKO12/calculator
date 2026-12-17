package com.abin.unreadwidget;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.text.format.DateFormat;

import java.util.Calendar;

/**
 * Work-hours mode: when work starts the widget switches to Teams or Outlook, and when it
 * ends it switches to WhatsApp. It only switches at those moments, so a tab you pick by
 * hand stays until the next start or end of work.
 */
public class WorkHours extends BroadcastReceiver {

    private static final String PREFS = "work_hours";
    static final int DEFAULT_START = 9 * 60 + 30; // minutes after midnight
    static final int DEFAULT_END = 18 * 60 + 30;
    /** Bit 0 = Monday … bit 6 = Sunday. Monday to Friday by default. */
    static final int DEFAULT_DAYS = 0b0011111;

    // ---- Settings ---------------------------------------------------------------------

    static boolean enabled(Context c) { return prefs(c).getBoolean("enabled", false); }
    static int start(Context c) { return prefs(c).getInt("start", DEFAULT_START); }
    static int end(Context c) { return prefs(c).getInt("end", DEFAULT_END); }
    static int days(Context c) { return prefs(c).getInt("days", DEFAULT_DAYS); }

    static Source workTab(Context c) {
        Source s = Source.forId(prefs(c).getString("work_tab", Source.TEAMS.id));
        return s == null ? Source.TEAMS : s;
    }

    /** Saves the settings and switches the widget right away to match them. */
    static void save(Context c, boolean enabled, int start, int end, int days, Source workTab) {
        prefs(c).edit().putBoolean("enabled", enabled).putInt("start", start).putInt("end", end)
                .putInt("days", days).putString("work_tab", workTab.id)
                .remove("last_period") // apply now, not only at the next start or end
                .apply();
        apply(c);
    }

    // ---- Behaviour --------------------------------------------------------------------

    static boolean isWorkTime(Context c, Calendar now) {
        int dayBit = 1 << ((now.get(Calendar.DAY_OF_WEEK) + 5) % 7); // Monday = bit 0
        int minute = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE);
        int s = start(c), e = end(c);
        if (s <= e) return (days(c) & dayBit) != 0 && minute >= s && minute < e;
        // Overnight shift (e.g. 22:00–06:00): the part after midnight belongs to the day before.
        if (minute >= s) return (days(c) & dayBit) != 0;
        int prevBit = 1 << ((now.get(Calendar.DAY_OF_WEEK) + 4) % 7);
        return minute < e && (days(c) & prevBit) != 0;
    }

    /** The tab the widget should show right now, or null if work-hours mode is off. */
    static Source currentTab(Context c) {
        if (!enabled(c)) return null;
        return isWorkTime(c, Calendar.getInstance()) ? workTab(c) : Source.WHATSAPP;
    }

    /** Switches the widget when work starts or ends, and sets an alarm for the next change. */
    static void apply(Context c) {
        if (!enabled(c)) {
            cancelAlarm(c);
            return;
        }
        String period = isWorkTime(c, Calendar.getInstance()) ? "work" : "off";
        if (!period.equals(prefs(c).getString("last_period", ""))) {
            prefs(c).edit().putString("last_period", period).apply();
            UnreadWidgetProvider.selectForAll(c, currentTab(c));
        }
        scheduleNext(c);
    }

    @Override
    public void onReceive(Context c, Intent intent) {
        apply(c);
    }

    /** Next start or end of work, checked minute by minute over the coming week. */
    private static void scheduleNext(Context c) {
        Calendar t = Calendar.getInstance();
        t.set(Calendar.SECOND, 0);
        t.set(Calendar.MILLISECOND, 0);
        boolean now = isWorkTime(c, t);
        for (int i = 0; i < 8 * 24 * 60; i++) {
            t.add(Calendar.MINUTE, 1);
            if (isWorkTime(c, t) != now) break;
        }
        AlarmManager am = c.getSystemService(AlarmManager.class);
        if (am == null) return;
        // Not exact to the second, but Android fires it within a few minutes; the
        // 15-minute keep-alive check also applies the change if the alarm is late.
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, t.getTimeInMillis(), alarmIntent(c));
    }

    private static void cancelAlarm(Context c) {
        AlarmManager am = c.getSystemService(AlarmManager.class);
        if (am != null) am.cancel(alarmIntent(c));
    }

    private static PendingIntent alarmIntent(Context c) {
        return PendingIntent.getBroadcast(c, 0, new Intent(c, WorkHours.class),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    static String formatTime(Context c, int minutes) {
        Calendar t = Calendar.getInstance();
        t.set(Calendar.HOUR_OF_DAY, minutes / 60);
        t.set(Calendar.MINUTE, minutes % 60);
        return DateFormat.getTimeFormat(c).format(t.getTime());
    }

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
