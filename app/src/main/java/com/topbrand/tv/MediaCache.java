package com.topbrand.tv;

import android.content.Context;

import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Set;

/** Keeps a local copy of every media file so screens keep playing when the internet drops. */
public final class MediaCache {
    private final File dir;

    public MediaCache(Context context) {
        dir = new File(context.getFilesDir(), "media");
        if (!dir.exists()) {
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
        }
    }

    public File fileFor(JSONObject item) {
        String url = item.optString("url", "");
        String ext = "bin";
        int dot = url.lastIndexOf('.');
        if (dot > 0 && dot > url.lastIndexOf('/')) {
            ext = url.substring(dot + 1).replaceAll("[^A-Za-z0-9]", "");
            if (ext.isEmpty() || ext.length() > 5) ext = "bin";
        }
        String checksum = item.optString("checksum", "").replaceAll("[^A-Za-z0-9]", "");
        return new File(dir, item.optInt("media_id") + "_" + checksum + "." + ext);
    }

    public boolean has(JSONObject item) {
        File f = fileFor(item);
        long expected = item.optLong("size", 0);
        return f.isFile() && f.length() > 0 && (expected <= 0 || f.length() == expected);
    }

    /** Downloads into a temp file first, so a half-finished download is never played. */
    public void download(JSONObject item) throws IOException {
        File target = fileFor(item);
        File part = new File(dir, target.getName() + ".part");
        HttpURLConnection c = (HttpURLConnection) new URL(item.optString("url")).openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(60000);
        c.setInstanceFollowRedirects(true);
        try {
            int code = c.getResponseCode();
            if (code != 200) {
                throw new IOException("HTTP " + code + " for " + item.optString("name"));
            }
            InputStream in = c.getInputStream();
            FileOutputStream out = new FileOutputStream(part);
            try {
                byte[] buf = new byte[64 * 1024];
                int n;
                while ((n = in.read(buf)) != -1) {
                    out.write(buf, 0, n);
                }
                out.getFD().sync();
            } finally {
                out.close();
                in.close();
            }
            long expected = item.optLong("size", 0);
            if (expected > 0 && part.length() != expected) {
                //noinspection ResultOfMethodCallIgnored
                part.delete();
                throw new IOException("Incomplete download: " + item.optString("name"));
            }
            if (target.exists()) {
                //noinspection ResultOfMethodCallIgnored
                target.delete();
            }
            if (!part.renameTo(target)) {
                throw new IOException("Could not save " + item.optString("name"));
            }
        } finally {
            c.disconnect();
        }
    }

    /** Removes files that are no longer in any playlist this screen uses. */
    public void prune(Set<String> keepNames) {
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File f : files) {
            if (!keepNames.contains(f.getName())) {
                //noinspection ResultOfMethodCallIgnored
                f.delete();
            }
        }
    }
}
