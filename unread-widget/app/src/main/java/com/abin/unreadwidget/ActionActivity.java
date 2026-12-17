package com.abin.unreadwidget;

import android.app.Activity;
import android.app.ActivityOptions;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.widget.Toast;

/**
 * Invisible screen that runs a widget tap: open the exact chat or email, or mark it read.
 * It has to be an activity because Android only lets an app open another app's screen
 * while the user is interacting with it.
 */
public class ActionActivity extends Activity {

    static final String EXTRA_KEY = "chat_key";
    static final String EXTRA_SOURCE = "source";
    static final String EXTRA_ACTION = "action";
    static final String EXTRA_LINK = "link";
    static final String ACTION_OPEN = "open";
    static final String ACTION_READ = "read";

    /** The extras a widget row fills in; the widget's template points at this activity. */
    static Intent fillIn(MessageStore.Message m, String action) {
        return new Intent()
                .putExtra(EXTRA_KEY, m.chatKey)
                .putExtra(EXTRA_SOURCE, m.source.id)
                .putExtra(EXTRA_ACTION, action)
                .putExtra(EXTRA_LINK, m.link);
    }

    private boolean handled;

    @Override
    protected void onResume() {
        super.onResume();
        // Run once this (invisible) screen is in front: Android 14+ only lets an app open
        // another app's screen from the foreground.
        if (handled) return;
        handled = true;
        try {
            handle(getIntent());
        } catch (Throwable t) {
            Diagnostics.error(this, t);
        }
        finish();
        overridePendingTransition(0, 0);
    }

    private void handle(Intent intent) {
        String key = intent.getStringExtra(EXTRA_KEY);
        Source src = Source.forId(intent.getStringExtra(EXTRA_SOURCE));
        if (src == null) src = Source.WHATSAPP;
        NotificationActions.Entry e = key == null ? null : NotificationActions.get(key);

        if (ACTION_READ.equals(intent.getStringExtra(EXTRA_ACTION))) {
            if (e != null && e.markRead != null && send(this, e.markRead, false)) {
                MessageStore.removeChat(this, key);
                NotificationActions.forget(key);
                Toast.makeText(this, R.string.marked_read, Toast.LENGTH_SHORT).show();
            } else {
                Toast.makeText(this, R.string.cant_mark_read, Toast.LENGTH_LONG).show();
            }
            return;
        }

        // Open: the notification's own tap action goes straight to that chat or email.
        if (e != null && e.open != null && send(this, e.open, true)) return;
        // Next best: the saved link to the chat (WhatsApp one-to-one chats, Teams).
        String link = intent.getStringExtra(EXTRA_LINK);
        if (link != null && !link.isEmpty() && DeepLinks.open(this, src, link)) return;
        startActivity(src.launchIntent(this));
        Toast.makeText(this, getString(R.string.opened_app_only, getString(src.label)), Toast.LENGTH_LONG).show();
    }

    /** Fires another app's action. Returns false if that app has since withdrawn it. */
    static boolean send(Context ctx, PendingIntent pi, boolean opensScreen) {
        try {
            Bundle options = null;
            if (opensScreen && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                // Android 14+: let the other app's chat open on top, as tapping its notification would.
                ActivityOptions o = ActivityOptions.makeBasic();
                o.setPendingIntentBackgroundActivityStartMode(
                        ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED);
                options = o.toBundle();
            }
            pi.send(ctx, 0, null, null, null, null, options);
            return true;
        } catch (PendingIntent.CanceledException ex) {
            return false;
        }
    }
}
