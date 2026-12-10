package com.novahub.overlay;

import android.animation.ValueAnimator;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.Icon;
import android.hardware.display.DisplayManager;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.Settings;
import android.util.Base64;
import android.util.DisplayMetrics;
import android.view.Display;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;

/**
 * Ekranın üstünde yüzen NOVA Hub penceresi.
 * Kapalıyken sadece kaplan simgesi kadar küçük bir pencere (sürüklenebilir),
 * açıkken tam ekran şeffaf bir pencere (menü + sayfalar HTML ile çizilir).
 */
public class OverlayService extends Service {

    static volatile boolean running = false;
    static final String CH = "nova_overlay";
    static final String ACT_STOP = "com.novahub.overlay.STOP";
    static final String ACT_TOGGLE = "com.novahub.overlay.TOGGLE";
    private boolean userHidden = false;
    static final int ORB = 58;   // dp
    static final int PAD = 12;   // dp (simge çevresindeki boşluk = ekran kenar payı)

    static volatile OverlayService inst;
    static void deliverImage(String d) {
        OverlayService i = inst;
        if (i != null) i.js("window.__imgPicked&&__imgPicked(" + JSONObject.quote(d == null ? "" : d) + ")");
    }

    private boolean hidden = false;
    private View edgeView;
    private boolean edgeOn = false;

