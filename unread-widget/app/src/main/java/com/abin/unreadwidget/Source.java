package com.abin.unreadwidget;

import android.content.Context;
import android.content.Intent;

/** The apps the widget follows, in the order their tabs appear. */
enum Source {
    TEAMS("teams", R.string.tab_teams, 0xFF6264A7, R.drawable.tab_selected_teams,
            R.string.empty_teams, "com.microsoft.teams"),
    OUTLOOK("outlook", R.string.tab_outlook, 0xFF0F6CBD, R.drawable.tab_selected_outlook,
            R.string.empty_outlook, "com.microsoft.office.outlook", "com.microsoft.outlooklite"),
    WHATSAPP("whatsapp", R.string.tab_whatsapp, 0xFF1DA851, R.drawable.tab_selected_whatsapp,
            R.string.empty_whatsapp, "com.whatsapp", "com.whatsapp.w4b");

    final String id;
    final int label;
    final int color;
    final int selectedBg;
    final int emptyText;
    final String[] packages;

    Source(String id, int label, int color, int selectedBg, int emptyText, String... packages) {
        this.id = id;
        this.label = label;
        this.color = color;
        this.selectedBg = selectedBg;
        this.emptyText = emptyText;
        this.packages = packages;
    }

    /**
     * Matches the known app IDs and their variants (Outlook Lite, Teams previews, WhatsApp
     * Business), since Microsoft ships its apps under more than one ID.
     */
    static Source forPackage(String pkg) {
        if (pkg == null) return null;
        for (Source s : values()) for (String p : s.packages) if (pkg.startsWith(p)) return s;
        if (pkg.startsWith("com.whatsapp")) return WHATSAPP;
        if (pkg.startsWith("com.microsoft.")) {
            if (pkg.contains("teams")) return TEAMS;
            if (pkg.contains("outlook")) return OUTLOOK;
        }
        return null;
    }

    static Source forId(String id) {
        for (Source s : values()) if (s.id.equals(id)) return s;
        return null;
    }

    /** Opens the app itself, or this app's setup screen if it isn't installed. */
    Intent launchIntent(Context ctx) {
        Intent i = null;
        for (String p : packages) {
            i = ctx.getPackageManager().getLaunchIntentForPackage(p);
            if (i != null) break;
        }
        if (i == null) i = new Intent(ctx, MainActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return i;
    }
}
