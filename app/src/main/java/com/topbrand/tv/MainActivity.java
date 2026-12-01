package com.topbrand.tv;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Point;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.InputType;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.VideoView;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The whole TV app in one screen:
 *   splash → pairing (code + QR) → paired / downloading → player (images, video, side panel, ticker)
 * A background loop polls the console, downloads new media, sends heartbeats and proof-of-play.
 */
public class MainActivity extends Activity implements Player.Listener {

    private enum Mode { SPLASH, PAIRING, PREPARING, PLAYING }

    private static final long HEARTBEAT_MS = 60_000L;
    private static final long FLUSH_PLAYS_MS = 120_000L;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();

    private Prefs prefs;
    private Api api;
    private MediaCache cache;
    private PlayLogger logger;
    private Player player;

    // Views
    private FrameLayout stage;
    private View splash, pairing, preparing, playerView, standby, tickerBar;
    private TextView splashText, pairStatus, pairHint, pairCountdown, deviceInfo, serverInfo;
    private TextView preparingName, preparingText, standbySub, clock;
    private View statusDot;
    private LinearLayout codeBoxes;
    private ProgressBar pairProgress, preparingProgress;
    private ImageView qr, side;
    private TickerView ticker;

    // State (main thread)
    private volatile Mode mode = Mode.SPLASH;
    private volatile String manifestVersion = null;
    private volatile int pollSeconds = 60;
    private volatile int currentMediaId = 0;
    private String shownPairCode = null;
    private long pairEndsAt = 0L;
    private long pairTotalMs = 600_000L;
    private int rotation = 0;
    private String screenName = "";
    private String standbyMessage = "";

