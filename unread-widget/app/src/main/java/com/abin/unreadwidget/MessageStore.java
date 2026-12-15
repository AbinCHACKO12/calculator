package com.abin.unreadwidget;

import android.appwidget.AppWidgetManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Keeps the unread messages on the phone (SharedPreferences), newest first. */
public final class MessageStore {

    /** Upper bound so the list never grows without limit. */
    static final int MAX_MESSAGES = 60;

    private static final String PREFS = "unread_store";
    private static final String KEY = "messages";

    public static final class Message {
        public final String chatKey;   // one WhatsApp notification = one chat
        public final String chatTitle; // contact or group name
        public final String sender;    // who wrote it (differs from chatTitle in groups)
        public final String text;
        public final long time;

        public Message(String chatKey, String chatTitle, String sender, String text, long time) {
            this.chatKey = chatKey;
            this.chatTitle = chatTitle;
            this.sender = sender;
            this.text = text;
            this.time = time;
        }

        boolean isGroup() {
            return sender != null && !sender.isEmpty() && !sender.equals(chatTitle);
        }

        String id() {
            return chatKey + '|' + sender + '|' + text + '|' + time;
        }

        JSONObject toJson() throws JSONException {
            return new JSONObject()
                    .put("k", chatKey).put("c", chatTitle).put("s", sender)
                    .put("t", text).put("w", time);
        }

        static Message fromJson(JSONObject o) {
            return new Message(o.optString("k"), o.optString("c"), o.optString("s"),
                    o.optString("t"), o.optLong("w"));
        }
    }

    private MessageStore() {}

    public static synchronized List<Message> load(Context ctx) {
        List<Message> out = new ArrayList<>();
        String raw = prefs(ctx).getString(KEY, "[]");
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) out.add(Message.fromJson(arr.getJSONObject(i)));
        } catch (JSONException ignored) {
            // Corrupt data: start over with an empty list.
        }
        return out;
    }

    /** Replaces everything stored for one chat with what its notification shows now. */
    public static synchronized void replaceChat(Context ctx, String chatKey, List<Message> fresh) {
        List<Message> all = load(ctx);
        List<Message> kept = new ArrayList<>();
        for (Message m : all) if (!m.chatKey.equals(chatKey)) kept.add(m);
        Set<String> seen = new HashSet<>();
        for (Message m : kept) seen.add(m.id());
        for (Message m : fresh) if (seen.add(m.id())) kept.add(m);
        save(ctx, kept);
    }

    /** Adds single messages (for notifications without a message history). */
    public static synchronized void add(Context ctx, Message msg) {
        List<Message> all = load(ctx);
        for (Message m : all) if (m.id().equals(msg.id())) return;
        all.add(msg);
        save(ctx, all);
    }

    public static synchronized void removeChat(Context ctx, String chatKey) {
        List<Message> all = load(ctx);
        List<Message> kept = new ArrayList<>();
        for (Message m : all) if (!m.chatKey.equals(chatKey)) kept.add(m);
        if (kept.size() != all.size()) save(ctx, kept);
    }

    public static synchronized void clear(Context ctx) {
        save(ctx, new ArrayList<>());
    }

    public static int chatCount(List<Message> msgs) {
        Set<String> chats = new HashSet<>();
        for (Message m : msgs) chats.add(m.chatKey);
        return chats.size();
    }

    private static void save(Context ctx, List<Message> msgs) {
        Collections.sort(msgs, (a, b) -> Long.compare(b.time, a.time)); // newest first
        while (msgs.size() > MAX_MESSAGES) msgs.remove(msgs.size() - 1);
        JSONArray arr = new JSONArray();
        try {
            for (Message m : msgs) arr.put(m.toJson());
        } catch (JSONException ignored) {
            return;
        }
        prefs(ctx).edit().putString(KEY, arr.toString()).apply();
        refreshWidgets(ctx);
    }

    static void refreshWidgets(Context ctx) {
        AppWidgetManager mgr = AppWidgetManager.getInstance(ctx);
        int[] ids = mgr.getAppWidgetIds(new ComponentName(ctx, UnreadWidgetProvider.class));
        if (ids.length == 0) return;
        UnreadWidgetProvider.updateAll(ctx, mgr, ids);
    }

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
