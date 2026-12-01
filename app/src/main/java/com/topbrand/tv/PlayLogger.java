package com.topbrand.tv;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Proof-of-play: remembers what was shown and when, survives restarts,
 * and is sent to the console in batches.
 */
public final class PlayLogger {
    private static final int MAX_QUEUED = 3000;

    private final Prefs prefs;
    private JSONArray queue;

    public PlayLogger(Prefs prefs) {
        this.prefs = prefs;
        JSONArray restored;
        try {
            String saved = prefs.pendingPlays();
            restored = saved == null ? new JSONArray() : new JSONArray(saved);
        } catch (JSONException e) {
            restored = new JSONArray();
        }
        queue = restored;
    }

    public synchronized void add(int mediaId, String name, long startedAtMillis, long durationMillis) {
        if (durationMillis < 1000) return;
        try {
            JSONObject p = new JSONObject();
            p.put("media_id", mediaId);
            p.put("name", name);
            p.put("played_at", startedAtMillis / 1000L);
            p.put("duration", Math.round(durationMillis / 1000.0));
            queue.put(p);
        } catch (JSONException ignored) {
            return;
        }
        if (queue.length() > MAX_QUEUED) {
            JSONArray trimmed = new JSONArray();
            for (int i = queue.length() - MAX_QUEUED; i < queue.length(); i++) {
                trimmed.put(queue.opt(i));
            }
            queue = trimmed;
        }
        prefs.setPendingPlays(queue.toString());
    }

    /** Takes up to 500 entries off the queue. Call {@link #restore} if sending fails. */
    public synchronized JSONArray drain() {
        JSONArray batch = new JSONArray();
        JSONArray rest = new JSONArray();
        for (int i = 0; i < queue.length(); i++) {
            if (i < 500) batch.put(queue.opt(i));
            else rest.put(queue.opt(i));
        }
        queue = rest;
        prefs.setPendingPlays(queue.toString());
        return batch;
    }

    public synchronized void restore(JSONArray batch) {
        JSONArray merged = new JSONArray();
        for (int i = 0; i < batch.length(); i++) merged.put(batch.opt(i));
        for (int i = 0; i < queue.length(); i++) merged.put(queue.opt(i));
        queue = merged;
        prefs.setPendingPlays(queue.toString());
    }

    public synchronized void clear() {
        queue = new JSONArray();
        prefs.setPendingPlays(null);
    }
}
