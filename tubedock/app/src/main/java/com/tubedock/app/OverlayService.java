package com.tubedock.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.res.Resources;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.PixelFormat;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.view.ContextThemeWrapper;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewOutlineProvider;
import android.view.WindowManager;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;

/** Tüm uygulamaların üstünde yüzen dock + arka plan oynatıcı penceresi. */
public class OverlayService extends Service {

    static final String ACT_STOP = "com.tubedock.app.STOP";
    private final Handler ui = new Handler(Looper.getMainLooper());
    private WindowManager wm;
    private Context wctx;
    private PowerManager.WakeLock wl;

    // dock penceresi
    private FrameLayout dockRoot;
    private WebView dock, yt;
    private WindowManager.LayoutParams dlp;
    private Drag dragDock;
    // oynatıcı penceresi
    private WebView pweb;
    private WindowManager.LayoutParams plp;
    private Drag dragPlayer;

    private String ytJs = "";
    private int adCount = 0;
    private int lastPw = 0, lastPh = 0;
    private boolean adsOn = true;

    private float dens() { return Resources.getSystem().getDisplayMetrics().density; }
    private int px(double dp) { return Math.round((float) dp * dens()); }
    private int wPx() { return screenW(); }
    private int hPx() { return screenH(); }
    private int screenW() { return Resources.getSystem().getDisplayMetrics().widthPixels; }
    private int screenH() { return Resources.getSystem().getDisplayMetrics().heightPixels; }

    @Override
    public int onStartCommand(Intent i, int f, int id) {
        if (i != null && ACT_STOP.equals(i.getAction())) { stopSelf(); return START_NOT_STICKY; }
        startFg();
        if (dockRoot == null) build();
        return START_STICKY;
    }

