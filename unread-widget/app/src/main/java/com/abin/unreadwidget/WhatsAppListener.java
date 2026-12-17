package com.abin.unreadwidget;

import android.app.Notification;
import android.app.Person;
import android.os.Build;
import android.os.Bundle;
import android.os.Parcelable;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Reads the notifications of WhatsApp, Microsoft Teams and Outlook. None of them lets
 * other apps read messages directly, so their notifications are the only source.
 *
 * <p>The class keeps its original name: Android ties the notification access the user
 * granted to this name, and renaming it would silently switch that access off.
 */
public class WhatsAppListener extends NotificationListenerService {

    /** The running listener, so the setup screen can ask it to scan again. */
    private static volatile WhatsAppListener instance;

    /** Notifications that are never messages or emails. */
    private static final Set<String> IGNORED_CATEGORIES = new HashSet<>(Arrays.asList(
            Notification.CATEGORY_CALL, Notification.CATEGORY_PROGRESS,
            Notification.CATEGORY_SERVICE, Notification.CATEGORY_STATUS,
            Notification.CATEGORY_SYSTEM, Notification.CATEGORY_ALARM,
            Notification.CATEGORY_TRANSPORT, Notification.CATEGORY_NAVIGATION,
            Notification.CATEGORY_REMINDER, Notification.CATEGORY_EVENT,
            Notification.CATEGORY_ERROR));

    /** WhatsApp adds " (2 messages)" to chat names; names like "Class (2020)" are kept. */
    private static final Pattern COUNT_SUFFIX = Pattern.compile("\\s*\\(\\d+\\s+[^)]+\\)$");

    /** Re-reads every notification in the shade. Returns false if the listener isn't running. */
    static boolean isRunning() {
        return instance != null;
    }

    static boolean rescanNow() {
        WhatsAppListener l = instance;
        if (l == null) return false;
        l.scanActive();
        return true;
    }

    @Override
    public void onListenerConnected() {
        instance = this;
        Diagnostics.listenerConnected(this);
        KeepAlive.schedule(this);
        StayRunning.start(this);
        scanActive();
    }

    @Override
    public void onListenerDisconnected() {
        instance = null;
        Diagnostics.listenerDisconnected(this);
    }

