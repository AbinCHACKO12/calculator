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
import android.os.PowerManager;
import android.provider.Settings;
import android.service.notification.NotificationListenerService;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioGroup;
import android.widget.Switch;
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

        setupWorkHours();

        findViewById(R.id.battery).setOnClickListener(v -> openBatterySettings());
        findViewById(R.id.autostart).setOnClickListener(v -> openAutostart());

        Switch stay = findViewById(R.id.stay_running);
        stay.setChecked(StayRunning.enabled(this));
        stay.setOnCheckedChangeListener((b, on) -> StayRunning.setEnabled(this, on));

        setupForwarding();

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

    // ---- Forwarding ---------------------------------------------------------------

    private void setupForwarding() {
        EditText url = findViewById(R.id.fwd_url);
        EditText token = findViewById(R.id.fwd_token);
        Switch enabled = findViewById(R.id.fwd_enabled);
        url.setText(Forwarder.url(this));
        token.setText(Forwarder.token(this));
        enabled.setChecked(Forwarder.enabled(this));

        enabled.setOnCheckedChangeListener((b, on) -> saveForwarding());
        findViewById(R.id.fwd_gen).setOnClickListener(v -> token.setText(Forwarder.newToken()));
        findViewById(R.id.fwd_save).setOnClickListener(v -> {
            saveForwarding();
            Toast.makeText(this, R.string.fwd_saved, Toast.LENGTH_SHORT).show();
        });
        findViewById(R.id.fwd_test).setOnClickListener(v -> {
            saveForwarding();
            if (!Forwarder.configured(this)) {
                Toast.makeText(this, R.string.fwd_need_url, Toast.LENGTH_LONG).show();
                return;
            }
            Forwarder.sendTest(this);
            Toast.makeText(this, R.string.fwd_test_sent, Toast.LENGTH_LONG).show();
            findViewById(R.id.fwd_status).postDelayed(this::renderForwarding, 1500);
        });
        renderForwarding();
    }

    private void saveForwarding() {
        String url = ((EditText) findViewById(R.id.fwd_url)).getText().toString();
        String token = ((EditText) findViewById(R.id.fwd_token)).getText().toString();
        boolean on = ((Switch) findViewById(R.id.fwd_enabled)).isChecked();
        Forwarder.save(this, on, url, token);
        renderForwarding();
    }

    private void renderForwarding() {
        boolean on = Forwarder.enabled(this);
        findViewById(R.id.fwd_settings).setAlpha(on ? 1f : 0.55f);
        TextView status = findViewById(R.id.fwd_status);
        if (!Forwarder.configured(this)) {
            status.setText("Not set up yet.");
        } else {
            status.setText("Ready. Waiting to send: " + Forwarder.queued(this));
        }
    }

    // ---- Work hours ---------------------------------------------------------------

    private int workStart, workEnd, workDays;
    private final TextView[] dayViews = new TextView[7];

    private void setupWorkHours() {
        workStart = WorkHours.start(this);
        workEnd = WorkHours.end(this);
        workDays = WorkHours.days(this);

        Switch enabled = findViewById(R.id.work_enabled);
        enabled.setChecked(WorkHours.enabled(this));
        enabled.setOnCheckedChangeListener((b, on) -> saveWorkHours());

        RadioGroup tab = findViewById(R.id.work_tab);
        tab.check(WorkHours.workTab(this) == Source.OUTLOOK ? R.id.work_tab_outlook : R.id.work_tab_teams);
        tab.setOnCheckedChangeListener((g, id) -> saveWorkHours());

        findViewById(R.id.work_start).setOnClickListener(v -> pickTime(true));
        findViewById(R.id.work_end).setOnClickListener(v -> pickTime(false));

        // Monday-first day chips, labelled in the phone's language.
        LinearLayout row = findViewById(R.id.work_days);
        java.text.DateFormatSymbols sym = java.text.DateFormatSymbols.getInstance();
        String[] narrow = sym.getShortWeekdays(); // index 1 = Sunday … 7 = Saturday
        int[] calendarDay = {2, 3, 4, 5, 6, 7, 1};
        int size = (int) (36 * getResources().getDisplayMetrics().density);
        for (int i = 0; i < 7; i++) {
            TextView d = new TextView(this);
            String label = narrow[calendarDay[i]];
            d.setText(label.isEmpty() ? "?" : label.substring(0, 1).toUpperCase(java.util.Locale.getDefault()));
            d.setGravity(android.view.Gravity.CENTER);
            d.setTextSize(14);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, size, 1f);
            lp.setMargins(3, 0, 3, 0);
            d.setLayoutParams(lp);
            final int bit = 1 << i;
            d.setOnClickListener(v -> {
                int next = workDays ^ bit;
                if (next == 0) {
                    Toast.makeText(this, R.string.work_no_days, Toast.LENGTH_SHORT).show();
                    return;
                }
                workDays = next;
                saveWorkHours();
            });
            dayViews[i] = d;
            row.addView(d);
        }
        renderWorkHours();
    }

    private void pickTime(boolean start) {
        int value = start ? workStart : workEnd;
        new android.app.TimePickerDialog(this, (view, h, m) -> {
            if (start) workStart = h * 60 + m; else workEnd = h * 60 + m;
            saveWorkHours();
        }, value / 60, value % 60, android.text.format.DateFormat.is24HourFormat(this)).show();
    }

    private void saveWorkHours() {
        boolean on = ((Switch) findViewById(R.id.work_enabled)).isChecked();
        Source tab = ((RadioGroup) findViewById(R.id.work_tab)).getCheckedRadioButtonId() == R.id.work_tab_outlook
                ? Source.OUTLOOK : Source.TEAMS;
        WorkHours.save(this, on, workStart, workEnd, workDays, tab);
        renderWorkHours();
    }

    private void renderWorkHours() {
        boolean on = WorkHours.enabled(this);
        findViewById(R.id.work_settings).setAlpha(on ? 1f : 0.45f);
        ((Button) findViewById(R.id.work_start)).setText(getString(R.string.work_start, WorkHours.formatTime(this, workStart)));
        ((Button) findViewById(R.id.work_end)).setText(getString(R.string.work_end, WorkHours.formatTime(this, workEnd)));
        for (int i = 0; i < 7; i++) {
            boolean dayOn = (workDays & (1 << i)) != 0;
            dayViews[i].setBackgroundResource(dayOn ? R.drawable.day_on : R.drawable.day_off);
            dayViews[i].setTextColor(dayOn ? 0xFFFFFFFF : getColor(R.color.text_secondary));
        }
        TextView now = findViewById(R.id.work_now);
        Source current = WorkHours.currentTab(this);
        if (current == null) {
            now.setText("");
        } else if (current == Source.WHATSAPP) {
            now.setText(R.string.work_now_off);
        } else {
            now.setText(getString(R.string.work_now_work, getString(current.label)));
        }
    }

    private void openBatterySettings() {
        PowerManager pm = getSystemService(PowerManager.class);
        if (!pm.isIgnoringBatteryOptimizations(getPackageName())) {
            try {
                startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                        Uri.parse("package:" + getPackageName())));
                return;
            } catch (Exception ignored) {
                // fall through to App info
            }
        }
        openAppInfo();
    }

    /** Xiaomi keeps Autostart in its Security app; other phones get App info. */
    private void openAutostart() {
        Intent[] tries = {
                new Intent().setComponent(new ComponentName("com.miui.securitycenter",
                        "com.miui.permcenter.autostart.AutoStartManagementActivity")),
                new Intent("miui.intent.action.OP_AUTO_START").addCategory(Intent.CATEGORY_DEFAULT),
                new Intent().setComponent(new ComponentName("com.coloros.safecenter",
                        "com.coloros.safecenter.permission.startup.StartupAppListActivity")),
                new Intent().setComponent(new ComponentName("com.vivo.permissionmanager",
                        "com.vivo.permissionmanager.activity.BgStartUpManagerActivity")),
        };
        for (Intent i : tries) {
            try {
                startActivity(i);
                Toast.makeText(this, R.string.autostart_hint, Toast.LENGTH_LONG).show();
                return;
            } catch (Exception ignored) {
                // try the next one
            }
        }
        openAppInfo();
    }

    private void openAppInfo() {
        startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", getPackageName(), null)));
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
        // Restart the listener if the phone stopped it, and keep checking in the background.
        KeepAlive.ensureListening(this);
        KeepAlive.schedule(this);
        StayRunning.start(this);
        refresh();
        MessageStore.refreshWidgets(this);
    }

    private void refresh() {
        boolean ok = hasNotificationAccess(this);
        status.setText(ok ? R.string.status_on : R.string.status_off);
        status.setTextColor(ok ? 0xFF25D366 : 0xFFFF6B6B);
        grant.setText(ok ? R.string.grant_again : R.string.grant);
        boolean unlimited = getSystemService(PowerManager.class).isIgnoringBatteryOptimizations(getPackageName());
        TextView battery = findViewById(R.id.battery_status);
        battery.setText(unlimited ? R.string.battery_on : R.string.battery_off);
        battery.setTextColor(unlimited ? 0xFF25D366 : 0xFFFF6B6B);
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