    private void startFg() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        nm.createNotificationChannel(new NotificationChannel("td", "Dark Tube", NotificationManager.IMPORTANCE_LOW));
        PendingIntent stop = PendingIntent.getService(this, 1, new Intent(this, OverlayService.class).setAction(ACT_STOP),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification n = new Notification.Builder(this, "td")
                .setSmallIcon(R.drawable.ic_stat)
                .setContentTitle("Dark Tube")
                .setContentText("Yüzen pencere açık")
                .setOngoing(true)
                .addAction(new Notification.Action.Builder(null, "Kapat", stop).build())
                .build();
        startForeground(7, n);
        if (wl == null) {
            wl = ((PowerManager) getSystemService(POWER_SERVICE)).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "darktube:play");
            wl.setReferenceCounted(false);
            wl.acquire(6 * 60 * 60 * 1000L);
        }
    }

    private String read(String name) throws Exception {
        InputStream in = getAssets().open(name);
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = in.read(buf)) > 0) o.write(buf, 0, n);
        in.close();
        return o.toString("UTF-8");
    }

    private void setup(WebView w) {
        WebSettings s = w.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(w, true);
    }

    private WindowManager.LayoutParams newLp(int w, int h, boolean focusable) {
        WindowManager.LayoutParams p = new WindowManager.LayoutParams(w, h,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | (focusable ? 0 : WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE),
                PixelFormat.TRANSLUCENT);
        p.gravity = Gravity.TOP | Gravity.START;
        p.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN;
        return p;
    }

    private void build() {
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        wctx = new ContextThemeWrapper(this, android.R.style.Theme_DeviceDefault);
        try { ytJs = read("yt.js"); } catch (Exception ignored) { }

        dockRoot = new FrameLayout(wctx);
        dock = new WebView(wctx);
        setup(dock);
        dock.setBackgroundColor(Color.TRANSPARENT);
        dock.addJavascriptInterface(new Bridge(false), "Android");
        dock.setWebViewClient(new WebViewClient());
        dockRoot.addView(dock, new FrameLayout.LayoutParams(-1, -1));

        yt = new WebView(wctx);
        setup(yt);
        yt.getSettings().setUserAgentString(yt.getSettings().getUserAgentString().replace("; wv", ""));
        yt.addJavascriptInterface(new YtBridge(), "YT");
        yt.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                String h = r.getUrl().getHost();
                return h != null && !(h.endsWith("youtube.com") || h.endsWith("google.com") || h.endsWith("gstatic.com") || h.endsWith("youtu.be"));
            }
            @Override
            public android.webkit.WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
                if (adsOn && isAdUrl(r.getUrl())) {
                    return new android.webkit.WebResourceResponse("text/plain", "utf-8", new java.io.ByteArrayInputStream(new byte[0]));
                }
                return super.shouldInterceptRequest(v, r);
            }
            @Override
            public void onPageStarted(WebView v, String u, android.graphics.Bitmap f) { inject(); }
            @Override
            public void onPageFinished(WebView v, String u) {
                inject();
                js(dock, "window.__url&&__url(" + JSONObject.quote(u) + ")");
            }
        });
        yt.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View v, Outline o) { o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), px(14)); }
        });
        yt.setClipToOutline(true);
        yt.setAlpha(0f);
        lastPw = px(300);
        lastPh = px(400);
        yt.setTranslationX(screenW() + px(40));
        dockRoot.addView(yt, new FrameLayout.LayoutParams(lastPw, lastPh));

        dlp = newLp(px(86), px(86), false);
        dlp.x = px(8);
        dlp.y = px(120);
        dragDock = new Drag(dlp, dockRoot);
        dock.setOnTouchListener(dragDock);
        wm.addView(dockRoot, dlp);

        dock.loadUrl("file:///android_asset/index.html");
        yt.loadUrl("https://m.youtube.com/");
    }

    private static boolean isAdUrl(android.net.Uri u) {
        String h = u.getHost() == null ? "" : u.getHost();
        String p = u.getPath() == null ? "" : u.getPath();
        if (h.contains("doubleclick.net") || h.contains("googlesyndication.com") || h.contains("googleadservices.com")
                || h.contains("adservice.google") || h.contains("imasdk.googleapis.com") || h.contains("moatads.com")) return true;
        if (h.endsWith("youtube.com") && (p.startsWith("/pagead/") || p.startsWith("/api/stats/ads") || p.startsWith("/ptracking")
                || p.contains("/get_midroll_info") || p.contains("/generate_204_ad") || p.startsWith("/pcs/activeview"))) return true;
        return false;
    }

    private void inject() {
        yt.evaluateJavascript("window.TDAds=" + adsOn + ";", null);
        yt.evaluateJavascript(ytJs, null);
    }

    private void js(final WebView w, final String code) {
        if (w == null) return;
        ui.post(() -> { try { w.evaluateJavascript(code, null); } catch (Exception ignored) { } });
    }

    /** Pencereyi parmakla sürükleme (JS dragStart dedikten sonra). */
    class Drag implements View.OnTouchListener {
        final WindowManager.LayoutParams lp;
        final View view;
        float sx, sy;
        int x0, y0;
        volatile boolean active, moved;
        final int slop = ViewConfiguration.get(OverlayService.this).getScaledTouchSlop();

        Drag(WindowManager.LayoutParams lp, View view) { this.lp = lp; this.view = view; }

        @Override
        public boolean onTouch(View v, MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    sx = e.getRawX(); sy = e.getRawY(); x0 = lp.x; y0 = lp.y; moved = false;
                    break;
                case MotionEvent.ACTION_MOVE:
                    if (active) {
                        float dx = e.getRawX() - sx, dy = e.getRawY() - sy;
                        if (!moved && Math.hypot(dx, dy) > slop) moved = true;
                        if (moved) {
                            lp.x = clamp(Math.round(x0 + dx), 0, screenW() - lp.width);
                            lp.y = clamp(Math.round(y0 + dy), 0, screenH() - lp.height);
                            try { wm.updateViewLayout(view, lp); } catch (Exception ignored) { }
                        }
                    }
                    break;
            }
            return false;
        }
    }

    private static int clamp(int v, int lo, int hi) { return Math.max(lo, Math.min(Math.max(lo, hi), v)); }

    class Bridge {
        final boolean player;
        Bridge(boolean p) { player = p; }

        @JavascriptInterface public int screenW() { return Math.round(wPx() / dens()); }
        @JavascriptInterface public int screenH() { return Math.round(hPx() / dens()); }

        @JavascriptInterface public void dragStart() { (player ? dragPlayer : dragDock).active = true; }
        @JavascriptInterface public boolean dragEnd() {
            Drag d = player ? dragPlayer : dragDock;
            d.active = false;
            return d.moved;
        }

        @JavascriptInterface
        public void size(final double w, final double h) {
            ui.post(() -> {
                if (dockRoot == null) return;
                dlp.width = px(w);
                dlp.height = px(h);
                dlp.x = clamp(dlp.x, 0, wPx() - dlp.width);
                dlp.y = clamp(dlp.y, 0, hPx() - dlp.height);
                try { wm.updateViewLayout(dockRoot, dlp); } catch (Exception ignored) { }
            });
        }

        @JavascriptInterface
        public void panel(final double l, final double t, final double w, final double h, final boolean vis) {
            ui.post(() -> {
                FrameLayout.LayoutParams lp;
                if (vis) {
                    lastPw = Math.max(1, px(w));
                    lastPh = Math.max(1, px(h));
                    lp = new FrameLayout.LayoutParams(lastPw, lastPh);
                    lp.leftMargin = px(l);
                    lp.topMargin = px(t);
                    yt.setTranslationX(0);
                    yt.setAlpha(1f);
                } else {
                    // Boyutunu koru (ses/yayın kesilmesin), sadece pencerenin dışına it ve gizle
                    lp = new FrameLayout.LayoutParams(lastPw, lastPh);
                    yt.setAlpha(0f);
                    yt.setTranslationX(wPx() + px(40));
                }
                yt.setLayoutParams(lp);
                yt.invalidateOutline();
                // Sayfa açıkken klavye çalışsın diye pencere odaklanabilir olur
                if (vis) dlp.flags &= ~WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
                else dlp.flags |= WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
                try { wm.updateViewLayout(dockRoot, dlp); } catch (Exception ignored) { }
            });
        }

        @JavascriptInterface
        public void nav(final String url) {
            ui.post(() -> {
                String cur = yt.getUrl();
                if (cur == null || !cur.equals(url)) yt.loadUrl(url);
            });
        }

        @JavascriptInterface
        public void back() { ui.post(() -> { if (yt.canGoBack()) yt.goBack(); }); }

        @JavascriptInterface
        public void media(final String cmd) { js(yt, "window.__tdCmd&&__tdCmd(" + JSONObject.quote(cmd) + ")"); }

        @JavascriptInterface
        public void ads(final boolean on) { adsOn = on; js(yt, "window.TDAds=" + on + ";"); }

        @JavascriptInterface
        public String getPref(String k) {
            return getSharedPreferences("td", MODE_PRIVATE).getString(k, "");
        }

        @JavascriptInterface
        public void setPref(final String k, final String v) {
            getSharedPreferences("td", MODE_PRIVATE).edit().putString(k, v).apply();
            String code = "window.__pref&&__pref(" + JSONObject.quote(k) + "," + JSONObject.quote(v) + ")";
            js(dock, code);
            js(pweb, code);
        }

        @JavascriptInterface
        public void psize(final double w, final double h) {
            ui.post(() -> {
                if (pweb == null) return;
                plp.width = px(w);
                plp.height = px(h);
                plp.x = clamp(plp.x, 0, wPx() - plp.width);
                plp.y = clamp(plp.y, 0, hPx() - plp.height);
                try { wm.updateViewLayout(pweb, plp); } catch (Exception ignored) { }
            });
        }

        @JavascriptInterface public void showPlayer() { ui.post(OverlayService.this::openPlayer); }
        @JavascriptInterface public void closePlayer() { ui.post(OverlayService.this::closePlayerWin); }
        @JavascriptInterface public void quit() { ui.post(OverlayService.this::stopSelf); }
    }

    class YtBridge {
        @JavascriptInterface
        public void ad() {
            adCount++;
            js(dock, "window.__ad&&__ad(" + adCount + ")");
        }

        @JavascriptInterface
        public void state(String title, String artist, String vid, double c, double dur, boolean playing) {
            String code = "window.__media&&__media(" + JSONObject.quote(title) + "," + JSONObject.quote(artist) + ","
                    + JSONObject.quote(vid) + "," + c + "," + dur + "," + playing + ")";
            js(dock, code);
            js(pweb, code);
        }
    }

    private void openPlayer() {
        if (pweb != null) return;
        pweb = new WebView(wctx);
        setup(pweb);
        pweb.setBackgroundColor(Color.TRANSPARENT);
        pweb.addJavascriptInterface(new Bridge(true), "Android");
        pweb.setWebViewClient(new WebViewClient());
        int w = Math.min(px(452), screenW()), h = px(160);
        plp = newLp(w, h, false);
        plp.x = Math.max(0, (screenW() - w) / 2);
        plp.y = Math.max(0, screenH() - h - px(120));
        dragPlayer = new Drag(plp, pweb);
        pweb.setOnTouchListener(dragPlayer);
        wm.addView(pweb, plp);
        pweb.loadUrl("file:///android_asset/index.html?player=1");
    }

    private void closePlayerWin() {
        if (pweb == null) return;
        try { wm.removeView(pweb); } catch (Exception ignored) { }
        pweb.destroy();
        pweb = null;
    }

    @Override
    public void onDestroy() {
        closePlayerWin();
        if (dockRoot != null) {
            try { wm.removeView(dockRoot); } catch (Exception ignored) { }
            dock.destroy();
            yt.destroy();
            dockRoot = null;
        }
        if (wl != null && wl.isHeld()) wl.release();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent i) { return null; }
}
