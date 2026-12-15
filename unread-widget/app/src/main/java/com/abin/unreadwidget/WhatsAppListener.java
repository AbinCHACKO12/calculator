package com.abin.unreadwidget;

import android.app.Notification;
import android.app.Person;
import android.os.Build;
import android.os.Bundle;
import android.os.Parcelable;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

import java.util.ArrayList;
import java.util.List;

/**
 * Reads WhatsApp's own notifications (WhatsApp has no public API for personal chats,
 * so this is the only way an app can see incoming messages).
 */
public class WhatsAppListener extends NotificationListenerService {

    /** The running listener, so the setup screen can ask it to scan again. */
    private static volatile WhatsAppListener instance;

    static boolean isWhatsApp(String pkg) {
        return pkg != null && pkg.startsWith("com.whatsapp");
    }

    /** Re-reads every notification in the shade. Returns false if the listener isn't running. */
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
            Diagnostics.sawAny(this);
            if (!isWhatsApp(sbn.getPackageName())) return;
            handleWhatsApp(sbn);
        } catch (Throwable t) {
            // Never let one odd notification kill the listener.
            Diagnostics.error(this, t);
        }
    }

    @SuppressWarnings("deprecation")
    private void handleWhatsApp(StatusBarNotification sbn) {
        Notification n = sbn.getNotification();
        Bundle extras = n.extras;
        boolean summary = (n.flags & Notification.FLAG_GROUP_SUMMARY) != 0;
        String details = "pkg=" + sbn.getPackageName() + " category=" + n.category
                + " summary=" + summary + " ongoing=" + ((n.flags & Notification.FLAG_ONGOING_EVENT) != 0)
                + "\nkeys=" + (extras == null ? "none" : extras.keySet());

        if (extras == null) { Diagnostics.sawWhatsApp(this, "skipped: no content", details); return; }
        if ((n.flags & Notification.FLAG_ONGOING_EVENT) != 0) {
            Diagnostics.sawWhatsApp(this, "skipped: ongoing (call, backup or web session)", details);
            return;
        }

        String chatKey = sbn.getKey();
        String title = str(extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE));
        if (title.isEmpty()) title = str(extras.getCharSequence(Notification.EXTRA_TITLE));
        if (title.isEmpty()) title = "WhatsApp";

        // 1. Chat notifications carry the chat's recent messages (MessagingStyle).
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
                msgs.add(new MessageStore.Message(chatKey, title, sender, text, time));
            }
        }
        if (!msgs.isEmpty()) {
            MessageStore.replaceChat(this, chatKey, msgs);
            Diagnostics.sawWhatsApp(this, "saved " + msgs.size() + " message(s) from \"" + title + "\"", details);
            return;
        }

        // 2. A summary ("12 messages from 4 chats") repeats what the chat notifications hold.
        if (summary) { Diagnostics.sawWhatsApp(this, "skipped: summary", details); return; }

        // 3. Older style: plain title + text, or inbox-style lines.
        CharSequence[] lines = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES);
        String text = str(extras.getCharSequence(Notification.EXTRA_BIG_TEXT));
        if (text.isEmpty()) text = str(extras.getCharSequence(Notification.EXTRA_TEXT));
        if (lines != null && lines.length > 0) {
            for (CharSequence line : lines) {
                String l = str(line);
                if (!l.isEmpty()) MessageStore.add(this,
                        new MessageStore.Message(chatKey, title, title, l, sbn.getPostTime()));
            }
            Diagnostics.sawWhatsApp(this, "saved " + lines.length + " line(s) from \"" + title + "\"", details);
        } else if (!text.isEmpty()) {
            MessageStore.add(this, new MessageStore.Message(chatKey, title, title, text, sbn.getPostTime()));
            Diagnostics.sawWhatsApp(this, "saved 1 message from \"" + title + "\"", details);
        } else {
            Diagnostics.sawWhatsApp(this, "skipped: no message text", details);
        }
    }

    @Override
    public void onNotificationRemoved(StatusBarNotification sbn, RankingMap rankingMap, int reason) {
        try {
            if (!isWhatsApp(sbn.getPackageName())) return;
            // WhatsApp clears the notification when the chat is read (here or on another device),
            // and a tap opens the chat. A plain swipe-away keeps the messages in the widget,
            // because they are still unread.
            if (reason == REASON_APP_CANCEL || reason == REASON_APP_CANCEL_ALL || reason == REASON_CLICK) {
                MessageStore.removeChat(this, sbn.getKey());
            }
        } catch (Throwable t) {
            Diagnostics.error(this, t);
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
}
