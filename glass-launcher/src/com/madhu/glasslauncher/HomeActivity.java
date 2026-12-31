package com.madhu.glasslauncher;

import android.animation.ArgbEvaluator;
import android.animation.TimeInterpolator;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.database.ContentObserver;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.media.tv.TvContract;
import android.media.tv.TvInputInfo;
import android.media.tv.TvInputManager;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.net.Uri;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Bundle;
import android.os.Handler;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextClock;
import android.widget.TextView;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Queue;
import java.util.Random;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Glass Home: Apple-TV-inspired launcher for Android TV.
 * Dual Timezones (CST on left, IST on right), Sleep & Gemini/Assistant action buttons,
 * single row for all apps with horizontal gliding, bottom control pills (Inputs, Wi-Fi, Audio, Settings),
 * and dynamic on-screen app reordering.
 */
public class HomeActivity extends Activity {

    static final String[] DEFAULT_DOCK = {
            "org.smarttube.stable",
            "com.amazon.amazonvideo.livingroom",
            "com.google.android.youtube.tv",
            "org.videolan.vlc"
    };

    static final HashSet<String> HIDDEN = new HashSet<String>();
    static {
        HIDDEN.add("com.madhu.glasslauncher");
        HIDDEN.add("com.minimal.appletvlauncher");
        HIDDEN.add("com.google.android.tvlauncher");
        HIDDEN.add("com.google.android.tv");
    }

    // geometry in dp (960 x 540 dp screen)
    static final float SIDE = 48;
    static final float ROW_H = 34;
    static final float ROW_Y = 498;
    static final float TIME_Y = 432;
    static final float ACTION_W_GEMINI = 78;
    static final float ACTION_W_SLEEP = 68;
    static final float ACTION_W_INPUT = 76;
    static final float APP_TILE_W = 62;
    static final float GAP = 8;
    static final float SCALE = 1.08f;

    static final int TYPE_GEMINI = 0, TYPE_SLEEP = 1, TYPE_APP = 2, TYPE_INPUT = 3;

    float dp;
    Typeface fThin, fLight, fReg, fMed, fBold;
    PackageManager pm;
    SharedPreferences prefs;
    Handler handler = new Handler();

    FrameLayout root, content, overlay, shelfContainer;
    LinearLayout timeRow;
    View glass;
    TextView cstTag, istTag, deviceNameView;
    View deviceSpacer;
    TextClock clockCst, clockIst;

    boolean shelfAutohide = true;
    int shelfHideTimeout = 8; // seconds
    boolean isShelfHidden = false;
    float shelfLiftFraction = 1f; // 1 = shelf shown (frame lifted above shelf), 0 = shelf hidden (full screen frame)
    ValueAnimator shelfLiftAnim;

