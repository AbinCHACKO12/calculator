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
    static void sawAny(Context ctx) {
        SharedPreferences p = prefs(ctx);
        p.edit().putInt("any_count", p.getInt("any_count", 0) + 1)
                .putLong("any_at", System.currentTimeMillis()).apply();
    }

    /** A WhatsApp notification, with what was done with it. */
    static void sawWhatsApp(Context ctx, String outcome, String details) {
        SharedPreferences p = prefs(ctx);
        p.edit().putInt("wa_count", p.getInt("wa_count", 0) + 1)
                .putLong("wa_at", System.currentTimeMillis())
                .putString("wa_outcome", outcome)
                .putString("wa_details", details)
                .apply();
    }

    static void error(Context ctx, Throwable t) {
        prefs(ctx).edit().putString("error", t.getClass().getSimpleName() + ": " + t.getMessage())
                .putLong("error_at", System.currentTimeMillis()).apply();
    }

    static String report(Context ctx) {
        SharedPreferences p = prefs(ctx);
        StringBuilder sb = new StringBuilder();
        sb.append("Listener connected: ").append(time(ctx, p.getLong("connected_at", 0)));
        long disc = p.getLong("disconnected_at", 0);
        if (disc > p.getLong("connected_at", 0)) sb.append("  (stopped ").append(time(ctx, disc)).append(')');
        sb.append("\nNotifications seen (all apps): ").append(p.getInt("any_count", 0))
                .append(", last ").append(time(ctx, p.getLong("any_at", 0)));
        sb.append("\nWhatsApp notifications seen: ").append(p.getInt("wa_count", 0))
                .append(", last ").append(time(ctx, p.getLong("wa_at", 0)));
        String outcome = p.getString("wa_outcome", null);
        if (outcome != null) sb.append("\nLast WhatsApp result: ").append(outcome);
        String details = p.getString("wa_details", null);
        if (details != null) sb.append("\n").append(details);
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
