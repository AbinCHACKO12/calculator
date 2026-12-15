package com.abin.unreadwidget;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.view.View;
import android.widget.RemoteViews;

import java.util.List;

/** The home-screen widget: a header with the unread count above a scrollable list. */
public class UnreadWidgetProvider extends AppWidgetProvider {

    @Override
    public void onUpdate(Context ctx, AppWidgetManager mgr, int[] ids) {
        updateAll(ctx, mgr, ids);
    }

    static void updateAll(Context ctx, AppWidgetManager mgr, int[] ids) {
        List<MessageStore.Message> msgs = MessageStore.load(ctx);
        int count = msgs.size();
        int chats = MessageStore.chatCount(msgs);
        boolean access = MainActivity.hasNotificationAccess(ctx);

        for (int id : ids) {
            RemoteViews rv = new RemoteViews(ctx.getPackageName(), R.layout.widget_unread);

            // Header
            rv.setTextViewText(R.id.badge, count > 99 ? "99+" : String.valueOf(count));
            rv.setViewVisibility(R.id.badge, count > 0 ? View.VISIBLE : View.GONE);
            String sub;
            if (!access) sub = ctx.getString(R.string.widget_needs_access);
            else if (count == 0) sub = ctx.getString(R.string.widget_all_caught_up);
            else sub = ctx.getResources().getQuantityString(R.plurals.widget_summary_chats, chats, chats);
            rv.setTextViewText(R.id.subtitle, sub);

            // Header tap opens WhatsApp; the settings icon opens this app.
            rv.setOnClickPendingIntent(R.id.header, openWhatsApp(ctx, 0));
            rv.setOnClickPendingIntent(R.id.settings,
                    PendingIntent.getActivity(ctx, 1, new Intent(ctx, MainActivity.class),
                            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));

            // Scrollable list, fed by UnreadListService.
            Intent svc = new Intent(ctx, UnreadListService.class);
            svc.putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id);
            svc.setData(Uri.parse(svc.toUri(Intent.URI_INTENT_SCHEME)));
            rv.setRemoteAdapter(R.id.list, svc);
            rv.setEmptyView(R.id.list, R.id.empty);
            rv.setTextViewText(R.id.empty, access
                    ? ctx.getString(R.string.widget_empty)
                    : ctx.getString(R.string.widget_empty_no_access));
            rv.setOnClickPendingIntent(R.id.empty, access ? openWhatsApp(ctx, 2)
                    : PendingIntent.getActivity(ctx, 3, new Intent(ctx, MainActivity.class),
                            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));

            // Tapping a message opens WhatsApp. Must be mutable so rows can fill in extras.
            Intent template = whatsAppIntent(ctx);
            rv.setPendingIntentTemplate(R.id.list, PendingIntent.getActivity(ctx, 4, template,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_MUTABLE));

            mgr.updateAppWidget(id, rv);
        }
        mgr.notifyAppWidgetViewDataChanged(ids, R.id.list);
    }

    private static PendingIntent openWhatsApp(Context ctx, int requestCode) {
        return PendingIntent.getActivity(ctx, requestCode, whatsAppIntent(ctx),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    static Intent whatsAppIntent(Context ctx) {
        Intent i = ctx.getPackageManager().getLaunchIntentForPackage("com.whatsapp");
        if (i == null) i = ctx.getPackageManager().getLaunchIntentForPackage("com.whatsapp.w4b");
        if (i == null) i = new Intent(ctx, MainActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return i;
    }
}
