package com.abin.unreadwidget;

import android.app.Activity;
import android.app.NotificationManager;
import android.appwidget.AppWidgetManager;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.service.notification.NotificationListenerService;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;

/** Setup screen: grant notification access, add the widget, clear the list. */
public class MainActivity extends Activity {

    private TextView status;
    private Button grant;
    private TextView count;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        status = findViewById(R.id.status);
        grant = findViewById(R.id.grant);
        count = findViewById(R.id.count);

        grant.setOnClickListener(v ->
                startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)));

        findViewById(R.id.app_info).setOnClickListener(v ->
                startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.fromParts("package", getPackageName(), null))));

        Button pin = findViewById(R.id.add_widget);
        AppWidgetManager mgr = AppWidgetManager.getInstance(this);
        if (mgr.isRequestPinAppWidgetSupported()) {
            pin.setOnClickListener(v -> mgr.requestPinAppWidget(
                    new ComponentName(this, UnreadWidgetProvider.class), null, null));
        } else {
            pin.setVisibility(View.GONE);
        }

        findViewById(R.id.clear).setOnClickListener(v -> {
            MessageStore.clear(this);
            refresh();
            Toast.makeText(this, R.string.cleared, Toast.LENGTH_SHORT).show();
        });

        findViewById(R.id.scan).setOnClickListener(v -> {
            if (WhatsAppListener.rescanNow()) {
                int n = MessageStore.load(this).size();
                Toast.makeText(this, getString(R.string.scan_done, n), Toast.LENGTH_SHORT).show();
            } else {
                NotificationListenerService.requestRebind(new ComponentName(this, WhatsAppListener.class));
                Toast.makeText(this, R.string.scan_not_running, Toast.LENGTH_LONG).show();
            }
            refresh();
        });

        findViewById(R.id.copy).setOnClickListener(v -> {
            ClipboardManager cm = getSystemService(ClipboardManager.class);
            cm.setPrimaryClip(ClipData.newPlainText("Unread Glance report", reportText()));
            Toast.makeText(this, R.string.copied, Toast.LENGTH_SHORT).show();
        });
    }

    private String reportText() {
        return "Android " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + "), "
                + Build.MANUFACTURER + " " + Build.MODEL
                + "\nAccess granted: " + hasNotificationAccess(this)
                + "\nMessages in widget: " + MessageStore.load(this).size()
                + "\n" + Diagnostics.report(this);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (hasNotificationAccess(this)) {
            // Ask the system to (re)bind the listener in case it was killed.
            NotificationListenerService.requestRebind(new ComponentName(this, WhatsAppListener.class));
        }
        refresh();
        MessageStore.refreshWidgets(this);
    }

    private void refresh() {
        boolean ok = hasNotificationAccess(this);
        status.setText(ok ? R.string.status_on : R.string.status_off);
        status.setTextColor(ok ? 0xFF25D366 : 0xFFFF6B6B);
        grant.setText(ok ? R.string.grant_again : R.string.grant);
        int n = MessageStore.load(this).size();
        count.setText(getResources().getQuantityString(R.plurals.stored_count, n, n));
        ((TextView) findViewById(R.id.diag)).setText(reportText());
    }

    static boolean hasNotificationAccess(Context ctx) {
        ComponentName me = new ComponentName(ctx, WhatsAppListener.class);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            NotificationManager nm = ctx.getSystemService(NotificationManager.class);
            if (nm != null) return nm.isNotificationListenerAccessGranted(me);
        }
        String flat = Settings.Secure.getString(ctx.getContentResolver(), "enabled_notification_listeners");
        if (flat == null) return false;
        for (String s : flat.split(":")) {
            ComponentName cn = ComponentName.unflattenFromString(s);
            if (me.equals(cn)) return true;
        }
        return false;
    }
}
