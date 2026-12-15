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

    static boolean isWhatsApp(String pkg) {
        return "com.whatsapp".equals(pkg) || "com.whatsapp.w4b".equals(pkg);
    }

    @Override
    public void onListenerConnected() {
        // Pick up anything that is already in the notification shade.
        try {
            StatusBarNotification[] active = getActiveNotifications();
            if (active != null) for (StatusBarNotification sbn : active) onNotificationPosted(sbn);
        } catch (SecurityException ignored) {
            // Listener not fully bound yet; new notifications will still arrive.
        }
    }

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        if (!isWhatsApp(sbn.getPackageName())) return;
        Notification n = sbn.getNotification();
        if ((n.flags & Notification.FLAG_GROUP_SUMMARY) != 0) return; // "5 messages from 3 chats"
        if ((n.flags & Notification.FLAG_ONGOING_EVENT) != 0) return;  // calls, backups, web sessions
        Bundle extras = n.extras;
        if (extras == null) return;

        String chatKey = sbn.getKey();
        String title = str(extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE));
        if (title.isEmpty()) title = str(extras.getCharSequence(Notification.EXTRA_TITLE));

        Parcelable[] history = extras.getParcelableArray(Notification.EXTRA_MESSAGES);
        if (history != null && history.length > 0) {
            List<MessageStore.Message> msgs = new ArrayList<>();
            for (Parcelable p : history) {
                if (!(p instanceof Bundle)) continue;
                Bundle b = (Bundle) p;
                String text = str(b.getCharSequence("text"));
                if (text.isEmpty()) continue;
                String sender = senderOf(b);
                if (sender == null) continue; // your own reply
                long time = b.getLong("time", sbn.getPostTime());
                msgs.add(new MessageStore.Message(chatKey, title, sender, text, time));
            }
            if (!msgs.isEmpty()) MessageStore.replaceChat(this, chatKey, msgs);
            return;
        }

        // Fallback for older WhatsApp versions: plain title + text.
        if (!Notification.CATEGORY_MESSAGE.equals(n.category)) return;
        String text = str(extras.getCharSequence(Notification.EXTRA_TEXT));
        if (title.isEmpty() || text.isEmpty()) return;
        MessageStore.add(this, new MessageStore.Message(chatKey, title, title, text, sbn.getPostTime()));
    }

    @Override
    public void onNotificationRemoved(StatusBarNotification sbn, RankingMap rankingMap, int reason) {
        if (!isWhatsApp(sbn.getPackageName())) return;
        // WhatsApp clears the notification when the chat is read (here or on another device),
        // and a tap opens the chat. A plain swipe-away keeps the messages in the widget,
        // because they are still unread.
        if (reason == REASON_APP_CANCEL || reason == REASON_APP_CANCEL_ALL || reason == REASON_CLICK) {
            MessageStore.removeChat(this, sbn.getKey());
        }
    }

    /** Returns null for the phone owner's own replies, which are not unread. */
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
