package com.abin.unreadwidget;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Iterator;
import java.util.Locale;
import java.util.TimeZone;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Optional, off by default: forwards Teams and Outlook notifications to a Google Sheet
 * (an Apps Script web app) so another assistant can build reminders and a digest from them.
 *
 * <p>This path is strictly read-only: it reads notification content and POSTs it. It never
 * fires a notification action, so it can't reply to, mark, archive or delete anything.
 *
 * <p>Only Teams and Outlook are forwarded. WhatsApp and every other app are left alone.
 * Anything whose sender/title or text contains "confidential", "restricted" or "internal
 * only" is dropped and never sent. The URL and token live in the app's settings, not the repo.
 */
final class Forwarder {

    private static final String PREFS = "forwarder";
    private static final long DEDUPE_WINDOW_MS = 24L * 60 * 60 * 1000;
    private static final int MAX_QUEUE = 200;
    private static final String[] BLOCK_WORDS = {"confidential", "restricted", "internal only"};

    private static final ExecutorService IO = Executors.newSingleThreadExecutor();

    private Forwarder() {}

    // ---- Settings ---------------------------------------------------------------------

    static boolean enabled(Context c) { return prefs(c).getBoolean("enabled", false); }
    static String url(Context c) { return prefs(c).getString("url", ""); }
    static String token(Context c) { return prefs(c).getString("token", ""); }

    static boolean configured(Context c) {
        return !url(c).isEmpty() && !token(c).isEmpty();
    }

    static void save(Context c, boolean enabled, String url, String token) {
        prefs(c).edit().putBoolean("enabled", enabled)
                .putString("url", url.trim()).putString("token", token.trim()).apply();
        if (enabled) flush(c);
    }

    /** A fresh 256-bit token for the field, so the user never has to invent one. */
    static String newToken() {
        byte[] b = new byte[32];
        new java.security.SecureRandom().nextBytes(b);
        return android.util.Base64.encodeToString(b,
                android.util.Base64.URL_SAFE | android.util.Base64.NO_WRAP | android.util.Base64.NO_PADDING);
    }

    // ---- Forwarding -------------------------------------------------------------------

    /** Queues one notification for the Sheet, unless it's filtered out. Teams/Outlook only. */
    static void maybeForward(Context c, Source src, String sender, String text, String threadKey, long timeMs) {
        if (!enabled(c) || !configured(c)) return;
        if (src != Source.TEAMS && src != Source.OUTLOOK) return;
        if (text == null) text = "";
        if (sender == null) sender = "";
        if (isBlocked(sender) || isBlocked(text)) {
            Diagnostics.log(c, "forward skipped (confidential/restricted/internal): " + src.name());
            return;
        }
        String hash = sha256(src.id + "\u0000" + sender + "\u0000" + text);
        if (seenRecently(c, hash)) return;

        try {
            JSONObject row = new JSONObject()
                    .put("received_at", isoKolkata(timeMs))
                    .put("app", c.getString(src.label))
                    .put("sender", sender)
                    .put("text", text)
                    .put("thread_key", threadKey == null ? "" : threadKey)
                    .put("row_id", UUID.randomUUID().toString());
            enqueue(c, row);
            Diagnostics.log(c, "forward queued: " + src.name() + " from \"" + sender + "\"");
        } catch (JSONException e) {
            Diagnostics.error(c, e);
            return;
        }
        flush(c);
    }

    /** Queues a clearly-labelled test row and sends it, so the user can confirm the sheet works. */
    static void sendTest(Context c) {
        if (!configured(c)) return;
        try {
            enqueue(c, new JSONObject()
                    .put("received_at", isoKolkata(System.currentTimeMillis()))
                    .put("app", "Unread Glance")
                    .put("sender", "Test")
                    .put("text", "Test row from Unread Glance setup")
                    .put("thread_key", "")
                    .put("row_id", UUID.randomUUID().toString()));
        } catch (JSONException e) {
            Diagnostics.error(c, e);
            return;
        }
        flush(c);
    }

