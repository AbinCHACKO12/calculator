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

    /** Upper bound per app, so a busy WhatsApp day can't push out work messages. */
    static final int MAX_PER_APP = 60;

    private static final String PREFS = "unread_store";
    private static final String KEY = "messages";

    public static final class Message {
        public final Source source;    // which app it came from
        public final String chatKey;   // one notification = one chat or one email
        public final String chatTitle; // contact, group, chat or email sender
        public final String sender;    // who wrote it (differs from chatTitle in groups)
        public final String text;
        public final long time;
        /** A saved link to the exact chat (see DeepLinks), or "" if there's none. */
        public String link = "";

        public Message withLink(String l) {
            link = l == null ? "" : l;
            return this;
        }

        public Message(Source source, String chatKey, String chatTitle, String sender, String text, long time) {
            this.source = source;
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
            return source.id + '|' + sender + '|' + text + '|' + time;
        }

        JSONObject toJson() throws JSONException {
            return new JSONObject()
                    .put("a", source.id).put("k", chatKey).put("c", chatTitle).put("s", sender)
                    .put("t", text).put("w", time).put("l", link);
        }

        static Message fromJson(JSONObject o) {
            Source src = Source.forId(o.optString("a", "whatsapp"));
            return new Message(src == null ? Source.WHATSAPP : src, o.optString("k"), o.optString("c"), o.optString("s"),
                    o.optString("t"), o.optLong("w")).withLink(o.optString("l", ""));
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

    public static List<Message> only(List<Message> msgs, Source source) {
        List<Message> out = new ArrayList<>();
        for (Message m : msgs) if (m.source == source) out.add(m);
        return out;
    }

    public static int chatCount(List<Message> msgs) {
        Set<String> chats = new HashSet<>();
        for (Message m : msgs) chats.add(m.chatKey);
        return chats.size();
    }

    private static void save(Context ctx, List<Message> msgs) {
        Collections.sort(msgs, (a, b) -> Long.compare(b.time, a.time)); // newest first
        java.util.Map<Source, Integer> perApp = new java.util.EnumMap<>(Source.class);
        java.util.Iterator<Message> it = msgs.iterator();
        while (it.hasNext()) {
            Message m = it.next();
            int n = perApp.getOrDefault(m.source, 0) + 1;
            perApp.put(m.source, n);
            if (n > MAX_PER_APP) it.remove();
        }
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
