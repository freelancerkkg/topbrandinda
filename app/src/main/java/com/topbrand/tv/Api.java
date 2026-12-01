package com.topbrand.tv;

import android.os.Build;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/** Talks to the TopBrand Console player API. All calls block — run them off the main thread. */
public final class Api {

    public static final class Response {
        public final int code;
        public final JSONObject json;

        Response(int code, JSONObject json) {
            this.code = code;
            this.json = json;
        }

        public boolean ok() {
            return code >= 200 && code < 300;
        }
    }

    private final Prefs prefs;

    public Api(Prefs prefs) {
        this.prefs = prefs;
    }

    public Response get(String endpoint) throws IOException {
        return request("GET", endpoint, null);
    }

    public Response post(String endpoint, JSONObject body) throws IOException {
        return request("POST", endpoint, body);
    }

    private Response request(String method, String endpoint, JSONObject body) throws IOException {
        URL url = new URL(prefs.serverUrl() + "/api/player/" + endpoint);
        HttpURLConnection c = (HttpURLConnection) url.openConnection();
        try {
            c.setConnectTimeout(15000);
            c.setReadTimeout(30000);
            c.setRequestMethod(method);
            c.setUseCaches(false);
            c.setRequestProperty("Accept", "application/json");
            c.setRequestProperty("User-Agent", "TopBrandIndia/" + BuildConfig.VERSION_NAME + " (Android " + Build.VERSION.RELEASE + ")");
            String token = prefs.token();
            if (token != null) {
                c.setRequestProperty("X-Device-Token", token);
            }
            if (body != null) {
                byte[] bytes = body.toString().getBytes(StandardCharsets.UTF_8);
                c.setDoOutput(true);
                c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                c.setFixedLengthStreamingMode(bytes.length);
                OutputStream os = c.getOutputStream();
                try {
                    os.write(bytes);
                } finally {
                    os.close();
                }
            }
            int code = c.getResponseCode();
            InputStream is = code >= 400 ? c.getErrorStream() : c.getInputStream();
            String text = is == null ? "" : readAll(is);
            JSONObject json;
            try {
                json = text.isEmpty() ? new JSONObject() : new JSONObject(text);
            } catch (JSONException e) {
                json = new JSONObject();
            }
            return new Response(code, json);
        } finally {
            c.disconnect();
        }
    }

    static String readAll(InputStream is) throws IOException {
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = is.read(buf)) != -1) {
                out.write(buf, 0, n);
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        } finally {
            is.close();
        }
    }
}