    /** Sends everything waiting in the queue. Stops at the first failure (offline), keeping the rest. */
    static void flush(Context c) {
        final Context app = c.getApplicationContext();
        IO.execute(() -> {
            String url = url(app), token = token(app);
            if (url.isEmpty() || token.isEmpty()) return;
            JSONArray queue = loadQueue(app);
            boolean changed = false;
            try {
                while (queue.length() > 0) {
                    JSONObject row = queue.getJSONObject(0);
                    if (!post(url, token, row)) break; // offline or rejected: try again later
                    queue.remove(0);
                    changed = true;
                }
            } catch (JSONException e) {
                Diagnostics.error(app, e);
            }
            if (changed) saveQueue(app, queue);
        });
    }

    /** POSTs one row. Returns true only on a final HTTP 200, so a rejected or offline row stays queued. */
    private static boolean post(String url, String token, JSONObject row) {
        try {
            JSONObject body = new JSONObject(row.toString()).put("token", token);
            byte[] out = body.toString().getBytes(StandardCharsets.UTF_8);

            // The initial POST runs the script and returns a 302 to googleusercontent.com with the
            // response. HttpURLConnection won't auto-follow a redirect after POST, so we do it by
            // hand: POST once, then GET the Location (at most twice) and check for 200.
            HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(20000);
            conn.setInstanceFollowRedirects(false);
            conn.setDoOutput(true);
            conn.setRequestMethod("POST");
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            try (OutputStream os = conn.getOutputStream()) {
                os.write(out);
            }
            int code = conn.getResponseCode();
            String location = conn.getHeaderField("Location");
            conn.disconnect();

            int hops = 0;
            while ((code == 301 || code == 302 || code == 303 || code == 307) && location != null && hops++ < 3) {
                HttpURLConnection g = (HttpURLConnection) new URL(location).openConnection();
                g.setConnectTimeout(15000);
                g.setReadTimeout(20000);
                g.setInstanceFollowRedirects(false);
                g.setRequestMethod("GET");
                code = g.getResponseCode();
                location = g.getHeaderField("Location");
                g.disconnect();
            }
            return code == 200;
        } catch (Exception e) {
            return false; // network error: keep the row and retry
        }
    }

    // ---- Dedupe and queue -------------------------------------------------------------

    private static boolean seenRecently(Context c, String hash) {
        SharedPreferences p = prefs(c);
        long now = System.currentTimeMillis();
        JSONObject seen;
        try {
            seen = new JSONObject(p.getString("seen", "{}"));
        } catch (JSONException e) {
            seen = new JSONObject();
        }
        boolean recent = seen.has(hash) && now - seen.optLong(hash) < DEDUPE_WINDOW_MS;
        // Record it and prune anything older than the window in the same pass.
        try {
            JSONObject fresh = new JSONObject();
            Iterator<String> it = seen.keys();
            while (it.hasNext()) {
                String k = it.next();
                if (now - seen.optLong(k) < DEDUPE_WINDOW_MS) fresh.put(k, seen.optLong(k));
            }
            fresh.put(hash, now);
            p.edit().putString("seen", fresh.toString()).apply();
        } catch (JSONException ignored) {
            // leave the seen map as it was
        }
        return recent;
    }

    private static synchronized void enqueue(Context c, JSONObject row) {
        JSONArray q = loadQueue(c);
        q.put(row);
        while (q.length() > MAX_QUEUE) q.remove(0); // drop the oldest if we've been offline a long time
        saveQueue(c, q);
    }

    private static JSONArray loadQueue(Context c) {
        try {
            return new JSONArray(prefs(c).getString("queue", "[]"));
        } catch (JSONException e) {
            return new JSONArray();
        }
    }

    private static void saveQueue(Context c, JSONArray q) {
        prefs(c).edit().putString("queue", q.toString()).apply();
    }

    static int queued(Context c) {
        return loadQueue(c).length();
    }

    // ---- Helpers ----------------------------------------------------------------------

    private static boolean isBlocked(String s) {
        String lower = s.toLowerCase(Locale.ROOT);
        for (String w : BLOCK_WORDS) if (lower.contains(w)) return true;
        return false;
    }

    private static String isoKolkata(long ms) {
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", Locale.US);
        f.setTimeZone(TimeZone.getTimeZone("Asia/Kolkata"));
        return f.format(new Date(ms));
    }

    private static String sha256(String s) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(d.length * 2);
            for (byte b : d) sb.append(Character.forDigit((b >> 4) & 0xF, 16)).append(Character.forDigit(b & 0xF, 16));
            return sb.toString();
        } catch (Exception e) {
            return Integer.toHexString(s.hashCode());
        }
    }

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
