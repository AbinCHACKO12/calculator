package com.abin.unreadwidget;

import android.app.Notification;
import android.app.PendingIntent;
import android.os.Build;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Remembers, per chat or email, the two actions its notification carries:
 * what tapping it does (open that exact chat/email) and its "Mark as read" button.
 *
 * <p>Android can't save these to storage, so they live in memory. If the phone stops the
 * app, the listener re-reads the notification shade when it restarts and fills this in
 * again; items whose notification is gone fall back to opening the app itself.
 */
final class NotificationActions {

    static final class Entry {
        final PendingIntent open;
        final PendingIntent markRead;

        Entry(PendingIntent open, PendingIntent markRead) {
            this.open = open;
            this.markRead = markRead;
        }
    }

    private static final Map<String, Entry> ENTRIES = new ConcurrentHashMap<>();

    private NotificationActions() {}

    static void remember(String chatKey, Notification n) {
        ENTRIES.put(chatKey, new Entry(n.contentIntent, findMarkRead(n)));
    }

    static void forget(String chatKey) {
        ENTRIES.remove(chatKey);
    }

    static Entry get(String chatKey) {
        return ENTRIES.get(chatKey);
    }

    static boolean canMarkRead(String chatKey) {
        Entry e = ENTRIES.get(chatKey);
        return e != null && e.markRead != null;
    }

    /** "N can open directly, M can be marked read": for the diagnostics report. */
    static String summary() {
        int open = 0, read = 0;
        for (Entry e : ENTRIES.values()) {
            if (e.open != null) open++;
            if (e.markRead != null) read++;
        }
        return open + " can open the exact chat, " + read + " can be marked read";
    }

    /** Finds the notification's "Mark as read" button, including the one meant for watches. */
    private static PendingIntent findMarkRead(Notification n) {
        List<Notification.Action> all = new ArrayList<>();
        if (n.actions != null) for (Notification.Action a : n.actions) all.add(a);
        all.addAll(new Notification.WearableExtender(n).getActions());

        // Apps that label it properly for Android (WhatsApp does).
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            for (Notification.Action a : all) {
                if (a.getSemanticAction() == Notification.Action.SEMANTIC_ACTION_MARK_AS_READ
                        && a.actionIntent != null) {
                    return a.actionIntent;
                }
            }
        }
        // Otherwise go by the button's text ("Mark as read", "Mark read").
        for (Notification.Action a : all) {
            if (a.title == null || a.actionIntent == null) continue;
            if (a.getRemoteInputs() != null && a.getRemoteInputs().length > 0) continue; // a reply box
            String t = a.title.toString().toLowerCase(Locale.ROOT);
            if (t.contains("mark") && t.contains("read") && !t.contains("unread")) return a.actionIntent;
        }
        return null;
    }
}
