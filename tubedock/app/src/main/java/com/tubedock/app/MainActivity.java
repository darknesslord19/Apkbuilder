package com.tubedock.app;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Outline;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;

public class MainActivity extends Activity {

    private FrameLayout root;
    private WebView dock, yt;
    private String ytJs = "";
    private int adCount = 0;
    private boolean adsOn = true;
    private View customView;
    private WebChromeClient.CustomViewCallback customCb;
    private boolean panelVisible = false;

    private float d() { return getResources().getDisplayMetrics().density; }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(Color.parseColor("#111111"));
        getWindow().setNavigationBarColor(Color.parseColor("#111111"));
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
        }
        try { ytJs = read("yt.js"); } catch (Exception ignored) { }

        root = new FrameLayout(this);
        root.setBackgroundColor(Color.parseColor("#2f2f2f"));
        setContentView(root);

        dock = new WebView(this);
        setup(dock);
        dock.setBackgroundColor(Color.TRANSPARENT);
        dock.addJavascriptInterface(new DockBridge(), "Android");
        dock.setWebViewClient(new WebViewClient());
        root.addView(dock, new FrameLayout.LayoutParams(-1, -1));

        yt = new WebView(this);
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
            public void onPageStarted(WebView v, String u, android.graphics.Bitmap f) { inject(); }
            @Override
            public void onPageFinished(WebView v, String u) { inject(); }
        });
        yt.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onShowCustomView(View v, CustomViewCallback cb) {
                customView = v; customCb = cb;
                root.addView(v, new FrameLayout.LayoutParams(-1, -1));
            }
            @Override
            public void onHideCustomView() {
                if (customView != null) root.removeView(customView);
                customView = null;
                if (customCb != null) customCb.onCustomViewHidden();
            }
        });
        yt.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View v, Outline o) { o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), 14 * d()); }
        });
        yt.setClipToOutline(true);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(1, 1);
        yt.setAlpha(0f);
        root.addView(yt, lp);

        dock.loadUrl("file:///android_asset/index.html");
        yt.loadUrl("https://m.youtube.com/");
        startService(new Intent(this, KeepAliveService.class));
    }

    private void setup(WebView w) {
        WebSettings s = w.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setLoadWithOverviewMode(true);
        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(w, true);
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

    private void inject() {
        yt.evaluateJavascript("window.TDAds=" + adsOn + ";", null);
        yt.evaluateJavascript(ytJs, null);
    }

    class DockBridge {
        @JavascriptInterface
        public void panel(final double l, final double t, final double w, final double h, final boolean vis) {
            runOnUiThread(() -> {
                float d = d();
                FrameLayout.LayoutParams lp;
                if (vis) {
                    lp = new FrameLayout.LayoutParams(Math.max(1, Math.round((float) w * d)), Math.max(1, Math.round((float) h * d)));
                    lp.leftMargin = Math.round((float) l * d);
                    lp.topMargin = Math.round((float) t * d);
                    yt.setAlpha(1f);
                } else {
                    lp = new FrameLayout.LayoutParams(1, 1);
                    yt.setAlpha(0f);
                }
                panelVisible = vis;
                yt.setLayoutParams(lp);
                yt.invalidateOutline();
            });
        }

        @JavascriptInterface
        public void nav(final String url) {
            runOnUiThread(() -> {
                String cur = yt.getUrl();
                if (cur == null || !cur.equals(url)) yt.loadUrl(url);
            });
        }

        @JavascriptInterface
        public void media(final String cmd) {
            runOnUiThread(() -> yt.evaluateJavascript("window.__tdCmd&&__tdCmd(" + JSONObject.quote(cmd) + ")", null));
        }

        @JavascriptInterface
        public void ads(final boolean on) {
            adsOn = on;
            runOnUiThread(() -> yt.evaluateJavascript("window.TDAds=" + on + ";", null));
        }
    }

    class YtBridge {
        @JavascriptInterface
        public void ad() {
            adCount++;
            final int n = adCount;
            runOnUiThread(() -> dock.evaluateJavascript("window.__ad&&__ad(" + n + ")", null));
        }

        @JavascriptInterface
        public void state(final String title, final double c, final double dur, final boolean playing) {
            runOnUiThread(() -> dock.evaluateJavascript("window.__media&&__media(" + JSONObject.quote(title)
                    + "," + c + "," + dur + "," + playing + ")", null));
        }
    }

    @Override
    public void onBackPressed() {
        if (customView != null) { yt.getWebChromeClient().onHideCustomView(); return; }
        if (panelVisible && yt.canGoBack()) { yt.goBack(); return; }
        moveTaskToBack(true);
    }

    // Ses arka planda kesilmesin diye WebView'ları duraklatmıyoruz.
    @Override protected void onPause() { super.onPause(); }
    @Override protected void onResume() { super.onResume(); dock.onResume(); yt.onResume(); }

    @Override
    protected void onDestroy() {
        stopService(new Intent(this, KeepAliveService.class));
        super.onDestroy();
    }
}
