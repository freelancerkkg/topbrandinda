package com.topbrand.tv;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.MediaPlayer;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.ImageView;
import android.widget.VideoView;

import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * Loops a playlist of images and videos in the main zone (and images in the side zone).
 * A new playlist is swapped in at the next item boundary, so nothing is cut off mid-play.
 */
public final class Player {

    public interface Listener {
        void onItemStarted(int mediaId);

        void onNothingToPlay();
    }

    private static final int DEFAULT_IMAGE_SECONDS = 10;
    private static final int SIDE_SECONDS = 10;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ImageView image;
    private final VideoView video;
    private final ImageView side;
    private final MediaCache cache;
    private final PlayLogger logger;
    private final Listener listener;
    private final int maxBitmapSize;

    private List<JSONObject> items = new ArrayList<>();
    private List<JSONObject> pending = null;
    private int index = -1;
    private JSONObject current = null;
    private long currentStartedAt = 0L;
    private boolean running = false;

    private List<JSONObject> sideItems = new ArrayList<>();
    private int sideIndex = -1;

    private final Runnable advance = new Runnable() {
        @Override
        public void run() {
            next();
        }
    };

    private final Runnable sideAdvance = new Runnable() {
        @Override
        public void run() {
            nextSide();
        }
    };

    public Player(ImageView image, VideoView video, ImageView side, MediaCache cache, PlayLogger logger,
                  int maxBitmapSize, Listener listener) {
        this.image = image;
        this.video = video;
        this.side = side;
        this.cache = cache;
        this.logger = logger;
        this.listener = listener;
        this.maxBitmapSize = Math.max(720, maxBitmapSize);

        video.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
            @Override
            public void onCompletion(MediaPlayer mp) {
                handler.post(advance);
            }
        });
        video.setOnErrorListener(new MediaPlayer.OnErrorListener() {
            @Override
            public boolean onError(MediaPlayer mp, int what, int extra) {
                handler.removeCallbacks(advance);
                handler.postDelayed(advance, 500);
                return true; // handled: don't show the system error dialog
            }
        });
    }

    public boolean isRunning() {
        return running;
    }

    /** Starts immediately if idle; otherwise switches at the end of the current item. */
    public void setPlaylist(List<JSONObject> newItems, List<JSONObject> newSideItems) {
        sideItems = newSideItems == null ? new ArrayList<JSONObject>() : newSideItems;
        sideIndex = -1;
        handler.removeCallbacks(sideAdvance);
        if (!sideItems.isEmpty()) {
            nextSide();
        }

        if (!running || current == null || items.isEmpty()) {
            items = newItems;
            pending = null;
            index = -1;
            running = true;
            next();
        } else {
            pending = newItems;
        }
    }

    public void stop() {
        handler.removeCallbacks(advance);
        handler.removeCallbacks(sideAdvance);
        logCurrent();
        running = false;
        current = null;
        try {
            video.stopPlayback();
        } catch (RuntimeException ignored) {
        }
        video.setVisibility(View.GONE);
        image.setImageDrawable(null);
        image.setVisibility(View.GONE);
        side.setImageDrawable(null);
    }

    public int currentMediaId() {
        return current == null ? 0 : current.optInt("media_id");
    }

    private void next() {
        handler.removeCallbacks(advance);
        logCurrent();
        if (!running) return;
        if (pending != null) {
            items = pending;
            pending = null;
            index = -1;
        }
        if (items.isEmpty()) {
            showNothing();
            return;
        }
        for (int tries = 0; tries < items.size(); tries++) {
            index = (index + 1) % items.size();
            JSONObject item = items.get(index);
            if (cache.has(item) && play(item)) {
                return;
            }
        }
        // Nothing playable yet (still downloading?) — try again shortly.
        showNothing();
        handler.postDelayed(advance, 5000);
    }

    private boolean play(JSONObject item) {
        File file = cache.fileFor(item);
        int seconds = item.optInt("duration", 0);
        current = item;
        currentStartedAt = System.currentTimeMillis();

        if ("video".equals(item.optString("type"))) {
            image.setVisibility(View.GONE);
            image.setImageDrawable(null);
            video.setVisibility(View.VISIBLE);
            video.setVideoPath(file.getAbsolutePath());
            video.start();
            if (seconds > 0) {
                handler.postDelayed(advance, seconds * 1000L);
            }
        } else {
            Bitmap bmp = decode(file);
            if (bmp == null) {
                current = null;
                return false;
            }
            try {
                video.stopPlayback();
            } catch (RuntimeException ignored) {
            }
            video.setVisibility(View.GONE);
            image.setImageBitmap(bmp);
            image.setVisibility(View.VISIBLE);
            handler.postDelayed(advance, (seconds > 0 ? seconds : DEFAULT_IMAGE_SECONDS) * 1000L);
        }
        listener.onItemStarted(item.optInt("media_id"));
        return true;
    }

    private void showNothing() {
        current = null;
        try {
            video.stopPlayback();
        } catch (RuntimeException ignored) {
        }
        video.setVisibility(View.GONE);
        image.setVisibility(View.GONE);
        listener.onNothingToPlay();
    }

    private void nextSide() {
        handler.removeCallbacks(sideAdvance);
        if (sideItems.isEmpty()) {
            side.setImageDrawable(null);
            return;
        }
        for (int tries = 0; tries < sideItems.size(); tries++) {
            sideIndex = (sideIndex + 1) % sideItems.size();
            JSONObject item = sideItems.get(sideIndex);
            if (cache.has(item)) {
                Bitmap bmp = decode(cache.fileFor(item));
                if (bmp != null) {
                    side.setImageBitmap(bmp);
                    break;
                }
            }
        }
        if (sideItems.size() > 1) {
            handler.postDelayed(sideAdvance, SIDE_SECONDS * 1000L);
        }
    }

    private void logCurrent() {
        if (current != null) {
            logger.add(current.optInt("media_id"), current.optString("name"), currentStartedAt,
                    System.currentTimeMillis() - currentStartedAt);
            current = null;
        }
    }

    /** Decodes an image scaled down to the screen size to avoid running out of memory on 4K posters. */
    private Bitmap decode(File file) {
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(file.getAbsolutePath(), bounds);
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;
            int sample = 1;
            while (Math.max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxBitmapSize) {
                sample *= 2;
            }
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = sample;
            opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
            return BitmapFactory.decodeFile(file.getAbsolutePath(), opts);
        } catch (OutOfMemoryError e) {
            return null;
        }
    }
}
