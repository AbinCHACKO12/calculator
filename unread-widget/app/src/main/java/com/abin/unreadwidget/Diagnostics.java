package com.abin.unreadwidget;

import android.content.Context;
import android.content.SharedPreferences;

/** Small record of what the notification listener saw, shown on the setup screen. */
final class Diagnostics {

    private static final String PREFS = "diagnostics";

    private Diagnostics() {}

    static void listenerConnected(Context ctx) {
        prefs(ctx).edit().putLong("connected_at", System.currentTimeMillis()).apply();
    }

    static void listenerDisconnected(Context ctx) {
        prefs(ctx).edit().putLong("disconnected_at", System.currentTimeMillis()).apply();
    }

    /** Any notification at all, from any app: proves Android is delivering them. */
    static void sawAny(Context ctx, String pkg) {
        SharedPreferences p = prefs(ctx);
        String apps = p.getString("apps", "{}");
        try {
            org.json.JSONObject o = new org.json.JSONObject(apps);
            o.put(pkg, o.optInt(pkg, 0) + 1);
            apps = o.toString();
        } catch (org.json.JSONException ignored) {
            apps = "{}";
        }
        p.edit().putInt("any_count", p.getInt("any_count", 0) + 1)
                .putLong("any_at", System.currentTimeMillis())
                .putString("apps", apps).apply();
    }

    static void rebindRequested(Context ctx) {
        SharedPreferences p = prefs(ctx);
        p.edit().putInt("rebinds", p.getInt("rebinds", 0) + 1)
                .putLong("rebind_at", System.currentTimeMillis()).apply();
    }

    /** A notification from a followed app, with what was done with it. */
    static void sawApp(Context ctx, Source src, String outcome, String details) {
        SharedPreferences p = prefs(ctx);
        p.edit().putInt(src.id + "_count", p.getInt(src.id + "_count", 0) + 1)
                .putLong(src.id + "_at", System.currentTimeMillis())
                .putString("wa_outcome", src.name() + ": " + outcome)
                .putString("wa_details", details)
                .apply();
        log(ctx, src.name() + ": " + outcome);
    }

    private static final int LOG_SIZE = 12;

    /** Appends one line to a short rolling log, newest first. */
    static void log(Context ctx, String line) {
        SharedPreferences p = prefs(ctx);
        String stamp = android.text.format.DateFormat.format("HH:mm:ss", System.currentTimeMillis()).toString();
        String[] old = p.getString("log", "").split("\n");
        StringBuilder sb = new StringBuilder(stamp).append(' ').append(line);
        int kept = 1;
        for (String o : old) {
            if (o.isEmpty() || kept >= LOG_SIZE) continue;
            sb.append('\n').append(o);
            kept++;
        }
        p.edit().putString("log", sb.toString()).apply();
    }

    /** Remembers the IDs (not the content) of the last apps that posted notifications. */
    static void sawPackage(Context ctx, String pkg) {
        SharedPreferences p = prefs(ctx);
        java.util.LinkedHashSet<String> set = new java.util.LinkedHashSet<>();
        set.add(pkg);
        for (String s : p.getString("pkgs", "").split(",")) if (!s.isEmpty() && set.size() < 15) set.add(s);
        p.edit().putString("pkgs", android.text.TextUtils.join(",", set)).apply();
    }

    static void error(Context ctx, Throwable t) {
        prefs(ctx).edit().putString("error", t.getClass().getSimpleName() + ": " + t.getMessage())
                .putLong("error_at", System.currentTimeMillis()).apply();
    }

    static String report(Context ctx) {
        SharedPreferences p = prefs(ctx);
        StringBuilder sb = new StringBuilder();
        sb.append("Listener running now: ").append(WhatsAppListener.isRunning() ? "yes" : "NO");
        sb.append("\nStay-running service: ").append(StayRunning.enabled(ctx)
                ? (StayRunning.running ? "on, running" : "on, NOT running") : "off");
        sb.append("\nNotification actions held: ").append(NotificationActions.summary());
        int linked = 0;
        java.util.List<MessageStore.Message> stored = MessageStore.load(ctx);
        for (MessageStore.Message m : stored) if (!m.link.isEmpty()) linked++;
        sb.append("\nItems with a saved chat link: ").append(linked).append(" of ").append(stored.size());
        sb.append("\nForward to Sheet: ").append(Forwarder.enabled(ctx)
                ? (Forwarder.configured(ctx) ? "on, waiting to send " + Forwarder.queued(ctx) : "on but not set up")
                : "off");
        sb.append("\nWork-hours mode: ").append(WorkHours.enabled(ctx)
                ? "on, now showing " + WorkHours.currentTab(ctx).name() : "off");
        sb.append("\nListener connected: ").append(time(ctx, p.getLong("connected_at", 0)));
        long disc = p.getLong("disconnected_at", 0);
        if (disc > p.getLong("connected_at", 0)) sb.append("  (stopped ").append(time(ctx, disc)).append(')');
        sb.append("\nNotifications seen (all apps): ").append(p.getInt("any_count", 0))
                .append(", last ").append(time(ctx, p.getLong("any_at", 0)));
        for (Source src : Source.values()) {
            int n = p.getInt(src.id + "_count", 0);
            sb.append("\n").append(ctx.getString(src.label)).append(" notifications seen: ").append(n)
                    .append(", last ").append(time(ctx, p.getLong(src.id + "_at", 0)));
        }
        int rebinds = p.getInt("rebinds", 0);
        if (rebinds > 0) sb.append("\nRestarted listener: ").append(rebinds).append("x, last ")
                .append(time(ctx, p.getLong("rebind_at", 0)));
        try {
            org.json.JSONObject o = new org.json.JSONObject(p.getString("apps", "{}"));
            java.util.List<String> pkgs = new java.util.ArrayList<>();
            java.util.Iterator<String> it = o.keys();
            while (it.hasNext()) pkgs.add(it.next());
            pkgs.sort((a, b) -> o.optInt(b) - o.optInt(a));
            sb.append("\nApps seen:");
            for (int i = 0; i < pkgs.size() && i < 25; i++) {
                sb.append("\n  ").append(pkgs.get(i)).append(" ×").append(o.optInt(pkgs.get(i)));
            }
        } catch (org.json.JSONException ignored) {
            // no list
        }
        String outcome = p.getString("wa_outcome", null);
        if (outcome != null) sb.append("\nLast result: ").append(outcome);
        String details = p.getString("wa_details", null);
        if (details != null) sb.append("\n").append(details);
        sb.append("\nRecent apps posting: ").append(p.getString("pkgs", "none"));
        String log = p.getString("log", "");
        if (!log.isEmpty()) sb.append("\n--- Recent work and WhatsApp notifications ---\n").append(log);
        String err = p.getString("error", null);
        if (err != null) sb.append("\nLast error (").append(time(ctx, p.getLong("error_at", 0)))
                .append("): ").append(err);
        return sb.toString();
    }

    private static String time(Context ctx, long t) {
        if (t == 0) return "never";
        return android.text.format.DateUtils.formatDateTime(ctx, t,
                android.text.format.DateUtils.FORMAT_SHOW_TIME | android.text.format.DateUtils.FORMAT_SHOW_DATE
                        | android.text.format.DateUtils.FORMAT_ABBREV_MONTH);
    }

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