    // Loop timing (background thread)
    private long lastHeartbeat = 0L;
    private long lastFlush = 0L;
    private boolean destroyed = false;

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (!destroyed) io.execute(MainActivity.this::loop);
        }
    };

    private final Runnable everySecond = new Runnable() {
        @Override
        public void run() {
            updateCountdown();
            updateClock();
            ui.postDelayed(this, 1000);
        }
    };

    // ------------------------------------------------------------------ lifecycle

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Fonts.init(this);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        setContentView(R.layout.activity_main);
        Fonts.apply(findViewById(R.id.root));

        prefs = new Prefs(this);
        api = new Api(prefs);
        cache = new MediaCache(this);
        logger = new PlayLogger(prefs);

        bindViews();
        player = new Player((ImageView) findViewById(R.id.image), (VideoView) findViewById(R.id.video), side,
                cache, logger, screenLongSide(), this);

        // Paired before? Start playing from the offline cache straight away.
        String cached = prefs.manifest();
        if (cached != null && prefs.token() != null) {
            try {
                applyManifest(new JSONObject(cached));
            } catch (JSONException ignored) {
                prefs.setManifest(null);
            }
        }
        ui.post(everySecond);
        ui.post(tick);
    }

    @Override
    protected void onResume() {
        super.onResume();
        hideSystemUi();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) hideSystemUi();
    }

    @Override
    protected void onDestroy() {
        destroyed = true;
        ui.removeCallbacksAndMessages(null);
        player.stop();
        io.shutdownNow();
        super.onDestroy();
    }

    @SuppressWarnings("deprecation")
    private void hideSystemUi() {
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                        | View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);
    }

    private void bindViews() {
        stage = findViewById(R.id.stage);
        splash = findViewById(R.id.splash);
        pairing = findViewById(R.id.pairing);
        preparing = findViewById(R.id.preparing);
        playerView = findViewById(R.id.player);
        standby = findViewById(R.id.standby);
        tickerBar = findViewById(R.id.tickerBar);
        splashText = findViewById(R.id.splashText);
        pairStatus = findViewById(R.id.pairStatus);
        pairHint = findViewById(R.id.pairHint);
        pairCountdown = findViewById(R.id.pairCountdown);
        deviceInfo = findViewById(R.id.deviceInfo);
        serverInfo = findViewById(R.id.serverInfo);
        preparingName = findViewById(R.id.preparingName);
        preparingText = findViewById(R.id.preparingText);
        standbySub = findViewById(R.id.standbySub);
        clock = findViewById(R.id.clock);
        statusDot = findViewById(R.id.statusDot);
        codeBoxes = findViewById(R.id.codeBoxes);
        pairProgress = findViewById(R.id.pairProgress);
        preparingProgress = findViewById(R.id.preparingProgress);
        qr = findViewById(R.id.qr);
        side = findViewById(R.id.side);
        ticker = findViewById(R.id.ticker);

        TextView brand = findViewById(R.id.brand);
        SpannableString s = new SpannableString("TopBrandIndia");
        s.setSpan(new ForegroundColorSpan(Color.rgb(200, 240, 60)), 3, 8, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        s.setSpan(new ForegroundColorSpan(Color.rgb(138, 147, 168)), 8, 13, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        brand.setText(s);
        renderCode(null);
    }

    // ------------------------------------------------------------------ background loop

    /** Runs on the io thread. Schedules itself again at the end. */
    private void loop() {
        long next = pollSeconds * 1000L;
        try {
            if (prefs.token() == null) {
                register();
            }

            if (mode != Mode.PLAYING && mode != Mode.PREPARING) {
                Api.Response st = api.get("status");
                if (st.code == 401) {
                    prefs.setToken(null);
                    schedule(1000);
                    return;
                }
                if (st.ok() && !st.json.optBoolean("paired")) {
                    final JSONObject body = st.json;
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            showPairing(body);
                        }
                    });
                    schedule(5000);
                    return;
                }
            }

            Api.Response m = api.get("manifest");
            if (m.code == 401) {
                prefs.setToken(null);
                next = 1000;
            } else if (m.code == 409) {
                // Unpaired from the console: forget the playlist and show a pairing code again.
                prefs.setManifest(null);
                manifestVersion = null;
                logger.clear();
                final JSONObject body = m.json;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        player.stop();
                        showPairing(body);
                    }
                });
                next = 5000;
            } else if (m.ok()) {
                handleManifest(m.json);
            }

            long now = SystemClock.elapsedRealtime();
            if (now - lastHeartbeat >= HEARTBEAT_MS) {
                heartbeat();
                lastHeartbeat = now;
            }
            if (now - lastFlush >= FLUSH_PLAYS_MS) {
                flushPlays();
                lastFlush = now;
            }
        } catch (IOException e) {
            final boolean playing = mode == Mode.PLAYING;
            ui.post(new Runnable() {
                @Override
                public void run() {
                    showOffline(playing);
                }
            });
            next = playing ? 30_000 : 10_000;
        } catch (RuntimeException e) {
            next = 15_000;
        }
        schedule(next);
    }

    private void schedule(long delayMs) {
        if (!destroyed) {
            ui.removeCallbacks(tick);
            ui.postDelayed(tick, delayMs);
        }
    }

    private void register() throws IOException {
        JSONObject body = new JSONObject();
        try {
            body.put("device_uid", prefs.deviceUid());
            body.put("model", deviceModel());
            body.put("os", "Android " + Build.VERSION.RELEASE);
            body.put("app_version", BuildConfig.VERSION_NAME);
            body.put("resolution", resolution());
        } catch (JSONException ignored) {
        }
        Api.Response r = api.post("register", body);
        String token = r.json.optString("device_token", "");
        if (!r.ok() || token.isEmpty()) {
            throw new IOException("Register failed: HTTP " + r.code);
        }
        prefs.setToken(token);
    }

    private void handleManifest(JSONObject json) throws IOException {
        pollSeconds = Math.max(15, json.optInt("poll_seconds", 60));
        String version = json.optString("version", "");

        final List<JSONObject> all = new ArrayList<>();
        all.addAll(items(json.optJSONArray("items")));
        all.addAll(items(json.optJSONArray("side_items")));

        int missing = 0;
        for (JSONObject it : all) if (!cache.has(it)) missing++;

        // Same playlist, every file already on disk: nothing to do.
        if (version.equals(manifestVersion) && mode == Mode.PLAYING && missing == 0) {
            return;
        }

        if (missing > 0) {
            final JSONObject screen = json.optJSONObject("screen");
            final boolean showProgress = mode != Mode.PLAYING;
            int done = 0;
            final int total = missing;
            for (JSONObject it : all) {
                if (cache.has(it)) continue;
                if (showProgress) {
                    final int d = done;
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            showPreparing(screen, d, total);
                        }
                    });
                }
                try {
                    cache.download(it);
                } catch (IOException e) {
                    // Skip this file for now; it is retried on the next poll.
                }
                done++;
            }
        }

        Set<String> keep = new HashSet<>();
        for (JSONObject it : all) keep.add(cache.fileFor(it).getName());
        cache.prune(keep);

        prefs.setManifest(json.toString());
        manifestVersion = version;
        final JSONObject finalJson = json;
        ui.post(new Runnable() {
            @Override
            public void run() {
                applyManifest(finalJson);
            }
        });
    }

    private void heartbeat() {
        JSONObject body = new JSONObject();
        try {
            body.put("current_media_id", currentMediaId);
            body.put("app_version", BuildConfig.VERSION_NAME);
            body.put("resolution", resolution());
            api.post("heartbeat", body);
        } catch (JSONException | IOException ignored) {
        }
    }

    private void flushPlays() {
        JSONArray batch = logger.drain();
        if (batch.length() == 0) return;
        try {
            JSONObject body = new JSONObject();
            body.put("plays", batch);
            Api.Response r = api.post("plays", body);
            if (!r.ok()) logger.restore(batch);
        } catch (JSONException | IOException e) {
            logger.restore(batch);
        }
    }

    private static List<JSONObject> items(JSONArray arr) {
        List<JSONObject> out = new ArrayList<>();
        if (arr == null) return out;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o != null) out.add(o);
        }
        return out;
    }

    // ------------------------------------------------------------------ screens

    private void show(View visible) {
        View[] all = {splash, pairing, preparing, playerView, standby};
        for (View v : all) v.setVisibility(v == visible ? View.VISIBLE : View.GONE);
    }

    private void showPairing(JSONObject status) {
        mode = Mode.PAIRING;
        show(pairing);
        applyRotation(0);
        setStatus(Color.rgb(255, 176, 32), getString(R.string.waiting));
        pairHint.setText(R.string.pair_hint);

        String code = status.optString("pair_code", "");
        if (!code.isEmpty() && !code.equals(shownPairCode)) {
            shownPairCode = code;
            renderCode(code);
            int qrPx = (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 214, getResources().getDisplayMetrics());
            Bitmap bmp = QrUtil.make(status.optString("pair_url", code), Math.max(qrPx, 200));
            qr.setImageBitmap(bmp);
            long secs = status.optLong("pair_expires_in", 600);
            pairTotalMs = Math.max(60_000L, secs * 1000L);
            pairEndsAt = SystemClock.elapsedRealtime() + secs * 1000L;
        }
        String host = prefs.serverUrl();
        try {
            host = new URL(host).getHost();
        } catch (Exception ignored) {
        }
        deviceInfo.setText("Screen " + status.optString("screen_code", "—") + "  ·  " + deviceModel() + "  ·  Android " + Build.VERSION.RELEASE);
        serverInfo.setText(host + "  ·  MENU or BACK for settings  ·  v" + BuildConfig.VERSION_NAME);
        updateCountdown();
    }

    private void renderCode(String code) {
        codeBoxes.removeAllViews();
        float d = getResources().getDisplayMetrics().density;
        String c = code == null || code.length() != 6 ? "······" : code;
        for (int i = 0; i < 6; i++) {
            TextView t = new TextView(this);
            t.setText(String.valueOf(c.charAt(i)));
            t.setTextColor(Color.rgb(15, 18, 26));
            t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 36);
            t.setTypeface(Fonts.mono());
            t.setGravity(Gravity.CENTER);
            t.setIncludeFontPadding(false);
            t.setBackgroundResource(R.drawable.code_box);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams((int) (52 * d), (int) (66 * d));
            lp.rightMargin = (int) ((i == 2 ? 18 : 8) * d);
            codeBoxes.addView(t, lp);
        }
    }

    private void updateCountdown() {
        if (mode != Mode.PAIRING || pairEndsAt == 0L) return;
        long left = Math.max(0L, pairEndsAt - SystemClock.elapsedRealtime());
        long s = left / 1000L;
        pairCountdown.setText(String.format(Locale.US, "New code in %02d:%02d", s / 60, s % 60));
        pairProgress.setProgress((int) (1000L * left / pairTotalMs));
    }

    private void showPreparing(JSONObject screen, int done, int total) {
        if (mode == Mode.PLAYING) return;
        mode = Mode.PREPARING;
        show(preparing);
        String name = screen == null ? "" : screen.optString("name", "");
        String location = screen == null ? "" : screen.optString("location", "");
        preparingName.setText(location.isEmpty() || "null".equals(location) ? name : name + "   ·   " + location);
        preparingText.setText(String.format(Locale.US, "Downloading media  %d / %d", Math.min(done + 1, total), total));
        preparingProgress.setProgress(total == 0 ? 1000 : (int) (1000L * done / total));
    }

    private void applyManifest(JSONObject json) {
        mode = Mode.PLAYING;
        manifestVersion = json.optString("version", manifestVersion);
        JSONObject screen = json.optJSONObject("screen");
        JSONObject layout = json.optJSONObject("layout");
        screenName = screen == null ? "" : screen.optString("name", "");
        standbyMessage = json.optString("standby_message", "");
        applyRotation(screen == null ? 0 : screen.optInt("rotation", 0));

        String template = layout == null ? "full" : layout.optString("template", "full");
        boolean hasSide = template.equals("side") || template.equals("side_ticker");
        boolean hasTicker = template.equals("ticker") || template.equals("side_ticker");
        String tickerText = layout == null ? "" : layout.optString("ticker_text", "");
        side.setVisibility(hasSide ? View.VISIBLE : View.GONE);
        tickerBar.setVisibility(hasTicker && !tickerText.isEmpty() ? View.VISIBLE : View.GONE);
        ticker.setText(tickerText);
        updateClock();

        List<JSONObject> main = items(json.optJSONArray("items"));
        List<JSONObject> sideList = items(json.optJSONArray("side_items"));
        if (main.isEmpty()) {
            player.stop();
            onNothingToPlay();
            return;
        }
        show(playerView);
        player.setPlaylist(main, sideList);
    }

    private void showOffline(boolean playing) {
        if (playing) return; // keep playing from the cache; nothing to show
        if (mode == Mode.SPLASH) {
            splashText.setText(getString(R.string.offline) + "\n" + prefs.serverUrl());
            splashText.setGravity(Gravity.CENTER);
        } else if (mode == Mode.PAIRING) {
            setStatus(Color.rgb(255, 107, 94), getString(R.string.offline));
        }
    }

    private void setStatus(int dotColor, String text) {
        statusDot.getBackground().mutate().setTint(dotColor);
        pairStatus.setText(text);
    }

    private void updateClock() {
        if (tickerBar.getVisibility() == View.VISIBLE) {
            clock.setText(new SimpleDateFormat("HH:mm", Locale.getDefault()).format(new Date()));
        }
    }

    /** Rotates the stage for TVs mounted in portrait. */
    private void applyRotation(int degrees) {
        if (degrees == rotation) return;
        rotation = degrees;
        View root = findViewById(R.id.root);
        int w = root.getWidth();
        int h = root.getHeight();
        if (w == 0 || h == 0) {
            final int deg = degrees;
            rotation = -1;
            root.post(new Runnable() {
                @Override
                public void run() {
                    applyRotation(deg);
                }
            });
            return;
        }
        boolean quarter = degrees == 90 || degrees == 270;
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(quarter ? h : w, quarter ? w : h, Gravity.CENTER);
        stage.setLayoutParams(lp);
        stage.setRotation(degrees);
    }

    // ------------------------------------------------------------------ Player.Listener

    @Override
    public void onItemStarted(int mediaId) {
        currentMediaId = mediaId;
        if (playerView.getVisibility() != View.VISIBLE && mode == Mode.PLAYING) show(playerView);
    }

    @Override
    public void onNothingToPlay() {
        currentMediaId = 0;
        if (mode != Mode.PLAYING) return;
        show(standby);
        standbySub.setText(!standbyMessage.isEmpty() ? standbyMessage
                : "Add media to the playlist for “" + (screenName.isEmpty() ? "this screen" : screenName) + "” in TopBrandIndia Console.");
    }

    // ------------------------------------------------------------------ remote control + settings

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_MENU || keyCode == KeyEvent.KEYCODE_SETTINGS
                || keyCode == KeyEvent.KEYCODE_BACK) {
            openSettings();
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        openSettings();
    }

    private void openSettings() {
        float d = getResources().getDisplayMetrics().density;
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (22 * d);
        box.setPadding(pad, (int) (8 * d), pad, 0);

        TextView label = new TextView(this);
        label.setText(R.string.settings_server);
        label.setTextColor(Color.rgb(185, 192, 206));
        box.addView(label);

        final EditText server = new EditText(this);
        server.setSingleLine(true);
        server.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        server.setText(prefs.serverUrl());
        server.setTextColor(Color.WHITE);
        server.setBackgroundResource(R.drawable.settings_input);
        server.setPadding((int) (12 * d), (int) (10 * d), (int) (12 * d), (int) (10 * d));
        box.addView(server, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        final CheckBox boot = new CheckBox(this);
        boot.setText(R.string.settings_boot);
        boot.setTextColor(Color.WHITE);
        boot.setChecked(prefs.startOnBoot());
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        blp.topMargin = (int) (12 * d);
        box.addView(boot, blp);

        TextView info = new TextView(this);
        info.setText("Device " + prefs.deviceUid() + "\nApp v" + BuildConfig.VERSION_NAME + "  ·  " + resolution());
        info.setTextColor(Color.rgb(138, 147, 168));
        info.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        ilp.topMargin = (int) (12 * d);
        box.addView(info, ilp);

        new AlertDialog.Builder(this, R.style.Dialog_TopBrand)
                .setTitle(R.string.settings)
                .setView(box)
                .setPositiveButton(R.string.save, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        prefs.setStartOnBoot(boot.isChecked());
                        String url = server.getText().toString().trim();
                        if (!url.isEmpty() && !url.equals(prefs.serverUrl())) {
                            if (!url.startsWith("http://") && !url.startsWith("https://")) url = "https://" + url;
                            prefs.setServerUrl(url);
                            resetPairing(false);
                        }
                        hideSystemUi();
                    }
                })
                .setNeutralButton(R.string.reset, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        resetPairing(true);
                    }
                })
                .setNegativeButton(R.string.exit, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        finish();
                    }
                })
                .show();
    }

    /** Forgets the token and playlist; with newIdentity the TV appears as a brand-new screen. */
    private void resetPairing(boolean newIdentity) {
        player.stop();
        if (newIdentity) prefs.newDeviceUid();
        prefs.setToken(null);
        prefs.setManifest(null);
        logger.clear();
        manifestVersion = null;
        shownPairCode = null;
        pairEndsAt = 0L;
        renderCode(null);
        qr.setImageDrawable(null);
        mode = Mode.SPLASH;
        splashText.setText(R.string.connecting);
        show(splash);
        schedule(300);
    }

    // ------------------------------------------------------------------ device info

    private static String deviceModel() {
        String maker = Build.MANUFACTURER == null ? "" : Build.MANUFACTURER;
        String model = Build.MODEL == null ? "" : Build.MODEL;
        if (model.toLowerCase(Locale.US).startsWith(maker.toLowerCase(Locale.US))) return model;
        return (maker.isEmpty() ? "" : Character.toUpperCase(maker.charAt(0)) + maker.substring(1) + " ") + model;
    }

    private String resolution() {
        Point p = new Point();
        getWindowManager().getDefaultDisplay().getRealSize(p);
        return Math.max(p.x, p.y) + "x" + Math.min(p.x, p.y);
    }

    private int screenLongSide() {
        Point p = new Point();
        getWindowManager().getDefaultDisplay().getRealSize(p);
        return Math.max(p.x, p.y);
    }
}