    void animateShelfLift(float target, boolean animate) {
        if (shelfLiftAnim != null) shelfLiftAnim.cancel();
        if (!animate) {
            shelfLiftFraction = target;
            if (photoA != null) photoA.invalidate();
            if (photoB != null) photoB.invalidate();
            return;
        }
        shelfLiftAnim = ValueAnimator.ofFloat(shelfLiftFraction, target);
        shelfLiftAnim.setDuration(target > shelfLiftFraction ? 300 : 400);
        shelfLiftAnim.setInterpolator(new DecelerateInterpolator());
        shelfLiftAnim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator va) {
                shelfLiftFraction = (Float) va.getAnimatedValue();
                if (photoA != null) photoA.invalidate();
                if (photoB != null) photoB.invalidate();
            }
        });
        shelfLiftAnim.start();
    }

    String deviceName = "Hisense FireTV";
    String tzLeft = "America/Chicago";
    String tzLeftTag = "CST";
    String tzRight = "Asia/Kolkata";
    String tzRightTag = "IST";
    int watchdogTimeout = 300;
    String showInputsConfig = "auto";

    // WebDAV / Photo Settings
    String webdavUrl = "";
    String webdavFolder = "";
    String webdavUser = "";
    String webdavPass = "";
    int webdavRefreshInterval = 10;
    boolean webdavRecursive = true;
    boolean wallpaperGlowEnabled = true;
    String transitionStyle = "random";
    int transitionDurationMs = 2000;
    String photoFrameMode = "auto";      // auto | always | off
    String frameStyle = "random";        // random | walnut | oak | mahogany | black | charcoal | white | gold | silver | bronze | navy
    String frameMat = "ivory";           // ivory | white | dark | none
    String frameBg = "blur";             // blur | gallery_dark | gallery_light
    boolean showTimeBar = false;
    String lastTransitionUsed = "";
    String lastFrameStyleUsed = "";
    static final String[] FRAME_STYLES = {
            "walnut", "oak", "mahogany", "black", "charcoal",
            "white", "gold", "silver", "bronze", "navy"
    };
    static final String[] TRANSITION_VARIANTS = {
            "fade", "zoom_in", "zoom_out",
            "slide_left", "slide_right", "slide_up", "slide_down",
            "push_left", "push_right", "push_up", "push_down",
            "fade_black", "flip_y", "flip_x", "swirl_zoom",
            "diag_tl_br", "diag_tr_bl", "depth_pop", "fade_scale_hold"
    };

    final Runnable shelfHideRunnable = new Runnable() {
        @Override
        public void run() {
            hideShelf(true);
        }
    };

    void resetShelfHideTimer() {
        handler.removeCallbacks(shelfHideRunnable);
        if (shelfAutohide && shelfHideTimeout > 0 && visible) {
            handler.postDelayed(shelfHideRunnable, shelfHideTimeout * 1000L);
        }
    }

    void hideShelf(boolean animate) {
        if (!shelfAutohide || isShelfHidden || !visible || reorderMode) return;
        isShelfHidden = true;

        if (shelfContainer != null) {
            shelfContainer.animate()
                    .translationY(px(80))
                    .alpha(0f)
                    .setDuration(animate ? 400 : 0)
                    .setInterpolator(new DecelerateInterpolator())
                    .start();
        }

        if (glass != null) {
            glass.animate()
                    .alpha(0f)
                    .setDuration(animate ? 250 : 0)
                    .start();
        }

        if (timeRow != null) {
            timeRow.setTranslationY(0f);
        }

        animateShelfLift(0f, animate);
    }

    void showShelf(boolean animate) {
        resetShelfHideTimer();
        if (!isShelfHidden) return;
        isShelfHidden = false;

        if (shelfContainer != null) {
            shelfContainer.animate()
                    .translationY(0f)
                    .alpha(1f)
                    .setDuration(animate ? 300 : 0)
                    .setInterpolator(new DecelerateInterpolator())
                    .start();
        }

        if (glass != null) {
            glass.animate()
                    .alpha(1f)
                    .setDuration(animate ? 300 : 0)
                    .start();
        }

        if (timeRow != null) {
            timeRow.setTranslationY(0f);
        }

        animateShelfLift(1f, animate);
    }
    // Photo & Glow Views
    ImageView glowA, glowB;
    ImageView photoA, photoB;
    boolean isBufferAActive = true;
    final ExecutorService photoExecutor = Executors.newSingleThreadExecutor();
    boolean isCrawling = false;
    long lastWebdavFetchMs = 0L;
    int consecutiveHomePresses = 0;
    long lastHomePressMs = 0L;
    final Random rng = new Random();
    android.os.FileObserver configObserver;

    // Vibrant Glow Palette
    static final int[] GLOW_COLORS = {
            0xFF0EA5E9, // Sky Blue
            0xFF6366F1, // Indigo
            0xFF8B5CF6, // Purple
            0xFFEC4899, // Pink
            0xFFF43F5E, // Rose
            0xFFF59E0B, // Amber
            0xFF10B981, // Emerald
            0xFF06B6D4, // Cyan
            0xFF84CC16, // Lime
            0xFFD946EF  // Fuchsia
    };

    final Runnable photoRotateRunnable = new Runnable() {
        @Override
        public void run() {
            if (visible && webdavRefreshInterval > 0) {
                rotateToNextPhoto();
                handler.postDelayed(this, webdavRefreshInterval * 1000L);
            }
        }
    };

    static class App { String pkg, label; ResolveInfo ri; Drawable banner; boolean isBanner; }
    static class ShelfItem { int type; App app; FrameLayout card; float x, width; int extraId; String inputId; }

    static class TvInputItem {
        String id;
        String label;
        int type;
        int extraId;
    }

    final ArrayList<App> apps = new ArrayList<App>();
    final ArrayList<ShelfItem> shelfItems = new ArrayList<ShelfItem>();
    final ArrayList<TvInputItem> detectedInputs = new ArrayList<TvInputItem>();

    int getFirstAppIndex() {
        return 2 + detectedInputs.size();
    }

    int shelfIdx = 2; // Default to first real app (adjusted dynamically after TV input detection)
    boolean visible, longPressed, reorderMode;
    float curShelfTransX = 0;
    RectF glassRect = new RectF();
    float glassRadius;
    ValueAnimator moveAnim, scrollAnim;
    ShelfItem scaledItem;

    final Runnable longPressRunnable = new Runnable() {
        public void run() {
            if (shelfIdx >= getFirstAppIndex()) {
                longPressed = true;
                toggleReorderMode();
            }
        }
    };

    // ------------------------------------------------------------------ lifecycle

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        dp = getResources().getDisplayMetrics().density;
        pm = getPackageManager();
        prefs = getSharedPreferences("state", MODE_PRIVATE);
        fThin = font("outfit_200.ttf"); fLight = font("outfit_300.ttf");
        fReg = font("outfit_400.ttf"); fMed = font("outfit_500.ttf"); fBold = font("outfit_600.ttf");
        shelfIdx = getFirstAppIndex();

        loadConfigFile();
        buildUi();
        loadApps();
        registerReceivers();
        startConfigWatcher();
    }

    @Override
    protected void onResume() {
        super.onResume();
        visible = true;
        if (reorderMode) toggleReorderMode();
        updateClockFormats();
        startPhotoRotation();
        resetShelfHideTimer();
        root.post(new Runnable() { public void run() { goToFirstApp(false); } });
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus && !visible) {
            visible = true;
            startPhotoRotation();
            resetShelfHideTimer();
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        visible = false;
        handler.removeCallbacks(shelfHideRunnable);
        stopPhotoRotation();
        if (reorderMode) toggleReorderMode();
    }

    void updateClockFormats() {
        loadConfigFile();
        if (timeRow != null) {
            timeRow.setVisibility(showTimeBar ? View.VISIBLE : View.GONE);
        }
        if (deviceNameView != null) {
            if (deviceName != null && !deviceName.trim().isEmpty()) {
                deviceNameView.setText(deviceName.trim());
                deviceNameView.setVisibility(View.VISIBLE);
                if (deviceSpacer != null) deviceSpacer.setVisibility(View.VISIBLE);
            } else {
                deviceNameView.setVisibility(View.GONE);
                if (deviceSpacer != null) deviceSpacer.setVisibility(View.GONE);
            }
        }
        boolean is24 = prefs.getBoolean("clock_24h", false);
        String tf = is24 ? "H:mm" : "h:mm a";
        if (cstTag != null) cstTag.setText(tzLeftTag);
        if (clockCst != null) {
            clockCst.setTimeZone(tzLeft);
            clockCst.setFormat12Hour(tf);
            clockCst.setFormat24Hour(tf);
        }
        if (istTag != null) istTag.setText(tzRightTag);
        if (clockIst != null) {
            clockIst.setTimeZone(tzRight);
            clockIst.setFormat12Hour(tf);
            clockIst.setFormat24Hour(tf);
        }
    }

    void startConfigWatcher() {
        try {
            File sdcardDir = android.os.Environment.getExternalStorageDirectory();
            configObserver = new android.os.FileObserver(sdcardDir.getAbsolutePath(),
                    android.os.FileObserver.CLOSE_WRITE | android.os.FileObserver.MOVED_TO | android.os.FileObserver.MODIFY) {
                @Override
                public void onEvent(int event, String path) {
                    if (path != null && path.equals(".launcherconfig")) {
                        android.util.Log.i("GlassHome", ".launcherconfig updated on disk! Hot-reloading live...");
                        handler.post(new Runnable() {
                            @Override
                            public void run() {
                                updateClockFormats();
                                startPhotoRotation();
                            }
                        });
                    }
                }
            };
            configObserver.startWatching();
            android.util.Log.i("GlassHome", "Live config FileObserver watching /sdcard/.launcherconfig");
        } catch (Throwable t) {
            android.util.Log.w("GlassHome", "Could not start FileObserver on .launcherconfig", t);
        }
    }

    void loadConfigFile() {
        File cfg = new File("/sdcard/.launcherconfig");
        if (!cfg.exists()) {
            File fallback = new File(getExternalFilesDir(null), ".launcherconfig");
            if (fallback.exists()) {
                cfg = fallback;
            } else {
                createDefaultConfigFile(cfg);
            }
        }
        if (!cfg.exists() || !cfg.canRead()) return;

        try {
            BufferedReader r = new BufferedReader(new FileReader(cfg));
            String line;
            while ((line = r.readLine()) != null) {
                line = line.trim();
                if (line.isEmpty() || line.startsWith("#")) continue;
                int eq = line.indexOf('=');
                if (eq <= 0) continue;
                String key = line.substring(0, eq).trim().toLowerCase();
                String val = line.substring(eq + 1).trim();
                if (key.equals("device_name") || key.equals("device") || key.equals("name")) {
                    deviceName = val;
                } else if (key.equals("timezone_left") || key.equals("tz_left")) {
                    if (val.length() > 0) tzLeft = val;
                } else if (key.equals("timezone_left_tag") || key.equals("tz_left_tag")) {
                    if (val.length() > 0) tzLeftTag = val;
                } else if (key.equals("timezone_right") || key.equals("tz_right")) {
                    if (val.length() > 0) tzRight = val;
                } else if (key.equals("timezone_right_tag") || key.equals("tz_right_tag")) {
                    if (val.length() > 0) tzRightTag = val;
                } else if (key.equals("clock_24h") || key.equals("is_24h")) {
                    boolean b = val.equalsIgnoreCase("true") || val.equals("1");
                    prefs.edit().putBoolean("clock_24h", b).apply();
                } else if (key.equals("screensaver_watchdog") || key.equals("inactivity_watchdog")
                        || key.equals("idle_return_home") || key.equals("watchdog_enabled")) {
                    boolean b = val.equalsIgnoreCase("true") || val.equals("1");
                    prefs.edit().putBoolean("screensaver_watchdog", b).apply();
                } else if (key.equals("inactivity_timeout") || key.equals("timeout")) {
                    try { watchdogTimeout = Integer.parseInt(val); } catch (Exception e) {}
                    prefs.edit().putInt("watchdog_timeout", watchdogTimeout).apply();
                } else if (key.equals("webdav_url") || key.equals("url")) {
                    webdavUrl = val;
                } else if (key.equals("webdav_folder") || key.equals("folder")) {
                    webdavFolder = val;
                } else if (key.equals("webdav_user") || key.equals("user") || key.equals("username")) {
                    webdavUser = val;
                } else if (key.equals("webdav_password") || key.equals("password") || key.equals("pass")) {
                    webdavPass = val;
                } else if (key.equals("webdav_refresh_interval") || key.equals("refresh_interval") || key.equals("interval")) {
                    try { webdavRefreshInterval = Integer.parseInt(val); } catch (Exception e) {}
                } else if (key.equals("webdav_recursive") || key.equals("recursive")) {
                    webdavRecursive = val.equalsIgnoreCase("true") || val.equals("1");
                } else if (key.equals("wallpaper_glow_enabled") || key.equals("glow_enabled") || key.equals("glow")) {
                    wallpaperGlowEnabled = val.equalsIgnoreCase("true") || val.equals("1");
                } else if (key.equals("shelf_autohide") || key.equals("autohide_shelf") || key.equals("autohide")) {
                    shelfAutohide = !"false".equalsIgnoreCase(val) && !val.equals("0");
                } else if (key.equals("shelf_hide_timeout") || key.equals("hide_timeout")) {
                    try { shelfHideTimeout = Integer.parseInt(val); } catch (Exception e) {}
                } else if (key.equals("show_inputs") || key.equals("inputs")) {
                    showInputsConfig = val.toLowerCase().trim();
                } else if (key.equals("transition_style") || key.equals("transition")) {
                    if (val.length() > 0) transitionStyle = val.toLowerCase().trim();
                } else if (key.equals("transition_duration_ms") || key.equals("transition_duration")) {
                    try {
                        int d = Integer.parseInt(val);
                        transitionDurationMs = Math.max(300, Math.min(4000, d));
                    } catch (Exception e) {}
                } else if (key.equals("photo_frame") || key.equals("frame_mode")) {
                    if (val.length() > 0) photoFrameMode = val.toLowerCase().trim();
                } else if (key.equals("frame_style")) {
                    if (val.length() > 0) frameStyle = val.toLowerCase().trim();
                } else if (key.equals("frame_mat")) {
                    if (val.length() > 0) frameMat = val.toLowerCase().trim();
                } else if (key.equals("frame_bg")) {
                    if (val.length() > 0) frameBg = val.toLowerCase().trim();
                } else if (key.equals("show_time_bar") || key.equals("show_clock") || key.equals("show_notch")) {
                    showTimeBar = val.equalsIgnoreCase("true") || val.equals("1");
                }
            }
            r.close();
        } catch (Exception e) {
            android.util.Log.e("GlassHome", "Failed to read .launcherconfig", e);
        }
    }

    void createDefaultConfigFile(File f) {
        try {
            PrintWriter pw = new PrintWriter(f);
            pw.println("# Glass Home Launcher Configuration");
            pw.println("# Modify settings here or push via ADB: adb push .launcherconfig /sdcard/.launcherconfig");
            pw.println("");
            pw.println("# Device Name (displayed to the left of the clocks)");
            pw.println("device_name=NVIDIA AndroidTV");
            pw.println("");
            pw.println("# Left Timezone (default: CST America/Chicago)");
            pw.println("timezone_left=America/Chicago");
            pw.println("timezone_left_tag=CST");
            pw.println("");
            pw.println("# Right Timezone (default: IST Asia/Kolkata)");
            pw.println("timezone_right=Asia/Kolkata");
            pw.println("timezone_right_tag=IST");
            pw.println("");
            pw.println("# Clock 24h format (true or false)");
            pw.println("clock_24h=false");
            pw.println("");
            pw.println("# Return to Home when idle without video to trigger screensaver (true or false)");
            pw.println("screensaver_watchdog=true");
            pw.println("");
            pw.println("# Inactivity timeout in seconds before returning to Home (default: 300 for 5 min)");
            pw.println("inactivity_timeout=300");
            pw.close();
        } catch (Exception e) { }
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        setIntent(i);
        visible = true;
        updateClockFormats();
        handleHomePhotoAction();
        showShelf(true);
        goToFirstApp(true);
    }

    @Override
    protected void onDestroy() {
        if (configObserver != null) {
            try { configObserver.stopWatching(); } catch (Exception e) {}
            configObserver = null;
        }
        try { unregisterReceiver(pkgReceiver); } catch (Exception e) { }
        stopPhotoRotation();
        photoExecutor.shutdownNow();
        handler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        if (reorderMode) {
            toggleReorderMode();
            return;
        }
        if (shelfIdx != getFirstAppIndex()) {
            goToFirstApp(true);
        }
    }

    Typeface font(String n) {
        try { return Typeface.createFromAsset(getAssets(), "fonts/" + n); }
        catch (Exception e) { return Typeface.create("sans-serif-light", Typeface.NORMAL); }
    }

    int px(float d) { return Math.round(d * dp); }

    // ------------------------------------------------------------------ UI

    void buildUi() {
        root = new FrameLayout(this);
        GradientDrawable bgGrad = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xFF05070E, 0xFF020408, 0xFF000000, 0xFF000000});
        root.setBackground(bgGrad);
        root.setClipChildren(false);

        // --- Layer 1 & 2: Dual-Buffer Ambient Glow / Blurred Frame Backdrop ---
        glowA = new ImageView(this);
        glowA.setScaleType(ImageView.ScaleType.CENTER_CROP);
        glowA.setAlpha(0f);
        root.addView(glowA, new FrameLayout.LayoutParams(-1, -1));

        glowB = new ImageView(this);
        glowB.setScaleType(ImageView.ScaleType.CENTER_CROP);
        glowB.setAlpha(0f);
        root.addView(glowB, new FrameLayout.LayoutParams(-1, -1));

        // --- Layer 3 & 4: Dual-Buffer Uncropped Photos (FIT_CENTER) ---
        photoA = new ImageView(this);
        photoA.setScaleType(ImageView.ScaleType.FIT_CENTER);
        photoA.setAlpha(1f);
        root.addView(photoA, new FrameLayout.LayoutParams(-1, -1));

        photoB = new ImageView(this);
        photoB.setScaleType(ImageView.ScaleType.FIT_CENTER);
        photoB.setAlpha(0f);
        root.addView(photoB, new FrameLayout.LayoutParams(-1, -1));

        // Initial default wallpaper from bundled assets (wallpaper0001.jpg)
        loadDefaultAssetWallpaper();

        content = new FrameLayout(this);
        content.setClipChildren(false);
        root.addView(content, new FrameLayout.LayoutParams(-1, -1));

        // Dual Timezones: compact black bottom-right corner notch flush with bottom & right edges
        boolean is24 = prefs.getBoolean("clock_24h", false);
        String tf = is24 ? "H:mm" : "h:mm a";

        timeRow = new LinearLayout(this);
        timeRow.setOrientation(LinearLayout.HORIZONTAL);
        timeRow.setGravity(Gravity.CENTER_VERTICAL);
        final float ear = px(6);
        final float topR = px(6);
        timeRow.setBackground(new Drawable() {
            private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            private final Path path = new Path();
            private final RectF rf = new RectF();
            @Override
            public void draw(Canvas c) {
                int w = getBounds().width();
                int h = getBounds().height();
                if (w <= 0 || h <= 0) return;
                float hb = h + 2f; // bleed past bottom edge
                float wr = w + 2f; // bleed past right edge
                float e = Math.min(ear, hb * 0.48f);
                float r = Math.min(topR, hb * 0.48f);
                p.setColor(0xFF000000);
                p.setStyle(Paint.Style.FILL);
                path.reset();
                path.moveTo(-1f, hb);
                path.lineTo(0, hb);
                // Concave bottom-left flare into bottom display edge
                rf.set(-e, hb - 2 * e, e, hb);
                path.arcTo(rf, 90, -90, false);
                // Top-left convex rounded corner
                rf.set(e, 0, e + 2 * r, 2 * r);
                path.arcTo(rf, 180, 90, false);
                // Flush straight across to right & bottom edges
                path.lineTo(wr, 0);
                path.lineTo(wr, hb);
                path.close();
                c.drawPath(path, p);
            }
            @Override public void setAlpha(int alpha) { p.setAlpha(alpha); }
            @Override public void setColorFilter(ColorFilter cf) { p.setColorFilter(cf); }
            @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
        });
        timeRow.setPadding(px(6 + 8), px(2), px(8), px(2));

        // --- Device Name (to the left of both times) ---
        deviceNameView = text(6.2f, fMed, 0xCCFFFFFF);
        deviceNameView.setText(deviceName != null ? deviceName : "");
        timeRow.addView(deviceNameView);

        deviceSpacer = new View(this);
        LinearLayout.LayoutParams dslp = new LinearLayout.LayoutParams(px(6), 1);
        timeRow.addView(deviceSpacer, dslp);

        if (deviceName == null || deviceName.trim().isEmpty()) {
            deviceNameView.setVisibility(View.GONE);
            deviceSpacer.setVisibility(View.GONE);
        }

        // --- Left Timezone ---
        LinearLayout cstBlock = new LinearLayout(this);
        cstBlock.setOrientation(LinearLayout.HORIZONTAL);
        cstBlock.setGravity(Gravity.CENTER_VERTICAL);

        cstTag = text(5.8f, fBold, 0xCC38BDF8);
        cstTag.setText(tzLeftTag);
        cstBlock.addView(cstTag);

        clockCst = new TextClock(this);
        clockCst.setTimeZone(tzLeft);
        clockCst.setFormat12Hour(tf);
        clockCst.setFormat24Hour(tf);
        styleText(clockCst, 6.8f, fMed, 0xFFFFFFFF);
        LinearLayout.LayoutParams clp1 = new LinearLayout.LayoutParams(-2, -2);
        clp1.leftMargin = px(2);
        cstBlock.addView(clockCst, clp1);

        TextClock dateCst = new TextClock(this);
        dateCst.setTimeZone(tzLeft);
        dateCst.setFormat12Hour("· EEE, d MMM");
        dateCst.setFormat24Hour("· EEE, d MMM");
        styleText(dateCst, 5.8f, fLight, 0x99FFFFFF);
        LinearLayout.LayoutParams dlp1 = new LinearLayout.LayoutParams(-2, -2);
        dlp1.leftMargin = px(2);
        cstBlock.addView(dateCst, dlp1);

        timeRow.addView(cstBlock);

        // --- Divider Spacer ---
        View spacer = new View(this);
        LinearLayout.LayoutParams splp = new LinearLayout.LayoutParams(px(8), 1);
        timeRow.addView(spacer, splp);

        // --- Right Timezone (to the right of Left Timezone) ---
        LinearLayout istBlock = new LinearLayout(this);
        istBlock.setOrientation(LinearLayout.HORIZONTAL);
        istBlock.setGravity(Gravity.CENTER_VERTICAL);

        istTag = text(5.8f, fBold, 0xCC34D399);
        istTag.setText(tzRightTag);
        istBlock.addView(istTag);

        clockIst = new TextClock(this);
        clockIst.setTimeZone(tzRight);
        clockIst.setFormat12Hour(tf);
        clockIst.setFormat24Hour(tf);
        styleText(clockIst, 6.8f, fMed, 0xFFFFFFFF);
        LinearLayout.LayoutParams clp2 = new LinearLayout.LayoutParams(-2, -2);
        clp2.leftMargin = px(2);
        istBlock.addView(clockIst, clp2);

        TextClock dateIst = new TextClock(this);
        dateIst.setTimeZone(tzRight);
        dateIst.setFormat12Hour("· EEE, d MMM");
        dateIst.setFormat24Hour("· EEE, d MMM");
        styleText(dateIst, 5.8f, fLight, 0x99FFFFFF);
        LinearLayout.LayoutParams dlp2 = new LinearLayout.LayoutParams(-2, -2);
        dlp2.leftMargin = px(2);
        istBlock.addView(dateIst, dlp2);

        timeRow.addView(istBlock);

        // Add timeRow docked in the bottom-right corner flush with both screen edges
        FrameLayout.LayoutParams trlp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.RIGHT);
        timeRow.setVisibility(showTimeBar ? View.VISIBLE : View.GONE);
        content.addView(timeRow, trlp);

        // Horizontally scrolling row container for ALL shelf items (Gemini, Sleep, Apps)
        shelfContainer = new FrameLayout(this);
        shelfContainer.setClipChildren(false);
        content.addView(shelfContainer, lpWrap(0, ROW_Y));

        // Overlay layer: selection outline
        overlay = new FrameLayout(this);
        overlay.setClipChildren(false);
        root.addView(overlay, new FrameLayout.LayoutParams(-1, -1));
        glass = new View(this);
        glass.setBackground(new Glass());
        overlay.addView(glass, new FrameLayout.LayoutParams(1, 1));

        setContentView(root);
    }

    TextView text(float sp, Typeface tf, int color) {
        TextView t = new TextView(this);
        styleText(t, sp, tf, color);
        return t;
    }

    void styleText(TextView t, float sp, Typeface tf, int color) {
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTypeface(tf);
        t.setTextColor(color);
        t.setIncludeFontPadding(false);
    }

    FrameLayout.LayoutParams lp(float w, float h, float x, float y) {
        FrameLayout.LayoutParams l = new FrameLayout.LayoutParams(px(w), px(h));
        l.leftMargin = px(x); l.topMargin = px(y);
        l.gravity = Gravity.TOP | Gravity.LEFT;
        return l;
    }

    FrameLayout.LayoutParams lpWrap(float x, float y) {
        FrameLayout.LayoutParams l = new FrameLayout.LayoutParams(-2, -2);
        l.leftMargin = px(x); l.topMargin = px(y);
        l.gravity = Gravity.TOP | Gravity.LEFT;
        return l;
    }

    // ------------------------------------------------------------------ apps discovery & single shelf

    void loadApps() {
        for (ShelfItem item : shelfItems) shelfContainer.removeView(item.card);
        shelfItems.clear();
        apps.clear();
        scaledItem = null;

        HashSet<String> seen = new HashSet<String>();
        HashMap<String, App> byPkg = new HashMap<String, App>();

        // 1. Leanback activities
        Intent qLean = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER);
        addResolves(pm.queryIntentActivities(qLean, 0), byPkg, seen);

        // 2. Standard activities (sideloaded apps)
        Intent qStd = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        addResolves(pm.queryIntentActivities(qStd, 0), byPkg, seen);

        // 3. Android TV Info category
        Intent qInfo = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_INFO);
        addResolves(pm.queryIntentActivities(qInfo, 0), byPkg, seen);

        // 4. Query all installed applications for any valid launch intent
        try {
            List<ApplicationInfo> allApps = pm.getInstalledApplications(0);
            if (allApps != null) {
                for (ApplicationInfo ai : allApps) {
                    if (seen.contains(ai.packageName) || HIDDEN.contains(ai.packageName)) continue;
                    Intent li = pm.getLeanbackLaunchIntentForPackage(ai.packageName);
                    if (li == null) li = pm.getLaunchIntentForPackage(ai.packageName);
                    if (li != null) {
                        List<ResolveInfo> riList = pm.queryIntentActivities(li, 0);
                        if (riList != null && !riList.isEmpty()) {
                            addResolves(riList, byPkg, seen);
                        }
                    }
                }
            }
        } catch (Exception e) { }

        // Load saved order
        for (String pkg : readAppOrder()) {
            App a = byPkg.remove(pkg);
            if (a != null) apps.add(a);
        }

        // Remaining apps sorted alphabetically A-Z
        ArrayList<App> remaining = new ArrayList<App>(byPkg.values());
        Collections.sort(remaining, new Comparator<App>() {
            public int compare(App x, App y) { return x.label.compareToIgnoreCase(y.label); }
        });
        apps.addAll(remaining);

        detectTvInputs();
        rebuildShelf();
    }

    void detectTvInputs() {
        detectedInputs.clear();
        if ("false".equalsIgnoreCase(showInputsConfig) || "0".equals(showInputsConfig) || "no".equalsIgnoreCase(showInputsConfig)) {
            android.util.Log.i("GlassHome", "detectTvInputs: disabled by config show_inputs=" + showInputsConfig);
            return;
        }

        try {
            TvInputManager tim = (TvInputManager) getSystemService(Context.TV_INPUT_SERVICE);
            if (tim == null) {
                android.util.Log.i("GlassHome", "detectTvInputs: TvInputManager is null (device has no TV subsystem)");
                return;
            }

            List<TvInputInfo> list = tim.getTvInputList();
            if (list == null || list.isEmpty()) {
                android.util.Log.i("GlassHome", "detectTvInputs: getTvInputList returned 0 inputs");
                return;
            }

            android.util.Log.i("GlassHome", "detectTvInputs: found " + list.size() + " total TV inputs in system");
            for (TvInputInfo info : list) {
                if (info == null) continue;
                boolean isPassthrough = info.isPassthroughInput();
                String parentId = info.getParentId();
                android.util.Log.i("GlassHome", "TV Input: id=" + info.getId() + " type=" + info.getType()
                        + " passthrough=" + isPassthrough + " parent=" + parentId);

                // Only physical passthrough hardware ports (HDMI, Composite AV, Component)
                if (!isPassthrough) continue;
                // Exclude CEC child devices (which reference an existing physical port)
                if (parentId != null && !parentId.isEmpty()) continue;

                TvInputItem item = new TvInputItem();
                item.id = info.getId();
                item.type = info.getType();

                CharSequence lbl = info.loadLabel(this);
                String name = (lbl != null && lbl.length() > 0) ? lbl.toString().trim() : "";

                if (name.equalsIgnoreCase("Composite") || item.type == TvInputInfo.TYPE_COMPOSITE || (item.id != null && item.id.contains("Composite"))) {
                    name = "AV";
                } else if (name.isEmpty() || name.equalsIgnoreCase("HDMI") || name.equalsIgnoreCase("Input")) {
                    if (item.type == TvInputInfo.TYPE_HDMI || (item.id != null && item.id.contains("Hdmi"))) {
                        if (item.id != null && item.id.contains("HW2")) name = "HDMI 1";
                        else if (item.id != null && item.id.contains("HW3")) name = "HDMI 2";
                        else if (item.id != null && item.id.contains("HW4")) name = "HDMI 3";
                        else if (item.id != null && item.id.contains("HW5")) name = "HDMI 4";
                        else name = "HDMI";
                    } else if (item.type == TvInputInfo.TYPE_COMPONENT || (item.id != null && item.id.contains("Component"))) {
                        name = "Component";
                    } else {
                        name = "Input";
                    }
                }
                item.label = name;

                // Fire OS Kamino fallback extraId mapping
                if (item.id != null) {
                    if (item.id.contains("HW2")) item.extraId = 2;
                    else if (item.id.contains("HW3")) item.extraId = 3;
                    else if (item.id.contains("HW4")) item.extraId = 4;
                    else if (item.id.contains("HW5")) item.extraId = 5;
                    else if (item.id.contains("HW6") || item.type == TvInputInfo.TYPE_COMPOSITE) item.extraId = 11;
                }

                detectedInputs.add(item);
                android.util.Log.i("GlassHome", "detectTvInputs: Added passthrough input " + item.label + " (id=" + item.id + ")");
            }

            // Natural sort: All HDMI ports first (HDMI 1, HDMI 2, ...), followed by AV / Component
            Collections.sort(detectedInputs, new Comparator<TvInputItem>() {
                public int compare(TvInputItem a, TvInputItem b) {
                    boolean aIsHdmi = a.label != null && a.label.startsWith("HDMI");
                    boolean bIsHdmi = b.label != null && b.label.startsWith("HDMI");
                    if (aIsHdmi && !bIsHdmi) return -1;
                    if (!aIsHdmi && bIsHdmi) return 1;
                    return a.label.compareToIgnoreCase(b.label);
                }
            });

        } catch (Exception e) {
            android.util.Log.e("GlassHome", "detectTvInputs error: " + e.getMessage(), e);
        }
    }

    void addResolves(List<ResolveInfo> list, HashMap<String, App> byPkg, HashSet<String> seen) {
        if (list == null) return;
        for (ResolveInfo ri : list) {
            String pkg = ri.activityInfo.packageName;
            if (HIDDEN.contains(pkg) || seen.contains(pkg)) continue;
            seen.add(pkg);
            App a = new App();
            a.pkg = pkg;
            a.ri = ri;
            CharSequence lbl = ri.loadLabel(pm);
            if (lbl == null || lbl.length() == 0) lbl = ri.activityInfo.applicationInfo.loadLabel(pm);
            a.label = lbl == null ? pkg : lbl.toString().trim();
            Drawable bn = ri.activityInfo.loadBanner(pm);
            if (bn == null) bn = ri.activityInfo.applicationInfo.loadBanner(pm);
            if (bn != null) { a.banner = bn; a.isBanner = true; }
            else {
                Drawable ic = ri.loadIcon(pm);
                if (ic == null) ic = ri.activityInfo.applicationInfo.loadIcon(pm);
                a.banner = ic;
                a.isBanner = false;
            }
            byPkg.put(pkg, a);
        }
    }

    void rebuildShelf() {
        for (ShelfItem item : shelfItems) shelfContainer.removeView(item.card);
        shelfItems.clear();
        scaledItem = null;

        float curX = SIDE;

        // 1. GEMINI / ASSISTANT BUTTON (far left of row)
        ShelfItem geminiItem = makeActionTile(TYPE_GEMINI, new Icon(Icon.GEMINI), "Gemini", curX, ACTION_W_GEMINI);
        shelfItems.add(geminiItem);
        curX += ACTION_W_GEMINI + GAP;

        // 2. SLEEP BUTTON (right of Gemini)
        ShelfItem sleepItem = makeActionTile(TYPE_SLEEP, new Icon(Icon.SLEEP), "Sleep", curX, ACTION_W_SLEEP);
        shelfItems.add(sleepItem);
        curX += ACTION_W_SLEEP + GAP;

        // 3. Dynamic TV Inputs (only if detected on this device)
        for (TvInputItem in : detectedInputs) {
            ShelfItem inItem = makeActionTile(TYPE_INPUT, new Icon(Icon.HDMI), in.label, curX, ACTION_W_INPUT);
            inItem.extraId = in.extraId;
            inItem.inputId = in.id;
            shelfItems.add(inItem);
            curX += ACTION_W_INPUT + GAP;
        }

        // 4. ALL APPS IN 1 COMPACT ROW (index getFirstAppIndex() onwards)
        for (int i = 0; i < apps.size(); i++) {
            ShelfItem appItem = makeAppTile(apps.get(i), curX, APP_TILE_W);
            shelfItems.add(appItem);
            curX += APP_TILE_W + GAP;
        }

        shelfIdx = clamp(shelfIdx, 0, Math.max(0, shelfItems.size() - 1));

        root.post(new Runnable() { public void run() { focusCurrent(false); } });
    }

    ShelfItem makeActionTile(final int type, Drawable icon, String label, float x, float w) {
        final ShelfItem item = new ShelfItem();
        item.type = type; item.x = x; item.width = w;
        item.card = new FrameLayout(this);

        GradientDrawable cbg = new GradientDrawable();
        cbg.setCornerRadius(px(17));
        cbg.setColor(type == TYPE_GEMINI ? 0xFF121B28 : 0xFF141923);
        cbg.setStroke(px(1f), type == TYPE_GEMINI ? 0x4D38BDF8 : 0x2E64748B);
        item.card.setBackground(cbg);
        item.card.setOutlineProvider(new ViewOutlineProvider() {
            public void getOutline(View v, Outline o) { o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), px(17)); }
        });
        item.card.setClipToOutline(true);

        LinearLayout ll = new LinearLayout(this);
        ll.setOrientation(LinearLayout.HORIZONTAL);
        ll.setGravity(Gravity.CENTER);
        ll.setPadding(px(6), 0, px(6), 0);

        ImageView iv = new ImageView(this);
        iv.setImageDrawable(icon);
        ll.addView(iv, new LinearLayout.LayoutParams(px(14), px(14)));

        TextView n = text(10f, fMed, type == TYPE_GEMINI ? 0xFF38BDF8 : 0xFFFFFFFF);
        n.setText(label);
        n.setSingleLine(true);
        n.setTextScaleX(0.88f);
        n.setLetterSpacing(-0.03f);
        LinearLayout.LayoutParams nl = new LinearLayout.LayoutParams(-2, -2);
        nl.leftMargin = px(4);
        ll.addView(n, nl);

        item.card.addView(ll, new FrameLayout.LayoutParams(-1, -1));

        FrameLayout.LayoutParams cl = new FrameLayout.LayoutParams(px(w), px(ROW_H));
        cl.leftMargin = px(x);
        cl.gravity = Gravity.TOP | Gravity.LEFT;
        shelfContainer.addView(item.card, cl);

        return item;
    }

    ShelfItem makeAppTile(App a, float x, float w) {
        final ShelfItem item = new ShelfItem();
        item.type = TYPE_APP; item.app = a; item.x = x; item.width = w;
        item.card = new FrameLayout(this);

        GradientDrawable cbg = new GradientDrawable();
        cbg.setCornerRadius(px(10));
        cbg.setColor(0xFF1C1C1F);
        item.card.setBackground(cbg);
        item.card.setOutlineProvider(new ViewOutlineProvider() {
            public void getOutline(View v, Outline o) { o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), px(10)); }
        });
        item.card.setClipToOutline(true);

        if (a.isBanner) {
            ImageView iv = new ImageView(this);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            iv.setImageDrawable(a.banner);
            item.card.addView(iv, new FrameLayout.LayoutParams(-1, -1));
        } else {
            ImageView iv = new ImageView(this);
            iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            iv.setImageDrawable(a.banner);
            FrameLayout.LayoutParams il = new FrameLayout.LayoutParams(px(28), px(28));
            il.gravity = Gravity.CENTER;
            item.card.addView(iv, il);
        }

        FrameLayout.LayoutParams cl = new FrameLayout.LayoutParams(px(w), px(ROW_H));
        cl.leftMargin = px(x);
        cl.gravity = Gravity.TOP | Gravity.LEFT;
        shelfContainer.addView(item.card, cl);

        return item;
    }

    List<String> readAppOrder() {
        ArrayList<String> out = new ArrayList<String>();
        File f = new File(getExternalFilesDir(null), "apps_order.txt");
        if (!f.exists()) f = new File(getExternalFilesDir(null), "dock.txt");
        if (f.exists()) {
            try {
                BufferedReader r = new BufferedReader(new FileReader(f));
                String line;
                while ((line = r.readLine()) != null) {
                    line = line.trim();
                    if (line.length() > 0 && !line.startsWith("#")) out.add(line);
                }
                r.close();
            } catch (Exception e) { out.clear(); }
        }
        if (out.isEmpty()) Collections.addAll(out, DEFAULT_DOCK);
        return out;
    }

    void saveAppOrder() {
        try {
            File f = new File(getExternalFilesDir(null), "apps_order.txt");
            PrintWriter pw = new PrintWriter(f);
            for (App a : apps) pw.println(a.pkg);
            pw.close();
        } catch (Exception e) { }
        try {
            File fd = new File(getExternalFilesDir(null), "dock.txt");
            PrintWriter pw = new PrintWriter(fd);
            for (App a : apps) pw.println(a.pkg);
            pw.close();
        } catch (Exception e) { }
    }

    void toggleReorderMode() {
        if (shelfIdx < getFirstAppIndex()) return;
        reorderMode = !reorderMode;
        if (reorderMode) {
            Toast.makeText(this, "✦ MOVE MODE: D-pad Left/Right to reorder, OK to save", Toast.LENGTH_SHORT).show();
        } else {
            saveAppOrder();
            Toast.makeText(this, "App order saved", Toast.LENGTH_SHORT).show();
        }
        glass.invalidate();
        focusCurrent(true);
    }

    void goToFirstApp(boolean animate) {
        if (reorderMode) toggleReorderMode();
        shelfIdx = (shelfItems.size() > getFirstAppIndex()) ? getFirstAppIndex() : 0;
        focusCurrent(animate);
    }

    // ------------------------------------------------------------------ focus & navigation

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        android.util.Log.d("GlassHome", "dispatchKeyEvent: code=" + e.getKeyCode() + " action=" + e.getAction());
        int k = e.getKeyCode();

        boolean center = k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER
                || k == KeyEvent.KEYCODE_NUMPAD_ENTER || k == KeyEvent.KEYCODE_BUTTON_A;
        boolean nav = k == KeyEvent.KEYCODE_DPAD_UP || k == KeyEvent.KEYCODE_DPAD_DOWN
                || k == KeyEvent.KEYCODE_DPAD_LEFT || k == KeyEvent.KEYCODE_DPAD_RIGHT;

        // Any key press resets the hide timer and wakes the shelf if hidden
        resetShelfHideTimer();
        if (isShelfHidden) {
            showShelf(true);
            if (e.getAction() == KeyEvent.ACTION_UP) {
                return true;
            }
            // For DOWN action when waking up, consume event so accidental clicks/launches don't happen
            if (k != KeyEvent.KEYCODE_HOME) {
                return true;
            }
        }

        if (k == KeyEvent.KEYCODE_HOME) {
            if (e.getAction() == KeyEvent.ACTION_UP) {
                goToFirstApp(true);
                handleHomePhotoAction();
            }
            return true;
        }
        if (e.getAction() == KeyEvent.ACTION_DOWN) {
            consecutiveHomePresses = 0;
        }

        if (k == KeyEvent.KEYCODE_BACK) {
            if (e.getAction() == KeyEvent.ACTION_UP) {
                if (reorderMode) { toggleReorderMode(); return true; }
                if (shelfIdx != getFirstAppIndex()) {
                    goToFirstApp(true);
                }
            }
            return true;
        }

        if (center) {
            if (e.getAction() == KeyEvent.ACTION_DOWN) {
                if (e.isLongPress() || (e.getFlags() & KeyEvent.FLAG_LONG_PRESS) != 0) {
                    handler.removeCallbacks(longPressRunnable);
                    longPressed = true;
                    if (!reorderMode && shelfIdx >= getFirstAppIndex()) {
                        toggleReorderMode();
                    }
                    return true;
                }
                if (e.getRepeatCount() == 0) {
                    longPressed = false;
                    handler.removeCallbacks(longPressRunnable);
                    if (!reorderMode && shelfIdx >= getFirstAppIndex()) {
                        handler.postDelayed(longPressRunnable, 500);
                    }
                } else if (!longPressed && !reorderMode && shelfIdx >= getFirstAppIndex() && e.getRepeatCount() >= 4) {
                    handler.removeCallbacks(longPressRunnable);
                    longPressed = true;
                    toggleReorderMode();
                }
            } else if (e.getAction() == KeyEvent.ACTION_UP) {
                handler.removeCallbacks(longPressRunnable);
                if (longPressed) {
                    longPressed = false;
                    return true;
                }
                if (reorderMode) {
                    toggleReorderMode();
                } else {
                    activate();
                }
            }
            return true;
        }

        if (!nav) return super.dispatchKeyEvent(e);
        if (e.getAction() != KeyEvent.ACTION_DOWN) return true;
        handler.removeCallbacks(longPressRunnable);

        if (reorderMode) {
            if (k == KeyEvent.KEYCODE_DPAD_LEFT && shelfIdx > getFirstAppIndex()) {
                int appPos = shelfIdx - getFirstAppIndex();
                App temp = apps.get(appPos);
                apps.set(appPos, apps.get(appPos - 1));
                apps.set(appPos - 1, temp);
                shelfIdx--;
                rebuildShelf();
                return true;
            } else if (k == KeyEvent.KEYCODE_DPAD_RIGHT && shelfIdx < shelfItems.size() - 1) {
                int appPos = shelfIdx - getFirstAppIndex();
                App temp = apps.get(appPos);
                apps.set(appPos, apps.get(appPos + 1));
                apps.set(appPos + 1, temp);
                shelfIdx++;
                rebuildShelf();
                return true;
            }
            return true;
        }

        switch (k) {
            case KeyEvent.KEYCODE_DPAD_LEFT:
                if (shelfIdx > 0) shelfIdx--;
                break;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                if (shelfIdx < shelfItems.size() - 1) shelfIdx++;
                break;
        }
        focusCurrent(true);
        return true;
    }

    void focusCurrent(boolean animate) {
        if (root.getWidth() == 0 || shelfItems.isEmpty()) return;

        RectF target = new RectF();

        ShelfItem item = shelfItems.get(shelfIdx);

        // Compute horizontal scroll translation for shelfContainer
        float targetTransX = px(480) - px(item.x + item.width / 2f);
        ShelfItem last = shelfItems.get(shelfItems.size() - 1);
        float minTransX = px(960 - SIDE) - px(last.x + last.width);
        if (minTransX > 0) minTransX = 0;
        targetTransX = clamp(targetTransX, minTransX, 0f);

        animateShelfScroll(targetTransX, animate);

        float cardScreenX = px(item.x) + targetTransX;
        float cardScreenY = px(ROW_Y);
        float w = px(item.width) * SCALE, h = px(ROW_H) * SCALE;
        float cx = cardScreenX + px(item.width) / 2f, cy = cardScreenY + px(ROW_H) / 2f;
        target.set(cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2);
        target.inset(-px(2.5f), -px(2.5f));
        float radius = (item.type == TYPE_APP) ? px(10) : px(22);

        // Card scale
        if (scaledItem != null && scaledItem != item) {
            scaledItem.card.animate().scaleX(1f).scaleY(1f).setDuration(200).setInterpolator(new DecelerateInterpolator()).start();
        }
        if (scaledItem != item || reorderMode) {
            item.card.animate().scaleX(SCALE).scaleY(SCALE).setDuration(animate ? 250 : 0).setInterpolator(new OvershootInterpolator(1.4f)).start();
        }
        scaledItem = item;

        moveGlass(target, radius, animate);
    }

    void animateShelfScroll(float toTransX, boolean animate) {
        if (scrollAnim != null) scrollAnim.cancel();
        if (!animate) {
            curShelfTransX = toTransX;
            shelfContainer.setTranslationX(curShelfTransX);
            return;
        }
        scrollAnim = ValueAnimator.ofFloat(curShelfTransX, toTransX);
        scrollAnim.setDuration(280);
        scrollAnim.setInterpolator(new DecelerateInterpolator());
        scrollAnim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            public void onAnimationUpdate(ValueAnimator va) {
                curShelfTransX = (Float) va.getAnimatedValue();
                shelfContainer.setTranslationX(curShelfTransX);
            }
        });
        scrollAnim.start();
    }

    void moveGlass(final RectF to, final float toRadius, boolean animate) {
        if (moveAnim != null) moveAnim.cancel();
        if (!animate || glassRect.isEmpty()) {
            glassRect.set(to); glassRadius = toRadius;
            applyGlass();
            return;
        }
        final RectF from = new RectF(glassRect);
        final float fromR = glassRadius;
        moveAnim = ValueAnimator.ofFloat(0f, 1f);
        moveAnim.setDuration(280);
        moveAnim.setInterpolator(new Spring());
        moveAnim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            public void onAnimationUpdate(ValueAnimator va) {
                float t = (Float) va.getAnimatedValue();
                glassRect.set(lerp(from.left, to.left, t), lerp(from.top, to.top, t),
                        lerp(from.right, to.right, t), lerp(from.bottom, to.bottom, t));
                glassRadius = lerp(fromR, toRadius, t);
                applyGlass();
            }
        });
        moveAnim.start();
    }

    void applyGlass() {
        FrameLayout.LayoutParams l = (FrameLayout.LayoutParams) glass.getLayoutParams();
        int left = Math.round(glassRect.left), top = Math.round(glassRect.top);
        int w = Math.round(glassRect.width()), h = Math.round(glassRect.height());
        if (l.leftMargin != left || l.topMargin != top || l.width != w || l.height != h) {
            l.leftMargin = left; l.topMargin = top;
            l.width = w; l.height = h;
            glass.setLayoutParams(l);
        }
        ((Glass) glass.getBackground()).radius = glassRadius;
        glass.invalidate();
    }

    // ------------------------------------------------------------------ actions

    void activate() {
        if (shelfIdx < 0 || shelfIdx >= shelfItems.size()) return;
        ShelfItem item = shelfItems.get(shelfIdx);
        if (item.type == TYPE_GEMINI) {
            triggerAssistant();
            return;
        }
        if (item.type == TYPE_SLEEP) {
            triggerSleep();
            return;
        }
        if (item.type == TYPE_INPUT) {
            tuneInput(item.inputId, item.extraId);
            return;
        }

        if (item.app != null) {
            Intent i = pm.getLeanbackLaunchIntentForPackage(item.app.pkg);
            if (i == null) i = pm.getLaunchIntentForPackage(item.app.pkg);
            if (i == null && item.app.ri != null) {
                i = new Intent(Intent.ACTION_MAIN);
                i.setClassName(item.app.ri.activityInfo.packageName, item.app.ri.activityInfo.name);
            }
            if (i != null) start(i);
            else Toast.makeText(this, "Can't launch " + item.app.label, Toast.LENGTH_SHORT).show();
        }
    }

    void triggerSleep() {
        android.util.Log.i("GlassHome", "triggerSleep requested");
        // Ensure accessibility service is prompted if it became inactive
        boolean ok = InactivityWatchdogService.sleepDevice();
        android.util.Log.i("GlassHome", "InactivityWatchdogService.sleepDevice result: " + ok);
        if (!ok) {
            boolean execSuccess = false;
            try {
                Process p = Runtime.getRuntime().exec(new String[]{"input", "keyevent", "223"});
                p.waitFor();
                execSuccess = (p.exitValue() == 0);
            } catch (Exception ignored) {}

            if (!execSuccess) {
                try {
                    Runtime.getRuntime().exec(new String[]{"input", "keyevent", "26"});
                } catch (Exception ignored) {}
            }
            Toast.makeText(this, "Sleep requested (enable Accessibility for instant standby)", Toast.LENGTH_SHORT).show();
        }
    }

    void triggerAssistant() {
        try {
            Intent ai = new Intent(Intent.ACTION_ASSIST);
            ai.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(ai);
        } catch (Exception e) {
            try {
                Intent vi = new Intent(Intent.ACTION_VOICE_COMMAND);
                vi.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(vi);
            } catch (Exception e2) {
                Toast.makeText(this, "Assistant unavailable", Toast.LENGTH_SHORT).show();
            }
        }
    }

    void tuneInput(String inputId, int extraId) {
        android.util.Log.i("GlassHome", "tuneInput requested: id=" + inputId + " extraId=" + extraId);

        // 1. Standard Android TV passthrough tune
        if (inputId != null && !inputId.isEmpty()) {
            try {
                Uri uri = TvContract.buildChannelUriForPassthroughInput(inputId);
                Intent intent = new Intent(Intent.ACTION_VIEW, uri);
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(intent);
                return;
            } catch (Exception e) {
                android.util.Log.w("GlassHome", "Failed to launch via TvContract: " + e.getMessage());
            }
        }

        // 2. Fire OS Kamino fallback
        if (extraId > 0) {
            try {
                Intent intent = new Intent();
                intent.setClassName("com.amazon.tv.inputpreference.service", "com.amazon.tv.inputpreference.service.KaminoInputSwitchService");
                intent.putExtra("inputType", extraId);
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                    startForegroundService(intent);
                } else {
                    startService(intent);
                }
                return;
            } catch (Exception e) {
                android.util.Log.e("GlassHome", "Failed to start KaminoInputSwitchService: " + e.getMessage());
            }
        }

        try {
            // Generic TV input fallback key
            Runtime.getRuntime().exec(new String[]{"input", "keyevent", "178"});
        } catch (Exception ignored) {}
    }

    void start(Intent i) {
        try { i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); startActivity(i); }
        catch (Exception e) { Toast.makeText(this, "Can't open that", Toast.LENGTH_SHORT).show(); }
    }

    // ------------------------------------------------------------------ receivers

    final BroadcastReceiver pkgReceiver = new BroadcastReceiver() {
        public void onReceive(Context c, Intent i) { loadApps(); }
    };

    void registerReceivers() {
        IntentFilter pf = new IntentFilter();
        pf.addAction(Intent.ACTION_PACKAGE_ADDED);
        pf.addAction(Intent.ACTION_PACKAGE_REMOVED);
        pf.addAction(Intent.ACTION_PACKAGE_CHANGED);
        pf.addDataScheme("package");
        reg(pkgReceiver, pf);
    }

    void reg(BroadcastReceiver r, IntentFilter f) {
        try {
            Context.class.getMethod("registerReceiver", BroadcastReceiver.class, IntentFilter.class, int.class)
                    .invoke(this, r, f, 0x2);
        } catch (Exception e) { registerReceiver(r, f); }
    }

    // ------------------------------------------------------------------ helpers & drawables

    static float lerp(float a, float b, float t) { return a + (b - a) * t; }
    static int clamp(int v, int lo, int hi) { return Math.max(lo, Math.min(hi, v)); }
    static float clamp(float v, float lo, float hi) { return Math.max(lo, Math.min(hi, v)); }

    static float[] offset(View v, View ancestor) {
        float x = 0, y = 0;
        while (v != null && v != ancestor) {
            x += v.getLeft(); y += v.getTop();
            v = (View) v.getParent();
        }
        return new float[]{x, y};
    }

    static Bitmap decodeScaled(File f, int maxW) {
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(f.getPath(), o);
            int s = 1;
            while (o.outWidth / (s * 2) >= maxW) s *= 2;
            o = new BitmapFactory.Options();
            o.inSampleSize = s;
            o.inPreferredConfig = Bitmap.Config.RGB_565;
            return BitmapFactory.decodeFile(f.getPath(), o);
        } catch (Throwable t) { return null; }
    }

    static class Spring implements TimeInterpolator {
        public float getInterpolation(float t) { return (float) (1 - Math.exp(-7 * t) * Math.cos(9 * t)); }
    }

    /** Clean selection outline: white border in normal mode, electric cyan in Move Mode. */
    class Glass extends Drawable {
        float radius = px(10);
        final Paint edge = new Paint(Paint.ANTI_ALIAS_FLAG);
        final RectF r = new RectF();
        Glass() {
            edge.setStyle(Paint.Style.STROKE);
            edge.setStrokeWidth(px(2.0f));
        }
        @Override public void draw(Canvas c) {
            r.set(getBounds());
            r.inset(px(1f), px(1f));
            if (reorderMode) {
                edge.setColor(0xFF38BDF8);
                edge.setStrokeWidth(px(2.5f));
            } else {
                edge.setColor(0xFFFFFFFF);
                edge.setStrokeWidth(px(2.0f));
            }
            c.drawRoundRect(r, radius, radius, edge);
        }
        @Override public void setAlpha(int a) { edge.setAlpha(a); }
        @Override public void setColorFilter(ColorFilter cf) { edge.setColorFilter(cf); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    /** Small vector icons for Gemini, Sleep, and HDMI Inputs. */
    class Icon extends Drawable {
        static final int GEMINI = 0, SLEEP = 1, HDMI = 2;
        final int kind;
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        Icon(int k) {
            kind = k;
            p.setColor(Color.WHITE);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(px(1.6f));
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);
        }
        @Override public void draw(Canvas c) {
            float w = getBounds().width(), h = getBounds().height(), u = w / 18f;
            c.save();
            c.translate(getBounds().left, getBounds().top);
            if (kind == GEMINI) {
                // Official Google Gemini 4-point sparkle star
                float cx = 9 * u, cy = 9 * u, R = 7.5f * u;
                Path sp = new Path();
                sp.moveTo(cx, cy - R);
                sp.quadTo(cx, cy, cx + R, cy);
                sp.quadTo(cx, cy, cx, cy + R);
                sp.quadTo(cx, cy, cx - R, cy);
                sp.quadTo(cx, cy, cx, cy - R);
                sp.close();
                Paint pGem = new Paint(p);
                pGem.setStyle(Paint.Style.FILL_AND_STROKE);
                pGem.setColor(0xFF38BDF8);
                c.drawPath(sp, pGem);
                Paint dot = new Paint(p);
                dot.setStyle(Paint.Style.FILL);
                dot.setColor(Color.WHITE);
                c.drawCircle(cx, cy, 1.3f * u, dot);
            } else if (kind == SLEEP) {
                // Universal power / sleep standby icon
                float cx = 9 * u, cy = 9.5f * u, r = 5.2f * u;
                c.drawArc(new RectF(cx - r, cy - r, cx + r, cy + r), -60, 300, false, p);
                c.drawLine(cx, cy - r - 1.8f * u, cx, cy, p);
            } else if (kind == HDMI) {
                // Video display / screen input icon
                float left = 2.5f * u, top = 3.5f * u, right = 15.5f * u, bot = 12.5f * u;
                c.drawRoundRect(new RectF(left, top, right, bot), 1.5f * u, 1.5f * u, p);
                c.drawLine(9 * u, bot, 9 * u, bot + 2.5f * u, p);
                c.drawLine(6 * u, bot + 2.5f * u, 12 * u, bot + 2.5f * u, p);
            }
            c.restore();
        }
        @Override public void setAlpha(int a) { p.setAlpha(a); }
        @Override public void setColorFilter(ColorFilter cf) { p.setColorFilter(cf); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    // ==================================================================
    // WebDAV Photo Streaming, Uncropped Display & Dynamic Ambient Glow
    // ==================================================================

    void loadDefaultAssetWallpaper() {
        try {
            InputStream is = getAssets().open("default_wallpaper.jpg");
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inPreferredConfig = Bitmap.Config.RGB_565;
            Bitmap bm = BitmapFactory.decodeStream(is, null, o);
            is.close();
            if (bm != null) {
                photoA.setImageBitmap(bm);
                photoA.setAlpha(1f);
                if (wallpaperGlowEnabled) {
                    glowA.setImageDrawable(createGlowDrawable(GLOW_COLORS[rng.nextInt(GLOW_COLORS.length)]));
                    glowA.setAlpha(0.45f);
                }
            }
        } catch (Throwable t) {
            android.util.Log.e("GlassHome", "Could not load default asset wallpaper", t);
        }
    }

    void startPhotoRotation() {
        handler.removeCallbacks(photoRotateRunnable);
        if (webdavUrl != null && !webdavUrl.trim().isEmpty() && webdavFolder != null && !webdavFolder.trim().isEmpty()) {
            // Always schedule next rotation first if interval > 0 so transient stalls never permanently kill the loop
            if (webdavRefreshInterval > 0) {
                handler.postDelayed(photoRotateRunnable, webdavRefreshInterval * 1000L);
            }
            final PhotoDatabase pdb = PhotoDatabase.getInstance();
            if (pdb.getPhotoCount() == 0 && !isCrawling) {
                crawlWebdavPhotos();
            } else if (webdavRefreshInterval > 0) {
                rotateToNextPhoto();
            }
        }
    }

    void handleHomePhotoAction() {
        if (webdavUrl == null || webdavUrl.trim().isEmpty() || webdavFolder == null || webdavFolder.trim().isEmpty()) {
            return;
        }
        long now = android.os.SystemClock.elapsedRealtime();

        // 1. Track consecutive Home presses (reset streak after 4s idle)
        if (now - lastHomePressMs > 4000L) {
            consecutiveHomePresses = 0;
        }
        lastHomePressMs = now;
        consecutiveHomePresses++;

        // 2. Refetch WebDAV list only if not fetched within the last 60 seconds
        if (lastWebdavFetchMs == 0L || (now - lastWebdavFetchMs) >= 60000L) {
            if (!isCrawling) {
                android.util.Log.i("GlassHome", "Home pressed: refetching WebDAV photo list.");
                crawlWebdavPhotos();
            }
        } else {
            android.util.Log.i("GlassHome", "Home pressed: skipping WebDAV refetch (cooldown active).");
        }

        // 3. Only on 3rd consecutive Home press (and subsequent presses) advance to next photo
        if (consecutiveHomePresses >= 3) {
            android.util.Log.i("GlassHome", "Home press #" + consecutiveHomePresses + ": advancing to next photo.");
            handler.removeCallbacks(photoRotateRunnable);
            rotateToNextPhoto();
            if (webdavRefreshInterval > 0) {
                handler.postDelayed(photoRotateRunnable, webdavRefreshInterval * 1000L);
            }
        } else {
            android.util.Log.i("GlassHome", "Home press #" + consecutiveHomePresses + " (press " + (3 - consecutiveHomePresses) + " more to skip photo).");
        }
    }

    void stopPhotoRotation() {
        handler.removeCallbacks(photoRotateRunnable);
    }

    void crawlWebdavPhotos() {
        if (isCrawling) return;
        isCrawling = true;
        lastWebdavFetchMs = android.os.SystemClock.elapsedRealtime();
        final boolean hadPhotos = PhotoDatabase.getInstance().getPhotoCount() > 0;
        WebdavCrawler.crawlAsync(this, webdavUrl, webdavFolder, webdavUser, webdavPass, webdavRecursive, new WebdavCrawler.CrawlCallback() {
            @Override
            public void onCrawlComplete(final List<String> photos) {
                isCrawling = false;
                if (photos != null && !photos.isEmpty()) {
                    PhotoDatabase.getInstance().syncPhotos(photos);
                    // Only force an immediate photo switch on initial empty index load
                    if (!hadPhotos) {
                        handler.post(new Runnable() {
                            @Override
                            public void run() {
                                rotateToNextPhoto();
                                if (webdavRefreshInterval > 0) {
                                    handler.removeCallbacks(photoRotateRunnable);
                                    handler.postDelayed(photoRotateRunnable, webdavRefreshInterval * 1000L);
                                }
                            }
                        });
                    }
                }
            }
        });
    }

    void rotateToNextPhoto() {
        if (!visible) return;
        // If media is currently active, halt rotation & downloading
        if (PhotoDatabase.isMediaActive(this)) {
            return;
        }

        final PhotoDatabase pdb = PhotoDatabase.getInstance();
        if (pdb.getPhotoCount() == 0) {
            if (!isCrawling) crawlWebdavPhotos();
            return;
        }

        // Check if cycle completed; trigger background crawl and reset cycle
        if (pdb.isCycleComplete() && !isCrawling) {
            android.util.Log.i("GlassHome", "Photo cycle complete. Triggering background re-index.");
            pdb.resetCycle();
            crawlWebdavPhotos();
        }

        final String nextUrl = pdb.getNextPhotoUrl();
        if (nextUrl == null) return;

        photoExecutor.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    if (PhotoDatabase.isMediaActive(HomeActivity.this)) {
                        return;
                    }

                    String authHeader = null;
                    if (webdavUser != null && !webdavUser.isEmpty()) {
                        String userPass = webdavUser + ":" + (webdavPass != null ? webdavPass : "");
                        authHeader = "Basic " + android.util.Base64.encodeToString(userPass.getBytes("UTF-8"), android.util.Base64.NO_WRAP);
                    }

                    HttpURLConnection conn = (HttpURLConnection) new URL(nextUrl).openConnection();
                    conn.setRequestMethod("GET");
                    if (authHeader != null) conn.setRequestProperty("Authorization", authHeader);
                    conn.setConnectTimeout(8000);
                    conn.setReadTimeout(12000);

                    if (conn.getResponseCode() == 200) {
                        InputStream in = conn.getInputStream();
                        ByteArrayOutputStream baos = new ByteArrayOutputStream();
                        byte[] buf = new byte[8192];
                        int r;
                        while ((r = in.read(buf)) != -1) baos.write(buf, 0, r);
                        in.close();
                        byte[] imgBytes = baos.toByteArray();

                        BitmapFactory.Options o = new BitmapFactory.Options();
                        o.inJustDecodeBounds = true;
                        BitmapFactory.decodeByteArray(imgBytes, 0, imgBytes.length, o);

                        int sample = 1;
                        while (o.outWidth / (sample * 2) >= 1920 && o.outHeight / (sample * 2) >= 1080) {
                            sample *= 2;
                        }

                        o = new BitmapFactory.Options();
                        o.inSampleSize = sample;
                        o.inPreferredConfig = Bitmap.Config.RGB_565;
                        Bitmap decodedBmp = BitmapFactory.decodeByteArray(imgBytes, 0, imgBytes.length, o);

                        if (decodedBmp != null) {
                            try {
                                android.media.ExifInterface exif = new android.media.ExifInterface(new java.io.ByteArrayInputStream(imgBytes));
                                int orientation = exif.getAttributeInt(
                                        android.media.ExifInterface.TAG_ORIENTATION,
                                        android.media.ExifInterface.ORIENTATION_NORMAL);
                                int rotationDegrees = 0;
                                switch (orientation) {
                                    case android.media.ExifInterface.ORIENTATION_ROTATE_90:
                                        rotationDegrees = 90;
                                        break;
                                    case android.media.ExifInterface.ORIENTATION_ROTATE_180:
                                        rotationDegrees = 180;
                                        break;
                                    case android.media.ExifInterface.ORIENTATION_ROTATE_270:
                                        rotationDegrees = 270;
                                        break;
                                }
                                if (rotationDegrees != 0) {
                                    android.graphics.Matrix matrix = new android.graphics.Matrix();
                                    matrix.postRotate(rotationDegrees);
                                    Bitmap rotatedBmp = Bitmap.createBitmap(
                                            decodedBmp, 0, 0, decodedBmp.getWidth(), decodedBmp.getHeight(), matrix, true);
                                    if (rotatedBmp != decodedBmp) {
                                        decodedBmp.recycle();
                                        decodedBmp = rotatedBmp;
                                    }
                                }
                            } catch (Throwable ex) {
                                android.util.Log.w("GlassHome", "Could not parse EXIF orientation", ex);
                            }
                        }

                        final Bitmap bmp = decodedBmp;
                        final int glowColor = GLOW_COLORS[rng.nextInt(GLOW_COLORS.length)];
                        final boolean framed = bmp != null && shouldFramePhoto(bmp);
                        final boolean needsBlur = bmp != null && ("blur".equals(frameBg) || (bmp.getWidth() / (float) Math.max(1, bmp.getHeight())) < 1.15f);
                        final Bitmap blurredBg = (framed && needsBlur) ? createBlurredBackdrop(bmp) : null;

                        if (bmp != null) {
                            handler.post(new Runnable() {
                                @Override
                                public void run() {
                                    crossfadePhoto(bmp, glowColor, framed, blurredBg);
                                }
                            });
                        }
                    }
                    conn.disconnect();
                } catch (Throwable t) {
                    android.util.Log.e("GlassHome", "Failed loading photo: " + nextUrl, t);
                }
            }
        });
    }

    String pickTransitionStyle() {
        String req = (transitionStyle != null) ? transitionStyle.toLowerCase().trim() : "random";
        if (!req.isEmpty() && !req.equals("random") && !req.equals("all")) {
            for (String v : TRANSITION_VARIANTS) {
                if (v.equals(req)) {
                    lastTransitionUsed = v;
                    return v;
                }
            }
        }
        String choice = TRANSITION_VARIANTS[rng.nextInt(TRANSITION_VARIANTS.length)];
        if (TRANSITION_VARIANTS.length > 1 && choice.equals(lastTransitionUsed)) {
            for (int i = 0; i < TRANSITION_VARIANTS.length; i++) {
                if (TRANSITION_VARIANTS[i].equals(lastTransitionUsed)) {
                    choice = TRANSITION_VARIANTS[(i + 1 + rng.nextInt(TRANSITION_VARIANTS.length - 1)) % TRANSITION_VARIANTS.length];
                    break;
                }
            }
        }
        lastTransitionUsed = choice;
        return choice;
    }

    void resetPhotoView(ImageView v) {
        v.animate().cancel();
        v.setTranslationX(0f);
        v.setTranslationY(0f);
        v.setScaleX(1f);
        v.setScaleY(1f);
        v.setRotation(0f);
        v.setRotationX(0f);
        v.setRotationY(0f);
        v.setCameraDistance(8000f * dp);
    }

    boolean shouldFramePhoto(Bitmap bmp) {
        if ("off".equals(photoFrameMode) || "false".equals(photoFrameMode) || "0".equals(photoFrameMode)) return false;
        if ("always".equals(photoFrameMode) || "true".equals(photoFrameMode) || "1".equals(photoFrameMode)) return true;
        if (bmp == null || bmp.getHeight() <= 0) return false;
        float ratio = bmp.getWidth() / (float) bmp.getHeight();
        float target = 16f / 9f;
        return Math.abs(ratio - target) / target > 0.08f;
    }

    Bitmap createBlurredBackdrop(Bitmap src) {
        if (src == null) return null;
        try {
            int tw = 128, th = 72;
            Bitmap small = Bitmap.createScaledBitmap(src, tw, th, true);
            Bitmap out = small.copy(Bitmap.Config.ARGB_8888, true);
            if (small != src && small != out) small.recycle();
            if (out == null) return null;

            int[] pix = new int[tw * th];
            int[] tmp = new int[tw * th];
            out.getPixels(pix, 0, tw, 0, 0, tw, th);

            // Fast 2-pass separable box blur (radius 6)
            int radius = 6;
            int win = radius * 2 + 1;
            for (int pass = 0; pass < 2; pass++) {
                // Horizontal pass
                for (int y = 0; y < th; y++) {
                    int row = y * tw;
                    int rSum = 0, gSum = 0, bSum = 0;
                    for (int dx = -radius; dx <= radius; dx++) {
                        int c = pix[row + clamp(dx, 0, tw - 1)];
                        rSum += (c >> 16) & 0xFF;
                        gSum += (c >> 8) & 0xFF;
                        bSum += c & 0xFF;
                    }
                    for (int x = 0; x < tw; x++) {
                        tmp[row + x] = 0xFF000000 | ((rSum / win) << 16) | ((gSum / win) << 8) | (bSum / win);
                        int rem = pix[row + clamp(x - radius, 0, tw - 1)];
                        int add = pix[row + clamp(x + radius + 1, 0, tw - 1)];
                        rSum += ((add >> 16) & 0xFF) - ((rem >> 16) & 0xFF);
                        gSum += ((add >> 8) & 0xFF) - ((rem >> 8) & 0xFF);
                        bSum += (add & 0xFF) - (rem & 0xFF);
                    }
                }
                // Vertical pass
                for (int x = 0; x < tw; x++) {
                    int rSum = 0, gSum = 0, bSum = 0;
                    for (int dy = -radius; dy <= radius; dy++) {
                        int c = tmp[clamp(dy, 0, th - 1) * tw + x];
                        rSum += (c >> 16) & 0xFF;
                        gSum += (c >> 8) & 0xFF;
                        bSum += c & 0xFF;
                    }
                    for (int y = 0; y < th; y++) {
                        // Gently darken (~62% brightness) so framed photo pops cleanly
                        int r = (int) ((rSum / win) * 0.62f);
                        int g = (int) ((gSum / win) * 0.62f);
                        int b = (int) ((bSum / win) * 0.62f);
                        pix[y * tw + x] = 0xFF000000 | (r << 16) | (g << 8) | b;
                        int rem = tmp[clamp(y - radius, 0, th - 1) * tw + x];
                        int add = tmp[clamp(y + radius + 1, 0, th - 1) * tw + x];
                        rSum += ((add >> 16) & 0xFF) - ((rem >> 16) & 0xFF);
                        gSum += ((add >> 8) & 0xFF) - ((rem >> 8) & 0xFF);
                        bSum += (add & 0xFF) - (rem & 0xFF);
                    }
                }
            }
            out.setPixels(pix, 0, tw, 0, 0, tw, th);
            return out;
        } catch (Throwable t) {
            android.util.Log.w("GlassHome", "createBlurredBackdrop failed", t);
            return null;
        }
    }

    Drawable createGalleryWallDrawable(boolean light) {
        GradientDrawable gd = new GradientDrawable();
        gd.setGradientType(GradientDrawable.RADIAL_GRADIENT);
        gd.setGradientRadius(px(620));
        gd.setGradientCenter(0.5f, 0.46f);
        if (light) {
            gd.setColors(new int[]{0xFFECE9E2, 0xFFD9D4CA, 0xFFC5BFB3});
        } else {
            gd.setColors(new int[]{0xFF282B33, 0xFF17191E, 0xFF0C0D10});
        }
        return gd;
    }

    android.graphics.BitmapShader woodGrainShader, brushedMetalShader, matteGrainShader;

    void ensureFrameTextures() {
        if (woodGrainShader != null && brushedMetalShader != null && matteGrainShader != null) return;
        int sz = 128;
        Random tr = new Random(42L);

        // 1. Wood grain overlay (organic wavy streaks + fine fiber variation)
        Bitmap woodBmp = Bitmap.createBitmap(sz, sz, Bitmap.Config.ARGB_8888);
        int[] wp = new int[sz * sz];
        for (int y = 0; y < sz; y++) {
            double band = Math.sin(y * 0.24) * 0.5 + Math.sin(y * 0.67 + 1.3) * 0.35;
            for (int x = 0; x < sz; x++) {
                double wave = Math.sin((x + Math.sin(y * 0.19) * 8.0) * 0.098 + band * 1.4);
                double grain = Math.sin(y * 1.4 + wave * 2.2) * 0.5 + 0.5;
                int n = tr.nextInt(14) - 7;
                int a = clamp((int) (grain * 38 + 6 + Math.abs(n)), 0, 56);
                int c = (wave > 0) ? Color.argb(a, 255, 225, 190) : Color.argb(a, 20, 10, 4);
                wp[y * sz + x] = c;
            }
        }
        woodBmp.setPixels(wp, 0, sz, 0, 0, sz, sz);
        woodGrainShader = new android.graphics.BitmapShader(woodBmp, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT);

        // 2. Brushed metal overlay (fine horizontal anisotropic streaks)
        Bitmap metalBmp = Bitmap.createBitmap(sz, sz, Bitmap.Config.ARGB_8888);
        int[] mp = new int[sz * sz];
        for (int y = 0; y < sz; y++) {
            int rowBase = tr.nextInt(26) - 13;
            for (int x = 0; x < sz; x++) {
                int streak = rowBase + (tr.nextInt(10) - 5);
                int a = Math.min(42, Math.abs(streak) * 2);
                mp[y * sz + x] = (streak >= 0) ? Color.argb(a, 255, 255, 255) : Color.argb(a, 0, 0, 0);
            }
        }
        metalBmp.setPixels(mp, 0, sz, 0, 0, sz, sz);
        brushedMetalShader = new android.graphics.BitmapShader(metalBmp, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT);

        // 3. Matte paper / linen / plaster grain overlay
        Bitmap paperBmp = Bitmap.createBitmap(sz, sz, Bitmap.Config.ARGB_8888);
        int[] pp = new int[sz * sz];
        for (int y = 0; y < sz; y++) {
            for (int x = 0; x < sz; x++) {
                int weave = ((x & 3) == 0 ? 4 : 0) + ((y & 3) == 0 ? 4 : 0);
                int n = tr.nextInt(18) - 9 + weave - 4;
                int a = Math.min(28, Math.abs(n) * 2);
                pp[y * sz + x] = (n >= 0) ? Color.argb(a, 255, 255, 255) : Color.argb(a, 0, 0, 0);
            }
        }
        paperBmp.setPixels(pp, 0, sz, 0, 0, sz, sz);
        matteGrainShader = new android.graphics.BitmapShader(paperBmp, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT);
    }

    class GalleryFrameDrawable extends Drawable {
        final Bitmap bmp;
        final Bitmap blurredBg;
        final String style, mat;
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Paint texPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Paint bmpPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        final Path path = new Path();
        final RectF photoR = new RectF();
        final RectF matR = new RectF();
        final RectF frameR = new RectF();

        GalleryFrameDrawable(Bitmap bmp, Bitmap blurredBg, String style, String mat) {
            this.bmp = bmp;
            this.blurredBg = blurredBg;
            this.style = style != null ? style : "walnut";
            this.mat = mat != null ? mat : "ivory";
            ensureFrameTextures();
        }

        @Override
        public void draw(Canvas c) {
            int cw = getBounds().width();
            int ch = getBounds().height();
            if (cw <= 0 || ch <= 0 || bmp == null || bmp.isRecycled()) return;

            // 0. Subtle plaster / woven texture across the background wall
            texPaint.setShader(matteGrainShader);
            texPaint.setAlpha(200);
            c.drawRect(0, 0, cw, ch, texPaint);

            float lift = shelfLiftFraction;
            float frameW = px(12 - 2f * lift);
            float matW = "none".equals(mat) ? 0f : px(16 - 4f * lift);
            float outerPadBottom = px(46f * lift); // tight clearance above compact 34dp shelf at ROW_Y=498dp

            // Pin outer frame flush to display edges (0 gap on left, right, top; bottom lifts above shelf)
            frameR.set(0f, 0f, cw, ch - outerPadBottom);
            matR.set(frameR.left + frameW, frameR.top + frameW, frameR.right - frameW, frameR.bottom - frameW);
            photoR.set(matR.left + matW, matR.top + matW, matR.right - matW, matR.bottom - matW);

            // 1. Soft layered drop shadow behind the hung frame
            paint.setStyle(Paint.Style.FILL);
            int[] sAlphas = { 28, 42, 60 };
            float[] sSpread = { px(16), px(9), px(4) };
            float[] sOffsetY = { px(10), px(6), px(3) };
            for (int i = 0; i < sAlphas.length; i++) {
                paint.setColor(Color.argb(sAlphas[i], 0, 0, 0));
                c.drawRect(
                        frameR.left - sSpread[i],
                        frameR.top - sSpread[i] * 0.5f + sOffsetY[i],
                        frameR.right + sSpread[i],
                        frameR.bottom + sSpread[i] * 0.65f + sOffsetY[i],
                        paint);
            }

            // 2. Frame color palette (3D mitered bevel) + texture selection
            int cTop, cLeft, cRight, cBottom, cInnerLip;
            android.graphics.BitmapShader frameTex;
            if ("black".equals(style)) {
                cTop = 0xFF34373D; cLeft = 0xFF282A2F; cRight = 0xFF141518; cBottom = 0xFF0B0C0E; cInnerLip = 0xFF45484F;
                frameTex = matteGrainShader;
            } else if ("charcoal".equals(style)) {
                cTop = 0xFF565B64; cLeft = 0xFF444850; cRight = 0xFF2A2D33; cBottom = 0xFF1D1F24; cInnerLip = 0xFF6B717C;
                frameTex = brushedMetalShader;
            } else if ("white".equals(style)) {
                cTop = 0xFFFFFFFF; cLeft = 0xFFF2F0EA; cRight = 0xFFD2CEC5; cBottom = 0xFFBEB9AF; cInnerLip = 0xFFD8D4CB;
                frameTex = matteGrainShader;
            } else if ("gold".equals(style)) {
                cTop = 0xFFDAB96D; cLeft = 0xFFC29E52; cRight = 0xFF8C6C2F; cBottom = 0xFF694E1D; cInnerLip = 0xFFE6C984;
                frameTex = brushedMetalShader;
            } else if ("silver".equals(style)) {
                cTop = 0xFFD7DCE2; cLeft = 0xFFBDC4CC; cRight = 0xFF88909A; cBottom = 0xFF68707A; cInnerLip = 0xFFE5E9EE;
                frameTex = brushedMetalShader;
            } else if ("bronze".equals(style)) {
                cTop = 0xFF8F6B4A; cLeft = 0xFF75553A; cRight = 0xFF4E3724; cBottom = 0xFF382618; cInnerLip = 0xFFA8805B;
                frameTex = brushedMetalShader;
            } else if ("oak".equals(style)) {
                cTop = 0xFFC59B65; cLeft = 0xFFAD824F; cRight = 0xFF825E36; cBottom = 0xFF644726; cInnerLip = 0xFFD7B07B;
                frameTex = woodGrainShader;
            } else if ("mahogany".equals(style)) {
                cTop = 0xFF7A3832; cLeft = 0xFF612B26; cRight = 0xFF3E1916; cBottom = 0xFF2B100E; cInnerLip = 0xFF944840;
                frameTex = woodGrainShader;
            } else if ("navy".equals(style)) {
                cTop = 0xFF334C70; cLeft = 0xFF263B59; cRight = 0xFF162438; cBottom = 0xFF0E1826; cInnerLip = 0xFF46648E;
                frameTex = matteGrainShader;
            } else {
                // Default: warm walnut wood
                cTop = 0xFF734D33; cLeft = 0xFF5F3E27; cRight = 0xFF3E2718; cBottom = 0xFF2C1B10; cInnerLip = 0xFF8A6042;
                frameTex = woodGrainShader;
            }

            texPaint.setShader(frameTex);
            texPaint.setAlpha(255);

            // Top bevel trapezoid + grain texture
            path.reset();
            path.moveTo(frameR.left, frameR.top); path.lineTo(frameR.right, frameR.top);
            path.lineTo(matR.right, matR.top); path.lineTo(matR.left, matR.top);
            path.close();
            paint.setColor(cTop);
            c.drawPath(path, paint);
            c.drawPath(path, texPaint);

            // Left bevel trapezoid + rotated grain texture
            path.reset();
            path.moveTo(frameR.left, frameR.top); path.lineTo(matR.left, matR.top);
            path.lineTo(matR.left, matR.bottom); path.lineTo(frameR.left, frameR.bottom);
            path.close();
            paint.setColor(cLeft);
            c.drawPath(path, paint);
            c.save(); c.rotate(90f, frameR.left, frameR.top); c.restore();
            c.drawPath(path, texPaint);

            // Right bevel trapezoid + grain texture
            path.reset();
            path.moveTo(frameR.right, frameR.top); path.lineTo(frameR.right, frameR.bottom);
            path.lineTo(matR.right, matR.bottom); path.lineTo(matR.right, matR.top);
            path.close();
            paint.setColor(cRight);
            c.drawPath(path, paint);
            c.drawPath(path, texPaint);

            // Bottom bevel trapezoid + grain texture
            path.reset();
            path.moveTo(matR.left, matR.bottom); path.lineTo(matR.right, matR.bottom);
            path.lineTo(frameR.right, frameR.bottom); path.lineTo(frameR.left, frameR.bottom);
            path.close();
            paint.setColor(cBottom);
            c.drawPath(path, paint);
            c.drawPath(path, texPaint);

            // Subtle outer edge highlight + crisp hairline inner lip
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(px(1f));
            paint.setColor(0x28FFFFFF);
            c.drawRect(frameR, paint);
            paint.setColor(cInnerLip);
            c.drawRect(matR, paint);

            // 3. Mat board with tactile linen/paper grain
            paint.setStyle(Paint.Style.FILL);
            if (matW > 0f) {
                int matColor = "white".equals(mat) ? 0xFFFAF9F6 : ("dark".equals(mat) ? 0xFF1D1E22 : 0xFFF2EFE7);
                int matBevel = "dark".equals(mat) ? 0xFF32343A : 0xFFD9D4C8;
                paint.setColor(matColor);
                c.drawRect(matR, paint);
                texPaint.setShader(matteGrainShader);
                texPaint.setAlpha(255);
                c.drawRect(matR, texPaint);
                // Crisp inner bevel cut around photo window
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(px(1.2f));
                paint.setColor(matBevel);
                c.drawRect(photoR.left - px(0.6f), photoR.top - px(0.6f), photoR.right + px(0.6f), photoR.bottom + px(0.6f), paint);
            }

            // 4. Photo inside mat window (CENTER_CROP so landscape photos fill edge-to-edge cleanly without distortion)
            c.save();
            c.clipRect(photoR);
            float bw = bmp.getWidth();
            float bh = Math.max(1, bmp.getHeight());
            float prW = photoR.width();
            float prH = photoR.height();
            float imgAspect = bw / bh;
            float boxAspect = prW / Math.max(1f, prH);
            if (imgAspect >= 1.15f) {
                // CENTER_CROP source rect
                android.graphics.Rect srcR = new android.graphics.Rect();
                if (imgAspect > boxAspect) {
                    int cropW = Math.round(bh * boxAspect);
                    int sx = Math.round((bw - cropW) * 0.5f);
                    srcR.set(sx, 0, sx + cropW, (int) bh);
                } else {
                    int cropH = Math.round(bw / boxAspect);
                    int sy = Math.round((bh - cropH) * 0.5f);
                    srcR.set(0, sy, (int) bw, sy + cropH);
                }
                c.drawBitmap(bmp, srcR, photoR, bmpPaint);
            } else {
                // Portrait photo: fill side wings inside the mat window with blurred copy of the same photo
                if (blurredBg != null && !blurredBg.isRecycled()) {
                    float bgw = blurredBg.getWidth();
                    float bgh = Math.max(1, blurredBg.getHeight());
                    float bgAspect = bgw / bgh;
                    android.graphics.Rect bgSrc = new android.graphics.Rect();
                    if (bgAspect > boxAspect) {
                        int cw2 = Math.round(bgh * boxAspect);
                        int sx2 = Math.round((bgw - cw2) * 0.5f);
                        bgSrc.set(sx2, 0, sx2 + cw2, (int) bgh);
                    } else {
                        int ch2 = Math.round(bgw / boxAspect);
                        int sy2 = Math.round((bgh - ch2) * 0.5f);
                        bgSrc.set(0, sy2, (int) bgw, sy2 + ch2);
                    }
                    c.drawBitmap(blurredBg, bgSrc, photoR, bmpPaint);
                }
                // Crisp vertical photo floating with soft side shadow over its own blurred wings
                float dh = prH;
                float dw = dh * imgAspect;
                float dx = photoR.left + (prW - dw) * 0.5f;
                RectF pRect = new RectF(dx, photoR.top, dx + dw, photoR.bottom);
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(0x40000000);
                c.drawRect(pRect.left - px(6), pRect.top, pRect.right + px(6), pRect.bottom, paint);
                paint.setColor(0x55000000);
                c.drawRect(pRect.left - px(2), pRect.top, pRect.right + px(2), pRect.bottom, paint);
                c.drawBitmap(bmp, null, pRect, bmpPaint);
                // Crisp subtle seam edges
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(px(1f));
                paint.setColor(0x44FFFFFF);
                c.drawLine(pRect.left, pRect.top, pRect.left, pRect.bottom, paint);
                c.drawLine(pRect.right, pRect.top, pRect.right, pRect.bottom, paint);
            }
            c.restore();

            // 5. Recessed inner edge shadow on top/left of photo window
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(px(2f));
            paint.setColor(0x33000000);
            c.drawLine(photoR.left, photoR.top + px(1), photoR.right, photoR.top + px(1), paint);
            c.drawLine(photoR.left + px(1), photoR.top, photoR.left + px(1), photoR.bottom, paint);
        }

        @Override public void setAlpha(int alpha) {
            paint.setAlpha(alpha);
            texPaint.setAlpha(alpha);
            bmpPaint.setAlpha(alpha);
            invalidateSelf();
        }
        @Override public void setColorFilter(ColorFilter cf) {
            paint.setColorFilter(cf);
            texPaint.setColorFilter(cf);
            bmpPaint.setColorFilter(cf);
            invalidateSelf();
        }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    String pickFrameStyle() {
        String req = (frameStyle != null) ? frameStyle.toLowerCase().trim() : "random";
        if (!req.isEmpty() && !req.equals("random") && !req.equals("all")) {
            for (String s : FRAME_STYLES) {
                if (s.equals(req)) {
                    lastFrameStyleUsed = s;
                    return s;
                }
            }
        }
        String choice = FRAME_STYLES[rng.nextInt(FRAME_STYLES.length)];
        if (FRAME_STYLES.length > 1 && choice.equals(lastFrameStyleUsed)) {
            for (int i = 0; i < FRAME_STYLES.length; i++) {
                if (FRAME_STYLES[i].equals(lastFrameStyleUsed)) {
                    choice = FRAME_STYLES[(i + 1 + rng.nextInt(FRAME_STYLES.length - 1)) % FRAME_STYLES.length];
                    break;
                }
            }
        }
        lastFrameStyleUsed = choice;
        return choice;
    }

    void crossfadePhoto(final Bitmap bmp, final int glowColor, final boolean framed, final Bitmap blurredBg) {
        if (!visible) return;

        final ImageView inPhoto = isBufferAActive ? photoB : photoA;
        final ImageView outPhoto = isBufferAActive ? photoA : photoB;
        final ImageView inGlow = isBufferAActive ? glowB : glowA;
        final ImageView outGlow = isBufferAActive ? glowA : glowB;
        isBufferAActive = !isBufferAActive;

        // Cancel any in-flight animations and reset incoming view transforms cleanly
        inPhoto.animate().cancel();
        outPhoto.animate().cancel();
        inGlow.animate().cancel();
        outGlow.animate().cancel();

        resetPhotoView(inPhoto);
        String chosenFrame = "";
        if (framed) {
            chosenFrame = pickFrameStyle();
            inPhoto.setImageDrawable(new GalleryFrameDrawable(bmp, blurredBg, chosenFrame, frameMat));
        } else {
            inPhoto.setImageBitmap(bmp);
        }
        inPhoto.setAlpha(0f);

        final float targetGlowAlpha;
        if (framed && "blur".equals(frameBg) && blurredBg != null) {
            inGlow.setImageBitmap(blurredBg);
            targetGlowAlpha = 1f;
        } else if (framed && "gallery_light".equals(frameBg)) {
            inGlow.setImageDrawable(createGalleryWallDrawable(true));
            targetGlowAlpha = 1f;
        } else if (framed && "gallery_dark".equals(frameBg)) {
            inGlow.setImageDrawable(createGalleryWallDrawable(false));
            targetGlowAlpha = 1f;
        } else if (wallpaperGlowEnabled) {
            inGlow.setImageDrawable(createGlowDrawable(glowColor));
            targetGlowAlpha = 0.45f;
        } else {
            inGlow.setImageDrawable(null);
            targetGlowAlpha = 0f;
        }
        inGlow.setAlpha(0f);

        final String style = pickTransitionStyle();
        final int dur = Math.max(300, Math.min(4000, transitionDurationMs));
        final float w = root.getWidth() > 0 ? root.getWidth() : px(960);
        final float h = root.getHeight() > 0 ? root.getHeight() : px(540);
        android.view.animation.Interpolator ease = new DecelerateInterpolator(1.3f);

        android.util.Log.i("GlassHome", "Transition: " + style + " (" + dur + "ms) framed=" + framed
                + (framed ? (" frame=" + chosenFrame) : "")
                + " ratio=" + String.format("%.2f", bmp.getWidth() / (float) Math.max(1, bmp.getHeight())));

        if ("zoom_in".equals(style)) {
            inPhoto.setScaleX(0.93f);
            inPhoto.setScaleY(0.93f);
            inPhoto.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(dur).setInterpolator(ease).start();
            outPhoto.animate().alpha(0f).scaleX(1.05f).scaleY(1.05f).setDuration(dur).setInterpolator(ease).start();
        } else if ("zoom_out".equals(style)) {
            inPhoto.setScaleX(1.08f);
            inPhoto.setScaleY(1.08f);
            inPhoto.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(dur).setInterpolator(ease).start();
            outPhoto.animate().alpha(0f).scaleX(0.96f).scaleY(0.96f).setDuration(dur).setInterpolator(ease).start();
        } else if ("slide_left".equals(style)) {
            inPhoto.setTranslationX(w * 0.06f);
            inPhoto.animate().alpha(1f).translationX(0f).setDuration(dur).setInterpolator(ease).start();
            outPhoto.animate().alpha(0f).translationX(-w * 0.04f).setDuration(dur).setInterpolator(ease).start();
        } else if ("slide_right".equals(style)) {
            inPhoto.setTranslationX(-w * 0.06f);
            inPhoto.animate().alpha(1f).translationX(0f).setDuration(dur).setInterpolator(ease).start();
            outPhoto.animate().alpha(0f).translationX(w * 0.04f).setDuration(dur).setInterpolator(ease).start();
        } else if ("slide_up".equals(style)) {
            inPhoto.setTranslationY(h * 0.05f);
            inPhoto.animate().alpha(1f).translationY(0f).setDuration(dur).setInterpolator(ease).start();
            outPhoto.animate().alpha(0f).translationY(-h * 0.03f).setDuration(dur).setInterpolator(ease).start();
        } else if ("slide_down".equals(style)) {
            inPhoto.setTranslationY(-h * 0.05f);
            inPhoto.animate().alpha(1f).translationY(0f).setDuration(dur).setInterpolator(ease).start();
            outPhoto.animate().alpha(0f).translationY(h * 0.03f).setDuration(dur).setInterpolator(ease).start();
        } else if ("push_left".equals(style)) {
            inPhoto.setAlpha(1f);
            inPhoto.setTranslationX(w);
            inPhoto.animate().translationX(0f).setDuration(dur).setInterpolator(ease).start();
            outPhoto.animate().translationX(-w * 0.30f).alpha(0f).setDuration(dur).setInterpolator(ease).start();
        } else if ("push_right".equals(style)) {
            inPhoto.setAlpha(1f);
            inPhoto.setTranslationX(-w);
            inPhoto.animate().translationX(0f).setDuration(dur).setInterpolator(ease).start();
            outPhoto.animate().translationX(w * 0.30f).alpha(0f).setDuration(dur).setInterpolator(ease).start();
        } else if ("push_up".equals(style)) {
            inPhoto.setAlpha(1f);
            inPhoto.setTranslationY(h);
            inPhoto.animate().translationY(0f).setDuration(dur).setInterpolator(ease).start();
            outPhoto.animate().translationY(-h * 0.25f).alpha(0f).setDuration(dur).setInterpolator(ease).start();
        } else if ("push_down".equals(style)) {
            inPhoto.setAlpha(1f);
            inPhoto.setTranslationY(-h);
            inPhoto.animate().translationY(0f).setDuration(dur).setInterpolator(ease).start();
            outPhoto.animate().translationY(h * 0.25f).alpha(0f).setDuration(dur).setInterpolator(ease).start();
        } else if ("flip_y".equals(style)) {
            int half = dur / 2;
            outPhoto.animate().rotationY(75f).alpha(0f).setDuration(half).setInterpolator(ease).start();
            inPhoto.setRotationY(-75f);
            inPhoto.animate().rotationY(0f).alpha(1f).setStartDelay(half / 2).setDuration(dur - half / 2).setInterpolator(ease).start();
        } else if ("flip_x".equals(style)) {
            int half = dur / 2;
            outPhoto.animate().rotationX(-65f).alpha(0f).setDuration(half).setInterpolator(ease).start();
            inPhoto.setRotationX(65f);
            inPhoto.animate().rotationX(0f).alpha(1f).setStartDelay(half / 2).setDuration(dur - half / 2).setInterpolator(ease).start();
        } else if ("swirl_zoom".equals(style)) {
            float dir = rng.nextBoolean() ? 1f : -1f;
            inPhoto.setScaleX(1.12f);
            inPhoto.setScaleY(1.12f);
            inPhoto.setRotation(dir * 5f);
            inPhoto.animate().alpha(1f).scaleX(1f).scaleY(1f).rotation(0f).setDuration(dur).setInterpolator(ease).start();
            outPhoto.animate().alpha(0f).scaleX(0.94f).scaleY(0.94f).rotation(-dir * 4f).setDuration(dur).setInterpolator(ease).start();
        } else if ("diag_tl_br".equals(style)) {
            inPhoto.setTranslationX(-w * 0.06f);
            inPhoto.setTranslationY(-h * 0.05f);
            inPhoto.setScaleX(1.06f);
            inPhoto.setScaleY(1.06f);
            inPhoto.animate().alpha(1f).translationX(0f).translationY(0f).scaleX(1f).scaleY(1f).setDuration(dur).setInterpolator(ease).start();
            outPhoto.animate().alpha(0f).translationX(w * 0.04f).translationY(h * 0.03f).setDuration(dur).setInterpolator(ease).start();
        } else if ("diag_tr_bl".equals(style)) {
            inPhoto.setTranslationX(w * 0.06f);
            inPhoto.setTranslationY(-h * 0.05f);
            inPhoto.setScaleX(1.06f);
            inPhoto.setScaleY(1.06f);
            inPhoto.animate().alpha(1f).translationX(0f).translationY(0f).scaleX(1f).scaleY(1f).setDuration(dur).setInterpolator(ease).start();
            outPhoto.animate().alpha(0f).translationX(-w * 0.04f).translationY(h * 0.03f).setDuration(dur).setInterpolator(ease).start();
        } else if ("depth_pop".equals(style)) {
            inPhoto.setScaleX(0.88f);
            inPhoto.setScaleY(0.88f);
            inPhoto.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(dur).setInterpolator(new OvershootInterpolator(0.6f)).start();
            outPhoto.animate().alpha(0f).scaleX(1.10f).scaleY(1.10f).setDuration(dur).setInterpolator(ease).start();
        } else if ("fade_scale_hold".equals(style)) {
            int delay = (int) (dur * 0.2f);
            inPhoto.setScaleX(1.04f);
            inPhoto.setScaleY(1.04f);
            outPhoto.animate().alpha(0f).scaleX(1.08f).scaleY(1.08f).setDuration(dur).setInterpolator(ease).start();
            inPhoto.animate().alpha(1f).scaleX(1f).scaleY(1f).setStartDelay(delay).setDuration(dur - delay).setInterpolator(ease).start();
        } else if ("fade_black".equals(style)) {
            int outMs = (int) (dur * 0.42f);
            int delayMs = (int) (dur * 0.50f);
            int inMs = Math.max(200, dur - delayMs);
            outPhoto.animate().alpha(0f).setDuration(outMs).setInterpolator(ease).start();
            inPhoto.animate().alpha(1f).setStartDelay(delayMs).setDuration(inMs).setInterpolator(ease).start();
            if (targetGlowAlpha > 0f || outGlow.getAlpha() > 0f) {
                outGlow.animate().alpha(0f).setDuration(outMs).setInterpolator(ease).start();
                inGlow.animate().alpha(targetGlowAlpha).setStartDelay(delayMs).setDuration(inMs).setInterpolator(ease).start();
            }
            return;
        } else if ("ken_burns".equals(style)) {
            long panMs = Math.max(dur, webdavRefreshInterval * 1000L);
            float dirX = rng.nextBoolean() ? 1f : -1f;
            float dirY = rng.nextBoolean() ? 1f : -1f;
            inPhoto.setScaleX(1.06f);
            inPhoto.setScaleY(1.06f);
            inPhoto.setTranslationX(-dirX * w * 0.015f);
            inPhoto.setTranslationY(-dirY * h * 0.012f);
            inPhoto.animate()
                    .alpha(1f)
                    .setDuration(dur)
                    .setInterpolator(ease)
                    .withEndAction(new Runnable() {
                        @Override
                        public void run() {
                            inPhoto.animate()
                                    .scaleX(1.0f)
                                    .scaleY(1.0f)
                                    .translationX(dirX * w * 0.015f)
                                    .translationY(dirY * h * 0.012f)
                                    .setDuration(Math.max(1000L, panMs - dur))
                                    .setInterpolator(new android.view.animation.LinearInterpolator())
                                    .start();
                        }
                    })
                    .start();
            outPhoto.animate().alpha(0f).setDuration(dur).setInterpolator(ease).start();
        } else {
            // Classic smooth crossfade
            inPhoto.animate().alpha(1f).setDuration(dur).setInterpolator(ease).start();
            outPhoto.animate().alpha(0f).setDuration(dur).setInterpolator(ease).start();
        }

        if (targetGlowAlpha > 0f || outGlow.getAlpha() > 0f) {
            inGlow.animate().alpha(targetGlowAlpha).setDuration(dur).setInterpolator(ease).start();
            outGlow.animate().alpha(0f).setDuration(dur).setInterpolator(ease).start();
        }
    }

    Drawable createGlowDrawable(int color) {
        GradientDrawable gd = new GradientDrawable();
        gd.setGradientType(GradientDrawable.RADIAL_GRADIENT);
        gd.setGradientRadius(px(540));
        gd.setGradientCenter(0.5f, 0.45f);
        int cCore = Color.argb(190, Color.red(color), Color.green(color), Color.blue(color));
        int cMid = Color.argb(90, Color.red(color), Color.green(color), Color.blue(color));
        int cOuter = Color.argb(0, Color.red(color), Color.green(color), Color.blue(color));
        gd.setColors(new int[]{cCore, cMid, cOuter});
        return gd;
    }
}
