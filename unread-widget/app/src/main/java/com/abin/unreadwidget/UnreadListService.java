package com.abin.unreadwidget;

import android.appwidget.AppWidgetManager;
import android.content.Context;
import android.content.Intent;
import android.text.format.DateFormat;
import android.text.format.DateUtils;
import android.view.View;
import android.widget.RemoteViews;
import android.widget.RemoteViewsService;

import java.util.ArrayList;
import java.util.List;

/** Supplies the rows of the widget's scrollable message list. */
public class UnreadListService extends RemoteViewsService {

    @Override
    public RemoteViewsFactory onGetViewFactory(Intent intent) {
        int widgetId = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID);
        return new Factory(getApplicationContext(), widgetId);
    }

    /** Soft avatar colours; each contact always gets the same one. */
    private static final int[] AVATAR_COLORS = {
            0xFF25D366, 0xFF34B7F1, 0xFF7C5CFF, 0xFFFF8A65,
            0xFFEC407A, 0xFF26A69A, 0xFFFFB300, 0xFF5C6BC0,
    };

    static final class Factory implements RemoteViewsFactory {
        private final Context ctx;
        private final int widgetId;
        private List<MessageStore.Message> items = new ArrayList<>();

        Factory(Context ctx, int widgetId) { this.ctx = ctx; this.widgetId = widgetId; }

        @Override public void onCreate() {}
        @Override public void onDataSetChanged() {
            List<MessageStore.Message> all = MessageStore.load(ctx);
            items = MessageStore.only(all, UnreadWidgetProvider.selected(ctx, widgetId, all));
        }
        @Override public void onDestroy() { items.clear(); }
        @Override public int getCount() { return items.size(); }
        @Override public RemoteViews getLoadingView() { return null; }
        @Override public int getViewTypeCount() { return 1; }
        @Override public long getItemId(int position) {
            return position < items.size() ? items.get(position).id().hashCode() : position;
        }
        @Override public boolean hasStableIds() { return true; }

        @Override
        public RemoteViews getViewAt(int position) {
            RemoteViews row = new RemoteViews(ctx.getPackageName(), R.layout.widget_row);
            if (position >= items.size()) return row;
            MessageStore.Message m = items.get(position);

            row.setTextViewText(R.id.name, m.chatTitle);
            row.setTextViewText(R.id.time, formatTime(m.time));
            row.setTextColor(R.id.time, m.source.color);
            if (m.isGroup()) {
                row.setTextViewText(R.id.message, m.sender + ": " + m.text);
            } else {
                row.setTextViewText(R.id.message, m.text);
            }

            String initial = initialOf(m.chatTitle);
            row.setTextViewText(R.id.avatar_text, initial);
            int color = AVATAR_COLORS[Math.abs(m.chatTitle.hashCode() % AVATAR_COLORS.length)];
            row.setInt(R.id.avatar_bg, "setColorFilter", color);

            row.setViewVisibility(R.id.divider,
                    position == items.size() - 1 ? View.GONE : View.VISIBLE);
            row.setOnClickFillInIntent(R.id.row, ActionActivity.fillIn(m, ActionActivity.ACTION_OPEN));
            // ✓ shows only when the app's notification has a "Mark as read" button.
            boolean canRead = NotificationActions.canMarkRead(m.chatKey);
            row.setViewVisibility(R.id.mark_read, canRead ? View.VISIBLE : View.GONE);
            if (canRead) {
                row.setOnClickFillInIntent(R.id.mark_read, ActionActivity.fillIn(m, ActionActivity.ACTION_READ));
            }
            return row;
        }

        private String formatTime(long t) {
            if (DateUtils.isToday(t)) return DateFormat.getTimeFormat(ctx).format(t);
            if (DateUtils.isToday(t + DateUtils.DAY_IN_MILLIS)) return ctx.getString(R.string.yesterday);
            return DateUtils.formatDateTime(ctx, t,
                    DateUtils.FORMAT_SHOW_DATE | DateUtils.FORMAT_ABBREV_MONTH | DateUtils.FORMAT_NO_YEAR);
        }

        private static String initialOf(String name) {
            if (name == null) return "?";
            for (int i = 0; i < name.length(); ) {
                int cp = name.codePointAt(i);
                if (Character.isLetterOrDigit(cp)) return new String(Character.toChars(Character.toUpperCase(cp)));
                i += Character.charCount(cp);
            }
            return "#";
        }
    }
}
