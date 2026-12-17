package com.abin.unreadwidget;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.view.View;
import android.widget.RemoteViews;

import java.util.List;

/**
 * The home-screen widget: tabs for Teams, Outlook and WhatsApp above a scrollable list.
 * Android widgets can't take sideways swipes, so a tap on a tab switches app.
 */
public class UnreadWidgetProvider extends AppWidgetProvider {

    private static final String ACTION_SELECT = "com.abin.unreadwidget.SELECT_TAB";
    private static final String EXTRA_SOURCE = "source";
    private static final String PREFS = "widget_tabs";

    @Override
    public void onUpdate(Context ctx, AppWidgetManager mgr, int[] ids) {
        KeepAlive.schedule(ctx);
        KeepAlive.ensureListening(ctx);
        WorkHours.apply(ctx);
        updateAll(ctx, mgr, ids);
    }

    /** Switches every widget to one tab (used by work-hours mode). */
    static void selectForAll(Context ctx, Source src) {
        if (src == null) return;
        AppWidgetManager mgr = AppWidgetManager.getInstance(ctx);
        int[] ids = mgr.getAppWidgetIds(new ComponentName(ctx, UnreadWidgetProvider.class));
        SharedPreferences.Editor e = prefs(ctx).edit();
        for (int id : ids) e.putString(String.valueOf(id), src.id);
        e.apply();
        if (ids.length > 0) updateAll(ctx, mgr, ids);
    }

    @Override
    public void onReceive(Context ctx, Intent intent) {
        if (ACTION_SELECT.equals(intent.getAction())) {
            int id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID);
            Source src = Source.forId(intent.getStringExtra(EXTRA_SOURCE));
            if (id != AppWidgetManager.INVALID_APPWIDGET_ID && src != null) {
                prefs(ctx).edit().putString(String.valueOf(id), src.id).apply();
                KeepAlive.ensureListening(ctx); // also picks up anything missed while stopped
                StayRunning.start(ctx);
                updateAll(ctx, AppWidgetManager.getInstance(ctx), new int[] {id});
            }
            return;
        }
        super.onReceive(ctx, intent);
    }

    @Override
    public void onDeleted(Context ctx, int[] ids) {
        SharedPreferences.Editor e = prefs(ctx).edit();
        for (int id : ids) e.remove(String.valueOf(id));
        e.apply();
    }

    /** The tab a widget shows. New widgets open on the first work app with something unread. */
    static Source selected(Context ctx, int widgetId, List<MessageStore.Message> all) {
        Source s = Source.forId(prefs(ctx).getString(String.valueOf(widgetId), ""));
        if (s != null) return s;
        s = WorkHours.currentTab(ctx); // work-hours mode decides, if it's on
        if (s != null) {
            prefs(ctx).edit().putString(String.valueOf(widgetId), s.id).apply();
            return s;
        }
        s = Source.values()[0];
        for (Source c : Source.values()) {
            if (!MessageStore.only(all, c).isEmpty()) { s = c; break; }
        }
        prefs(ctx).edit().putString(String.valueOf(widgetId), s.id).apply(); // don't jump around later
        return s;
    }

    static void updateAll(Context ctx, AppWidgetManager mgr, int[] ids) {
        List<MessageStore.Message> all = MessageStore.load(ctx);
        boolean access = MainActivity.hasNotificationAccess(ctx);

        for (int id : ids) {
            Source sel = selected(ctx, id, all);
            List<MessageStore.Message> msgs = MessageStore.only(all, sel);
            RemoteViews rv = new RemoteViews(ctx.getPackageName(), R.layout.widget_unread);

            // Tabs
            for (Source s : Source.values()) {
                int[] v = tabViews(s);
                int count = MessageStore.only(all, s).size();
                boolean on = s == sel;
                rv.setInt(v[0], "setBackgroundResource", on ? s.selectedBg : R.drawable.tab_unselected);
                rv.setTextColor(v[1], on ? 0xFFFFFFFF : ctx.getColor(R.color.text_secondary));
                rv.setTextViewText(v[2], count > 99 ? "99+" : String.valueOf(count));
                rv.setViewVisibility(v[2], count > 0 ? View.VISIBLE : View.GONE);
                rv.setInt(v[2], "setBackgroundResource", on ? R.drawable.count_bg_selected : R.drawable.count_bg);
                // Tapping the open tab opens the app; tapping another switches to it.
                PendingIntent click = on
                        ? PendingIntent.getActivity(ctx, id * 10 + s.ordinal(), s.launchIntent(ctx),
                                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE)
                        : PendingIntent.getBroadcast(ctx, id * 10 + s.ordinal(), selectIntent(ctx, id, s),
                                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
                rv.setOnClickPendingIntent(v[0], click);
            }

            // Line under the tabs
            String sub;
            if (!access) {
                sub = ctx.getString(R.string.widget_needs_access);
            } else if (msgs.isEmpty()) {
                sub = ctx.getString(R.string.widget_all_caught_up);
            } else {
                int chats = MessageStore.chatCount(msgs);
                int plural = sel == Source.OUTLOOK ? R.plurals.summary_emails : R.plurals.summary_chats;
                sub = ctx.getResources().getQuantityString(plural, msgs.size(), msgs.size(), chats);
            }
            rv.setTextViewText(R.id.subtitle, sub);
            rv.setOnClickPendingIntent(R.id.settings,
                    PendingIntent.getActivity(ctx, 1, new Intent(ctx, MainActivity.class),
                            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));

            // Scrollable list, fed by UnreadListService for this widget's tab.
            Intent svc = new Intent(ctx, UnreadListService.class);
            svc.putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id);
            svc.setData(Uri.parse(svc.toUri(Intent.URI_INTENT_SCHEME)));
            rv.setRemoteAdapter(R.id.list, svc);
            rv.setEmptyView(R.id.list, R.id.empty);
            rv.setTextViewText(R.id.empty, access
                    ? ctx.getString(sel.emptyText)
                    : ctx.getString(R.string.widget_empty_no_access));
            rv.setOnClickPendingIntent(R.id.empty, PendingIntent.getActivity(ctx, id * 10 + 7,
                    access ? sel.launchIntent(ctx) : new Intent(ctx, MainActivity.class),
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));

            // Tapping a row opens that exact chat or email, and its ✓ marks it read; both go
            // through ActionActivity. Mutable so each row can fill in which item it is.
            Intent action = new Intent(ctx, ActionActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION);
            rv.setPendingIntentTemplate(R.id.list, PendingIntent.getActivity(ctx, id * 10 + 8,
                    action, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_MUTABLE));

            mgr.updateAppWidget(id, rv);
        }
        mgr.notifyAppWidgetViewDataChanged(ids, R.id.list);
    }

    private static int[] tabViews(Source s) {
        switch (s) {
            case TEAMS: return new int[] {R.id.tab_teams, R.id.tab_teams_label, R.id.tab_teams_count};
            case OUTLOOK: return new int[] {R.id.tab_outlook, R.id.tab_outlook_label, R.id.tab_outlook_count};
            default: return new int[] {R.id.tab_whatsapp, R.id.tab_whatsapp_label, R.id.tab_whatsapp_count};
        }
    }

    private static Intent selectIntent(Context ctx, int widgetId, Source s) {
        Intent i = new Intent(ctx, UnreadWidgetProvider.class);
        i.setAction(ACTION_SELECT);
        i.setComponent(new ComponentName(ctx, UnreadWidgetProvider.class));
        i.putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId);
        i.putExtra(EXTRA_SOURCE, s.id);
        return i;
    }

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
