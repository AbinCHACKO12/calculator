package com.abin.unreadwidget;

import android.app.Notification;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.service.notification.StatusBarNotification;

/**
 * Links that open one exact chat and, unlike a notification's own tap action, can be saved,
 * so they still work after the app was restarted or updated or the notification is gone.
 *
 * <ul>
 *   <li>WhatsApp one-to-one chats: the contact's number, taken from the chat ID that WhatsApp
 *       gives the notification (for example 919876543210@s.whatsapp.net), opened with
 *       WhatsApp's own whatsapp://send?phone= link. Groups have no such link.</li>
 *   <li>Teams: the chat's thread ID (19:…), opened with a teams.microsoft.com chat link,
 *       which the Teams app handles.</li>
 *   <li>Outlook: its notifications carry no email ID, so there's no link.</li>
 * </ul>
 */
final class DeepLinks {

    private DeepLinks() {}

    /** A saved link for this notification's chat, or null if there's none. */
    @SuppressWarnings("deprecation")
    static String forNotification(Source src, StatusBarNotification sbn) {
        Notification n = sbn.getNotification();
        Bundle x = n.extras;
        switch (src) {
            case WHATSAPP: {
                String jid = firstWith("@s.whatsapp.net", n.getShortcutId(), sbn.getTag());
                if (jid == null) return null;
                String digits = jid.substring(0, jid.indexOf('@')).replaceAll("[^0-9]", "");
                return digits.length() >= 6 ? "whatsapp://send?phone=" + digits : null;
            }
            case TEAMS: {
                String thread = x == null ? null : str(x.get("sourceThreadId"));
                if (!isThread(thread)) thread = n.getShortcutId();
                if (!isThread(thread)) thread = sbn.getTag();
                if (!isThread(thread)) return null;
                String msgId = x == null ? null : str(x.get("messageId"));
                String context = Uri.encode("{\"contextType\":\"chat\"}");
                if (msgId != null && msgId.matches("\\d+")) {
                    return "https://teams.microsoft.com/l/message/" + Uri.encode(thread) + "/" + msgId
                            + "?context=" + context;
                }
                return "https://teams.microsoft.com/l/chat/" + Uri.encode(thread) + "/conversations?context=" + context;
            }
            default:
                return null;
        }
    }

    /** Opens a saved link in its app. Returns false if no app took it. */
    static boolean open(Context ctx, Source src, String link) {
        if (link == null) return false;
        for (String pkg : src.packages) {
            try {
                Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(link))
                        .setPackage(pkg)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                ctx.startActivity(i);
                return true;
            } catch (Exception ignored) {
                // that app (e.g. WhatsApp Business) isn't installed: try the next
            }
        }
        return false;
    }

    private static boolean isThread(String s) {
        return s != null && s.startsWith("19:");
    }

    private static String firstWith(String part, String... candidates) {
        for (String c : candidates) if (c != null && c.contains(part)) return c;
        return null;
    }

    private static String str(Object o) {
        return o == null ? null : o.toString();
    }
}