    private void scanActive() {
        try {
            StatusBarNotification[] active = getActiveNotifications();
            if (active != null) for (StatusBarNotification sbn : active) onNotificationPosted(sbn);
        } catch (Throwable t) {
            Diagnostics.error(this, t);
        }
    }

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        try {
            Diagnostics.sawAny(this, sbn.getPackageName());
            Diagnostics.sawPackage(this, sbn.getPackageName());
            Source src = Source.forPackage(sbn.getPackageName());
            if (src != null) {
                handle(src, sbn);
            } else if (sbn.getPackageName().startsWith("com.microsoft.")) {
                Diagnostics.log(this, "other Microsoft app, not followed: " + sbn.getPackageName());
            }
        } catch (Throwable t) {
            // Never let one odd notification kill the listener.
            Diagnostics.error(this, t);
        }
    }

    @SuppressWarnings("deprecation")
    private void handle(Source src, StatusBarNotification sbn) {
        Notification n = sbn.getNotification();
        Bundle extras = n.extras;
        boolean summary = (n.flags & Notification.FLAG_GROUP_SUMMARY) != 0;
        String details = "pkg=" + sbn.getPackageName() + " user=" + sbn.getUser() + " category=" + n.category
                + " summary=" + summary + " ongoing=" + ((n.flags & Notification.FLAG_ONGOING_EVENT) != 0)
                + " chatId=" + maskedId(n.getShortcutId()) + " tag=" + maskedId(sbn.getTag())
                + "\nkeys=" + (extras == null ? "none" : extras.keySet());

        if (extras == null) { Diagnostics.sawApp(this, src, "skipped: no content", details); return; }
        if ((n.flags & Notification.FLAG_ONGOING_EVENT) != 0) {
            Diagnostics.sawApp(this, src, "skipped: ongoing (call, sync or upload)", details);
            return;
        }
        if (n.category != null && IGNORED_CATEGORIES.contains(n.category)) {
            Diagnostics.sawApp(this, src, "skipped: not a message (" + n.category + ")", details);
            return;
        }

        String chatKey = sbn.getKey();
        String title = str(extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE));
        if (title.isEmpty()) title = str(extras.getCharSequence(Notification.EXTRA_TITLE));
        title = COUNT_SUFFIX.matcher(title).replaceFirst("");
        if (title.isEmpty()) title = getString(src.label);

        // 1. Chat notifications (WhatsApp, Teams) carry the chat's recent messages.
        List<MessageStore.Message> msgs = new ArrayList<>();
        Parcelable[] history = extras.getParcelableArray(Notification.EXTRA_MESSAGES);
        if (history != null) {
            for (Parcelable p : history) {
                if (!(p instanceof Bundle)) continue;
                Bundle b = (Bundle) p;
                String text = str(b.getCharSequence("text"));
                if (text.isEmpty()) continue;
                String sender = senderOf(b);
                if (sender == null) sender = title;
                long time = b.getLong("time", 0);
                if (time == 0) time = sbn.getPostTime();
                msgs.add(new MessageStore.Message(src, chatKey, title, sender, text, time));
            }
        }
        if (!msgs.isEmpty()) {
            NotificationActions.remember(chatKey, n); // before saving, so the ✓ shows at once
            String link = DeepLinks.forNotification(src, sbn);
            for (MessageStore.Message m : msgs) m.withLink(link);
            MessageStore.replaceChat(this, chatKey, msgs);
            String threadKey1 = threadKeyOf(src, sbn);
            for (MessageStore.Message m : msgs) Forwarder.maybeForward(this, src, m.sender, m.text, threadKey1, m.time);
            Diagnostics.sawApp(this, src, "saved " + msgs.size() + " message(s) from \"" + title + "\""
                    + actionsNote(chatKey, link), details);
            return;
        }

        // 2. A summary ("12 messages from 4 chats", "5 new emails") repeats the others,
        //    but some apps post a single item as a summary with no others: keep that one.
        if (summary && hasSiblings(sbn)) {
            Diagnostics.sawApp(this, src, "skipped: summary", details);
            return;
        }
        if (!summary) dropSummaryOf(sbn);

        // 3. One notification per email (Outlook) or an older plain style:
        //    title = sender, text = subject, big text = subject and preview.
        CharSequence[] lines = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES);
        String text = str(extras.getCharSequence(Notification.EXTRA_BIG_TEXT));
        if (text.isEmpty()) text = str(extras.getCharSequence(Notification.EXTRA_TEXT));
        if (lines != null && lines.length > 0) {
            for (CharSequence line : lines) {
                String l = str(line);
                if (!l.isEmpty()) msgs.add(new MessageStore.Message(src, chatKey, title, title, l, sbn.getPostTime()));
            }
        } else if (!text.isEmpty()) {
            msgs.add(new MessageStore.Message(src, chatKey, title, title, text, sbn.getPostTime()));
        }
        if (msgs.isEmpty()) {
            Diagnostics.sawApp(this, src, "skipped: no message text", details);
            return;
        }
        // The notification shows its current state, so it replaces what was stored for it.
        NotificationActions.remember(chatKey, n); // before saving, so the ✓ shows at once
        String link = DeepLinks.forNotification(src, sbn);
        for (MessageStore.Message m : msgs) m.withLink(link);
        MessageStore.replaceChat(this, chatKey, msgs);
        String threadKey3 = threadKeyOf(src, sbn);
        for (MessageStore.Message m : msgs) Forwarder.maybeForward(this, src, m.sender, m.text, threadKey3, m.time);
        Diagnostics.sawApp(this, src, "saved " + msgs.size() + " item(s) from \"" + title + "\""
                + actionsNote(chatKey, link), details);
    }

    /** A stable per-chat key for the forwarded row: Teams thread id, else none. */
    @SuppressWarnings("deprecation")
    private static String threadKeyOf(Source src, StatusBarNotification sbn) {
        if (src != Source.TEAMS) return "";
        Bundle x = sbn.getNotification().extras;
        String t = x == null ? null : str(x.get("sourceThreadId"));
        if (t == null || !t.startsWith("19:")) t = sbn.getNotification().getShortcutId();
        return (t != null && t.startsWith("19:")) ? t : "";
    }

    /** " [open ✓, mark-read ✗, saved link ✓]": what a tap on this item will be able to do. */
    private static String actionsNote(String chatKey, String link) {
        NotificationActions.Entry e = NotificationActions.get(chatKey);
        return " [open " + (e != null && e.open != null ? "✓" : "✗")
                + ", mark-read " + (e != null && e.markRead != null ? "✓" : "✗")
                + ", saved link " + (link != null ? "✓" : "✗") + "]";
    }

    /** True if other notifications of the same app and group are showing. */
    private boolean hasSiblings(StatusBarNotification sbn) {
        StatusBarNotification[] active = activeOrEmpty();
        for (StatusBarNotification o : active) {
            if (o.getKey().equals(sbn.getKey())) continue;
            if (!o.getPackageName().equals(sbn.getPackageName())) continue;
            if (!o.getGroupKey().equals(sbn.getGroupKey())) continue;
            if ((o.getNotification().flags & Notification.FLAG_GROUP_SUMMARY) == 0) return true;
        }
        return false;
    }

    /** Once real items arrive, remove anything that was kept from their group's summary. */
    private void dropSummaryOf(StatusBarNotification sbn) {
        for (StatusBarNotification o : activeOrEmpty()) {
            if (!o.getPackageName().equals(sbn.getPackageName())) continue;
            if (!o.getGroupKey().equals(sbn.getGroupKey())) continue;
            if ((o.getNotification().flags & Notification.FLAG_GROUP_SUMMARY) != 0) {
                MessageStore.removeChat(this, o.getKey());
            }
        }
    }

    private StatusBarNotification[] activeOrEmpty() {
        try {
            StatusBarNotification[] a = getActiveNotifications();
            return a == null ? new StatusBarNotification[0] : a;
        } catch (Throwable t) {
            return new StatusBarNotification[0];
        }
    }

    @Override
    public void onNotificationRemoved(StatusBarNotification sbn, RankingMap rankingMap, int reason) {
        try {
            Source src = Source.forPackage(sbn.getPackageName());
            if (src == null) return;
            if ((sbn.getNotification().flags & Notification.FLAG_GROUP_SUMMARY) == 0) {
                Diagnostics.log(this, src.name() + ": notification removed, " + reasonText(reason));
            }
            // The app clears its notification when the message is read (here or on another
            // device), and a tap opens it. A plain swipe-away keeps it in the widget,
            // because it's still unread.
            if (reason == REASON_APP_CANCEL || reason == REASON_APP_CANCEL_ALL || reason == REASON_CLICK) {
                NotificationActions.forget(sbn.getKey());
                MessageStore.removeChat(this, sbn.getKey());
            }
        } catch (Throwable t) {
            Diagnostics.error(this, t);
        }
    }

    /** Shows only the kind of ID ("…@s.whatsapp.net", "19:…@thread.v2"), never the number. */
    private static String maskedId(String id) {
        if (id == null) return "none";
        int at = id.indexOf('@');
        String head = id.startsWith("19:") ? "19:" : "";
        return at >= 0 ? head + "…" + id.substring(at) : head + "…(" + id.length() + " chars)";
    }

    private static String reasonText(int reason) {
        switch (reason) {
            case REASON_APP_CANCEL:
            case REASON_APP_CANCEL_ALL: return "cleared by the app (read) → removed from widget";
            case REASON_CLICK: return "tapped → removed from widget";
            case REASON_CANCEL: return "swiped away → kept";
            case REASON_CANCEL_ALL: return "cleared with Clear all → kept";
            case REASON_TIMEOUT: return "timed out → kept";
            case REASON_LISTENER_CANCEL: return "cleared by another app → kept";
            case REASON_GROUP_SUMMARY_CANCELED: return "its group was cleared → kept";
            default: return "reason " + reason + " → kept";
        }
    }

    /** Name of who wrote a message, or null if the notification doesn't say. */
    @SuppressWarnings("deprecation")
    private static String senderOf(Bundle b) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            Parcelable p = b.getParcelable("sender_person");
            if (p instanceof Person) {
                CharSequence name = ((Person) p).getName();
                if (name != null && name.length() > 0) return name.toString();
            }
        }
        String s = str(b.getCharSequence("sender"));
        return s.isEmpty() ? null : s;
    }

    private static String str(CharSequence cs) {
        return cs == null ? "" : cs.toString().trim();
    }

    private static String str(Object o) {
        return o == null ? null : o.toString();
    }
}