    private void updateEdge() {
        boolean show = edgeOn && !expanded && !hidden && root != null;
        if (!show) {
            if (edgeView != null) {
                try {
                    wm.removeView(edgeView);
                } catch (Exception ignored) {
                }
                edgeView = null;
            }
            return;
        }
        final boolean left = !"right".equals(side);
        WindowManager.LayoutParams p = new WindowManager.LayoutParams(
                px(16), Math.max(px(200), sh / 2),
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        p.gravity = Gravity.TOP | (left ? Gravity.START : Gravity.END);
        p.x = 0;
        p.y = sh / 4;
        if (edgeView == null) {
            View v = new View(this);
            final float[] st = new float[]{0, 0};
            final boolean[] fired = new boolean[]{false};
            v.setOnTouchListener((view, ev) -> {
                int a = ev.getActionMasked();
                if (a == MotionEvent.ACTION_DOWN) {
                    st[0] = ev.getRawX();
                    st[1] = ev.getRawY();
                    fired[0] = false;
                    return true;
                }
                if (a == MotionEvent.ACTION_MOVE && !fired[0]) {
                    boolean l = !"right".equals(side);
                    float dx = l ? ev.getRawX() - st[0] : st[0] - ev.getRawX();
                    if (dx > px(36) && Math.abs(ev.getRawY() - st[1]) < px(90)) {
                        fired[0] = true;
                        js("window.__edgeOpen&&__edgeOpen()");
                    }
                }
                return true;
            });
            edgeView = v;
            try {
                wm.addView(v, p);
            } catch (Exception e) {
                edgeView = null;
            }
        } else {
            try {
                wm.updateViewLayout(edgeView, p);
            } catch (Exception ignored) {
            }
        }
    }

    private boolean pageReady = false;
    static volatile String pendingShare = null;

    static void deliverShared(String t) {
        pendingShare = t;
        OverlayService i = inst;
        if (i != null && i.pageReady) i.flushShare();
    }

    private void flushShare() {
        String t = pendingShare;
        if (t == null) return;
        pendingShare = null;
        js("window.__shared&&__shared(" + JSONObject.quote(t) + ")");
    }

    static void deliverRestore(String d) {
        OverlayService i = inst;
        if (i != null) i.js("window.__restore&&__restore(" + JSONObject.quote(d == null ? "" : d) + ")");
    }

    private void launchPick(String mode) {
        try {
            if (!hidden && root != null) {
                wm.removeView(root);
                hidden = true;
                updateEdge();
            }
            Intent i = new Intent(OverlayService.this, PickActivity.class);
            i.putExtra("mode", mode);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Exception ignored) {
        }
    }

    static void pickDone() {
        final OverlayService i = inst;
        if (i == null) return;
        i.ui.post(() -> {
            if (i.hidden && !i.userHidden && i.root != null) {
                try { i.wm.addView(i.root, i.lp); } catch (Exception ignored) { }
                i.hidden = false;
                i.updateEdge();
            }
        });
    }

    private WindowManager wm;
    private Root root;
    private WebView web;
    private WindowManager.LayoutParams lp;
    private SharedPreferences sp;
    private final Handler ui = new Handler(Looper.getMainLooper());

    private float dens = 1f;
    private int sw, sh, statusH, navH;
    private boolean expanded = false;
    private long expandedAt = 0;
    private String side = "left";
    private int orbYdp = 80;

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACT_STOP.equals(intent.getAction())) {
            getSharedPreferences("nova", MODE_PRIVATE).edit().putBoolean("enabled", false).apply();
            stopSelf();
            return START_NOT_STICKY;
        }
        if (intent != null && ACT_TOGGLE.equals(intent.getAction()) && root != null) {
            toggleVisible();
        }
        getSharedPreferences("nova", MODE_PRIVATE).edit().putBoolean("enabled", true).apply();
        startFg();
        if (!Settings.canDrawOverlays(this)) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (root == null) setup();
        running = true;
        return START_STICKY;
    }

    private void toggleVisible() {
        try {
            if (!userHidden) {
                if (expanded) setExp(false);
                if (!hidden) {
                    wm.removeView(root);
                    hidden = true;
                }
                userHidden = true;
            } else {
                if (hidden) {
                    wm.addView(root, lp);
                    hidden = false;
                }
                userHidden = false;
            }
            updateEdge();
        } catch (Exception ignored) {
        }
    }

    private void startFg() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        NotificationChannel ch = new NotificationChannel(CH, "NOVA Hub", NotificationManager.IMPORTANCE_LOW);
        nm.createNotificationChannel(ch);

        Intent open = new Intent(this, MainActivity.class);
        PendingIntent openPi = PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_IMMUTABLE);
        Intent stop = new Intent(this, OverlayService.class).setAction(ACT_STOP);
        PendingIntent stopPi = PendingIntent.getService(this, 1, stop, PendingIntent.FLAG_IMMUTABLE);

        Notification.Action kapat = new Notification.Action.Builder(
                Icon.createWithResource(this, R.drawable.ic_stat), "Kapat", stopPi).build();
        Intent tg = new Intent(this, OverlayService.class).setAction(ACT_TOGGLE);
        PendingIntent tgPi = PendingIntent.getService(this, 2, tg, PendingIntent.FLAG_IMMUTABLE);
        Notification.Action gizle = new Notification.Action.Builder(
                Icon.createWithResource(this, R.drawable.ic_stat), userHidden ? "Simgeyi göster" : "Simgeyi gizle", tgPi).build();

        Notification n = new Notification.Builder(this, CH)
                .setSmallIcon(R.drawable.ic_stat)
                .setContentTitle("NOVA Hub çalışıyor")
                .setContentText(userHidden ? "Simge gizli · bildirimden göster" : "Yüzen simge aktif")
                .setContentIntent(openPi)
                .addAction(gizle)
                .addAction(kapat)
                .setOngoing(true)
                .build();
        startForeground(1, n);
    }

    private int px(float dp) {
        return Math.round(dp * dens);
    }

    private void readScreen() {
        dens = getResources().getDisplayMetrics().density;
        DisplayManager dm = (DisplayManager) getSystemService(Context.DISPLAY_SERVICE);
        Display d = dm.getDisplay(Display.DEFAULT_DISPLAY);
        DisplayMetrics m = new DisplayMetrics();
        d.getRealMetrics(m);
        sw = m.widthPixels;
        sh = m.heightPixels;
        int id = getResources().getIdentifier("status_bar_height", "dimen", "android");
        statusH = id > 0 ? getResources().getDimensionPixelSize(id) : px(24);
        int nid = getResources().getIdentifier("navigation_bar_height", "dimen", "android");
        navH = nid > 0 ? getResources().getDimensionPixelSize(nid) : px(0);
    }

    private void setup() {
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        sp = getSharedPreferences("nova", MODE_PRIVATE);
        readScreen();
        side = sp.getString("side", "left");
        orbYdp = sp.getInt("y", 80);
        edgeOn = sp.getBoolean("edge", false);

        root = new Root(this);
        web = new WebView(this);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        web.setBackgroundColor(Color.TRANSPARENT);
        web.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        inst = this;
        web.addJavascriptInterface(new Bridge(), "Android");
        web.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
                Uri u = r.getUrl();
                if ("appassets.androidplatform.net".equals(u.getHost())) {
                    String p = u.getPath();
                    if (p == null || p.equals("/")) p = "/index.html";
                    try {
                        InputStream in = getAssets().open(p.substring(1));
                        return new WebResourceResponse(mime(p), "utf-8", in);
                    } catch (IOException e) {
                        return new WebResourceResponse("text/plain", "utf-8", 404, "Not Found",
                                new HashMap<String, String>(), new ByteArrayInputStream(new byte[0]));
                    }
                }
                return null;
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                return true; // sayfa içi gezinmeyi engelle, linkler köprü ile açılır
            }

            @Override
            public void onPageFinished(WebView v, String url) {
                pushState();
                pageReady = true;
                flushShare();
            }
        });
        root.addView(web, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        int size = px(ORB + 2 * PAD);
        lp = new WindowManager.LayoutParams(size, size,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        setCollapsedPos();
        wm.addView(root, lp);

        web.loadUrl("https://appassets.androidplatform.net/index.html");
    }

    private static String mime(String p) {
        String l = p.toLowerCase(Locale.ROOT);
        if (l.endsWith(".html")) return "text/html";
        if (l.endsWith(".js")) return "application/javascript";
        if (l.endsWith(".css")) return "text/css";
        if (l.endsWith(".png")) return "image/png";
        if (l.endsWith(".json")) return "application/json";
        return "application/octet-stream";
    }

    // ---------- konum ----------
    private int clampWinY(int y) {
        int min = px(26 - PAD);
        int max = sh - navH - px(ORB + 12 + PAD);
        if (max < min) max = min;
        return Math.max(min, Math.min(max, y));
    }

    private void setCollapsedPos() {
        lp.x = "right".equals(side) ? sw - lp.width : 0;
        lp.y = clampWinY(px(orbYdp - PAD));
        orbYdp = Math.round((lp.y + px(PAD)) / dens);
    }

    private void saveState() {
        sp.edit().putString("side", side).putInt("y", orbYdp).apply();
    }

    private void pushState() {
        int st = Math.round(statusH / dens);
        int sb = Math.round(navH / dens);
        js("window.__native&&__native('" + side + "'," + orbYdp + "," + expanded + "," + st + "," + sb + ")");
        ui.post(this::updateEdge);
    }

    private void js(final String code) {
        ui.post(() -> {
            if (web != null) web.evaluateJavascript(code, null);
        });
    }

    private void setExp(boolean e) {
        if (root == null) return;
        if (e == expanded) {
            pushState();
            return;
        }
        expanded = e;
        if (e) {
            expandedAt = System.currentTimeMillis();
            lp.width = sw;
            lp.height = sh;
            lp.x = 0;
            lp.y = 0;
            lp.flags &= ~WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
            lp.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN;
        } else {
            InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (imm != null) imm.hideSoftInputFromWindow(root.getWindowToken(), 0);
            int size = px(ORB + 2 * PAD);
            lp.width = size;
            lp.height = size;
            lp.flags |= WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
            setCollapsedPos();
        }
        wm.updateViewLayout(root, lp);
        if (e) web.requestFocus();
        pushState();
    }

    @Override
    public void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        if (root == null) return;
        readScreen();
        if (expanded) {
            lp.width = sw;
            lp.height = sh;
        } else {
            setCollapsedPos();
        }
        wm.updateViewLayout(root, lp);
        pushState();
    }

    @Override
    public void onDestroy() {
        running = false;
        inst = null;
        edgeOn = false;
        updateEdge();
        try {
            if (root != null && !hidden) wm.removeView(root);
        } catch (Exception ignored) {
        }
        if (web != null) {
            web.destroy();
            web = null;
        }
        root = null;
        stopForeground(true);
        super.onDestroy();
    }

    // ---------- kök görünüm: kapalıyken sürükleme + geri tuşu ----------
    private class Root extends FrameLayout {
        float sx, sy;
        int lx, ly;
        boolean drag;
        final int slop;

        Root(Context c) {
            super(c);
            slop = ViewConfiguration.get(c).getScaledTouchSlop();
        }

        @Override
        public boolean onInterceptTouchEvent(MotionEvent e) {
            if (expanded) return false;
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    sx = e.getRawX();
                    sy = e.getRawY();
                    lx = lp.x;
                    ly = lp.y;
                    drag = false;
                    break;
                case MotionEvent.ACTION_MOVE:
                    if (!drag && Math.hypot(e.getRawX() - sx, e.getRawY() - sy) > slop * 1.2) drag = true;
                    break;
                default:
                    break;
            }
            return drag;
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            if (expanded || !drag) return false;
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_MOVE:
                    lp.x = lx + Math.round(e.getRawX() - sx);
                    lp.y = clampWinY(ly + Math.round(e.getRawY() - sy));
                    wm.updateViewLayout(this, lp);
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    drag = false;
                    snap();
                    break;
                default:
                    break;
            }
            return true;
        }

        @Override
        public boolean dispatchKeyEvent(KeyEvent e) {
            if (expanded && e.getKeyCode() == KeyEvent.KEYCODE_BACK) {
                if (e.getAction() == KeyEvent.ACTION_UP) js("window.__back&&__back()");
                return true;
            }
            return super.dispatchKeyEvent(e);
        }

        @Override
        public void onWindowFocusChanged(boolean has) {
            super.onWindowFocusChanged(has);
            if (!has && expanded && System.currentTimeMillis() - expandedAt > 800) {
                js("window.__collapse&&__collapse()");
            }
        }
    }

    private void snap() {
        int cx = lp.x + lp.width / 2;
        side = cx < sw / 2 ? "left" : "right";
        final int tx = "left".equals(side) ? 0 : sw - lp.width;
        orbYdp = Math.round((lp.y + px(PAD)) / dens);
        saveState();
        ValueAnimator va = ValueAnimator.ofInt(lp.x, tx);
        va.setDuration(200);
        va.addUpdateListener(a -> {
            if (root == null) return;
            lp.x = (Integer) a.getAnimatedValue();
            try {
                wm.updateViewLayout(root, lp);
            } catch (Exception ignored) {
            }
        });
        va.start();
        ui.postDelayed(this::pushState, 230);
    }

    // ---------- HTML köprüsü ----------
    private class Bridge {

        @JavascriptInterface
        public boolean batteryOk() {
            try {
                android.os.PowerManager pm = (android.os.PowerManager) getSystemService(POWER_SERVICE);
                return pm.isIgnoringBatteryOptimizations(getPackageName());
            } catch (Exception e) {
                return false;
            }
        }

        @JavascriptInterface
        public void batteryOpt() {
            ui.post(() -> {
                try {
                    Intent i;
                    if (!batteryOk()) {
                        i = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                                Uri.parse("package:" + getPackageName()));
                    } else {
                        i = new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS);
                    }
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(i);
                } catch (Exception e) {
                    Toast.makeText(OverlayService.this, "Ayar açılamadı", Toast.LENGTH_SHORT).show();
                }
            });
        }

        @JavascriptInterface
        public void autostart() {
            ui.post(() -> {
                try {
                    Intent i = new Intent();
                    i.setClassName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity");
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(i);
                } catch (Exception e) {
                    try {
                        Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.parse("package:" + getPackageName()));
                        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                        startActivity(i);
                    } catch (Exception ignored) {
                    }
                }
            });
        }

        @JavascriptInterface
        public void hideOverlay() {
            ui.post(() -> {
                if (!userHidden) {
                    toggleVisible();
                    startFg();
                }
            });
        }

        @JavascriptInterface
        public void setEdge(final boolean on) {
            ui.post(() -> {
                edgeOn = on;
                sp.edit().putBoolean("edge", on).apply();
                updateEdge();
            });
        }

        @JavascriptInterface
        public void pickImage() {
            ui.post(() -> launchPick("image"));
        }

        @JavascriptInterface
        public void pickBackup() {
            ui.post(() -> launchPick("backup"));
        }

        @JavascriptInterface
        public void clearClip(final String txt) {
            ui.post(() -> {
                try {
                    ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                    if (cm == null) return;
                    boolean same = true;
                    try {
                        if (cm.hasPrimaryClip() && cm.getPrimaryClip().getItemCount() > 0) {
                            CharSequence c = cm.getPrimaryClip().getItemAt(0).coerceToText(OverlayService.this);
                            same = c != null && c.toString().equals(txt);
                        }
                    } catch (Exception ignored) {
                    }
                    if (!same) return;
                    if (Build.VERSION.SDK_INT >= 28) cm.clearPrimaryClip();
                    else cm.setPrimaryClip(ClipData.newPlainText("", ""));
                } catch (Exception ignored) {
                }
            });
        }

        @JavascriptInterface
        public boolean backup(String json) {
            return Backup.write(OverlayService.this, json);
        }

        @JavascriptInterface
        public boolean bioAvailable() {
            return Bio.available(OverlayService.this);
        }

        @JavascriptInterface
        public void bioSave(final String pin) {
            ui.post(() -> Bio.save(OverlayService.this, pin, new Bio.Cb() {
                public void ok(String p) {
                    Toast.makeText(OverlayService.this, "Parmak izi kaydedildi", Toast.LENGTH_SHORT).show();
                }

                public void fail() {
                    js("window.__bioFail&&__bioFail()");
                }
            }));
        }

        @JavascriptInterface
        public void bioGet() {
            ui.post(() -> Bio.get(OverlayService.this, new Bio.Cb() {
                public void ok(String p) {
                    js("window.__bioPin&&__bioPin(" + JSONObject.quote(p) + ")");
                }

                public void fail() {
                    js("window.__bioFail&&__bioFail()");
                }
            }));
        }

        @JavascriptInterface
        public void bioClear() {
            Bio.clear(OverlayService.this);
        }

        @JavascriptInterface
        public void setExpanded(final boolean e) {
            ui.post(() -> setExp(e));
        }

        @JavascriptInterface
        public void savePos(final String s, final int y) {
            ui.post(() -> {
                side = "right".equals(s) ? "right" : "left";
                orbYdp = y;
                saveState();
            });
        }

        @JavascriptInterface
        public void openApp(final String pkg) {
            ui.post(() -> {
                try {
                    Intent i = getPackageManager().getLaunchIntentForPackage(pkg);
                    if (i == null) {
                        Toast.makeText(OverlayService.this, "Uygulama bulunamadı: " + pkg, Toast.LENGTH_SHORT).show();
                        return;
                    }
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
                    startActivity(i);
                } catch (Exception ex) {
                    Toast.makeText(OverlayService.this, "Açılamadı: " + ex.getMessage(), Toast.LENGTH_SHORT).show();
                }
            });
        }

        @JavascriptInterface
        public void openUrl(final String url) {
            ui.post(() -> {
                try {
                    String act = Intent.ACTION_VIEW;
                    if (url.startsWith("sms:") || url.startsWith("smsto:")) act = Intent.ACTION_SENDTO;
                    else if (url.startsWith("tel:")) act = Intent.ACTION_DIAL;
                    Intent i = new Intent(act, Uri.parse(url));
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(i);
                } catch (Exception ex) {
                    Toast.makeText(OverlayService.this, "Link açılamadı", Toast.LENGTH_SHORT).show();
                }
            });
        }

        @JavascriptInterface
        public void copy(final String text) {
            ui.post(() -> {
                ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("nova", text));
            });
        }

        @JavascriptInterface
        public String paste() {
            try {
                ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                if (cm != null && cm.hasPrimaryClip() && cm.getPrimaryClip().getItemCount() > 0) {
                    CharSequence t = cm.getPrimaryClip().getItemAt(0).coerceToText(OverlayService.this);
                    return t == null ? "" : t.toString();
                }
            } catch (Exception ignored) {
            }
            return "";
        }

        @JavascriptInterface
        public String apps() {
            try {
                PackageManager pm = getPackageManager();
                Intent main = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
                List<ResolveInfo> l = pm.queryIntentActivities(main, 0);
                List<String[]> rows = new ArrayList<>();
                for (ResolveInfo ri : l) {
                    String pkg = ri.activityInfo.packageName;
                    if (pkg.equals(getPackageName())) continue;
                    rows.add(new String[]{String.valueOf(ri.loadLabel(pm)), pkg});
                }
                Collections.sort(rows, (a, b) -> a[0].compareToIgnoreCase(b[0]));
                JSONArray arr = new JSONArray();
                for (String[] r : rows) {
                    JSONObject o = new JSONObject();
                    o.put("n", r[0]);
                    o.put("p", r[1]);
                    arr.put(o);
                }
                return arr.toString();
            } catch (Exception e) {
                return "[]";
            }
        }

        @JavascriptInterface
        public String appIcon(String pkg) {
            try {
                Drawable d = getPackageManager().getApplicationIcon(pkg);
                Bitmap b = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888);
                Canvas c = new Canvas(b);
                d.setBounds(0, 0, 96, 96);
                d.draw(c);
                ByteArrayOutputStream bo = new ByteArrayOutputStream();
                b.compress(Bitmap.CompressFormat.PNG, 100, bo);
                return "data:image/png;base64," + Base64.encodeToString(bo.toByteArray(), Base64.NO_WRAP);
            } catch (Exception e) {
                return "";
            }
        }

        @JavascriptInterface
        public void quit() {
            ui.post(OverlayService.this::stopSelf);
        }
    }
}
