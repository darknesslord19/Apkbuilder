package com.termux.app;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.view.Gravity;
import android.view.KeyEvent;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.TextView;
import android.widget.Toast;

import com.termux.shared.termux.TermuxConstants.TERMUX_APP.TERMUX_SERVICE;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.SecureRandom;
import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Darknes Lord: Termux motorunu (terminal, bootstrap, pkg/apt) içinde taşıyan tam ekran WebView arayüzü.
 *
 * - Terminal motoru gerçek Termux'tur (TermuxInstaller + TermuxService); harici Termux gerekmez.
 * - Komutlar doğrudan TermuxService'e (aynı süreç) gönderilir; sonuçlar PendingIntent ile döner.
 * - Yapay zekâ API çağrıları yerel olarak yapılır (akışlı, CORS yok).
 * Köprü yöntemleri yalnızca ana sayfanın bildiği rastgele bir jetonla çalışır.
 */
public class DarknesActivity extends Activity {

    private static final String ACTION_RESULT = "com.termux.darknes.COMMAND_RESULT";
    private static final String PREFIX = "/data/data/com.termux/files/usr";
    private static final String HOME = "/data/data/com.termux/files/home";
    private static final int REQ_FILE = 1001;

    private WebView web;
    private ValueCallback<Uri[]> fileCallback;
    private BroadcastReceiver resultReceiver;
    private final String token = newToken();
    private final ExecutorService pool = Executors.newCachedThreadPool();
    private final Map<String, HttpURLConnection> conns = new ConcurrentHashMap<>();
    private final AtomicInteger reqCounter = new AtomicInteger(100);

    private static String newToken() {
        byte[] b = new byte[18];
        new SecureRandom().nextBytes(b);
        StringBuilder sb = new StringBuilder();
        for (byte x : b) sb.append(String.format("%02x", x));
        return sb.toString();
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        TextView splash = new TextView(this);
        splash.setText("Darknes Lord\n\nTerminal motoru hazırlanıyor…\n(ilk açılışta birkaç dakika sürebilir)");
        splash.setTextColor(0xFFE8E8F2);
        splash.setTextSize(18);
        splash.setGravity(Gravity.CENTER);
        splash.setBackgroundColor(0xFF0B0B12);
        setContentView(splash);

        registerResultReceiver();

        // Gerçek Termux bootstrap kurulumu (gerekirse paketleri açar), bitince arayüzü başlatır.
        TermuxInstaller.setupBootstrapIfNeeded(this, this::initUi);
    }

    private void registerResultReceiver() {
        resultReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context ctx, Intent intent) {
                String id = intent.getStringExtra("id");
                Bundle b = intent.getBundleExtra("result");
                JSONObject o = new JSONObject();
                try {
                    if (b != null) {
                        o.put("stdout", b.getString("stdout", ""));
                        o.put("stderr", b.getString("stderr", ""));
                        o.put("exitCode", b.containsKey("exitCode") ? b.getInt("exitCode") : -1);
                        o.put("err", b.containsKey("err") ? b.getInt("err") : -1);
                        o.put("errmsg", b.getString("errmsg", ""));
                    } else {
                        o.put("stdout", "").put("stderr", "").put("exitCode", -1).put("err", 1)
                                .put("errmsg", "Motor sonuç döndürmedi.");
                    }
                } catch (Exception ignored) { }
                emitTerm(id, o);
            }
        };
        registerReceiver(resultReceiver, new IntentFilter(ACTION_RESULT));
    }

    private void initUi() {
        if (web != null) return;

        web = new WebView(this);
        setContentView(web);

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(true);
        s.setAllowContentAccess(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setCacheMode(WebSettings.LOAD_DEFAULT);
        // Sabit, mobil uyumlu görünüm: yakınlaştırma ve yazı büyütme yok
        s.setSupportZoom(false);
        s.setBuiltInZoomControls(false);
        s.setDisplayZoomControls(false);
        s.setTextZoom(100);
        s.setUseWideViewPort(false);
        s.setLoadWithOverviewMode(false);
        s.setLayoutAlgorithm(WebSettings.LayoutAlgorithm.NORMAL);
        if (Build.VERSION.SDK_INT >= 29 && Build.VERSION.SDK_INT < 33) {
            s.setForceDark(WebSettings.FORCE_DARK_OFF);
        }
        web.setBackgroundColor(0xFF0B0B12);
        web.setOverScrollMode(WebView.OVER_SCROLL_NEVER);

        web.addJavascriptInterface(new Bridge(), "Android");

        web.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                // Jeton yalnızca ana çerçeveye yazılır (iframe'ler okuyamaz).
                view.evaluateJavascript("window.__T='" + token + "';window.__ready&&window.__ready();", null);
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, android.webkit.WebResourceRequest req) {
                String u = req.getUrl().toString();
                if (u.startsWith("file:///android_asset/")) return false;
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, req.getUrl()));
                } catch (Exception ignored) { }
                return true;
            }
        });

        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams params) {
                if (fileCallback != null) fileCallback.onReceiveValue(null);
                fileCallback = cb;
                try {
                    startActivityForResult(params.createIntent(), REQ_FILE);
                } catch (Exception e) {
                    fileCallback = null;
                    return false;
                }
                return true;
            }
        });

        web.loadUrl("file:///android_asset/index.html");
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_BACK && web != null) {
            // Önce sayfaya sor (panel/menü/sohbet kapatma)
            web.evaluateJavascript("(window.__back?window.__back():false)", value -> {
                if (!"true".equals(value)) finish();
            });
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    @Override
    protected void onDestroy() {
        try { unregisterReceiver(resultReceiver); } catch (Exception ignored) { }
        for (HttpURLConnection c : conns.values()) {
            try { c.disconnect(); } catch (Exception ignored) { }
        }
        pool.shutdownNow();
        if (web != null) web.destroy();
        super.onDestroy();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode == REQ_FILE) {
            if (fileCallback != null) {
                Uri[] r = null;
                if (resultCode == RESULT_OK && data != null) {
                    ClipData cd = data.getClipData();
                    if (cd != null) {
                        r = new Uri[cd.getItemCount()];
                        for (int i = 0; i < r.length; i++) r[i] = cd.getItemAt(i).getUri();
                    } else if (data.getData() != null) {
                        r = new Uri[]{data.getData()};
                    }
                }
                fileCallback.onReceiveValue(r);
                fileCallback = null;
            }
            return;
        }
        super.onActivityResult(requestCode, resultCode, data);
    }

    /* ---------------- yardımcılar ---------------- */

    private void js(final String code) {
        runOnUiThread(() -> {
            if (web != null) web.evaluateJavascript(code, null);
        });
    }

    private void emitTerm(String id, JSONObject o) {
        js("window.__term&&window.__term(" + JSONObject.quote(String.valueOf(id)) + "," + JSONObject.quote(o.toString()) + ")");
    }

    private void emitNet(String id, String type, String data) {
        js("window.__net&&window.__net(" + JSONObject.quote(id) + "," + JSONObject.quote(type) + "," + JSONObject.quote(data) + ")");
    }

    private boolean engineReady() {
        File bash = new File(PREFIX + "/bin/bash");
        return bash.exists();
    }

    private void termError(String id, String msg) {
        try {
            JSONObject o = new JSONObject();
            o.put("stdout", "").put("stderr", "").put("exitCode", -1).put("err", 1).put("errmsg", msg);
            emitTerm(id, o);
        } catch (Exception ignored) { }
    }

    /**
     * Komutu gömülü Termux motorunda çalıştırır.
     * background=true: sonuç PendingIntent ile JS'e döner. false: tam terminalde yeni oturum açılır.
     */
    private void execInEngine(String id, String cmd, boolean background) {
        if (!engineReady()) {
            if (background) termError(id, "Terminal motoru henüz kurulmadı. Uygulamayı kapatıp yeniden açın.");
            return;
        }
        try {
            Uri uri = new Uri.Builder().scheme(TERMUX_SERVICE.URI_SCHEME_SERVICE_EXECUTE)
                    .path(PREFIX + "/bin/bash").build();
            Intent i = new Intent(TERMUX_SERVICE.ACTION_SERVICE_EXECUTE, uri);
            i.setClass(this, TermuxService.class);
            String script = background ? cmd
                    : cmd + "\n__r=$?\necho\necho '[Komut bitti — kapatmak için Enter]'\nread -r _\nexit $__r";
            i.putExtra(TERMUX_SERVICE.EXTRA_ARGUMENTS, new String[]{"-c", script});
            i.putExtra(TERMUX_SERVICE.EXTRA_WORKDIR, HOME);
            i.putExtra(TERMUX_SERVICE.EXTRA_BACKGROUND, background);
            i.putExtra(TERMUX_SERVICE.EXTRA_COMMAND_LABEL, "Darknes Lord");
            if (background) {
                Intent res = new Intent(ACTION_RESULT);
                res.setPackage(getPackageName());
                res.putExtra("id", id);
                PendingIntent pi = PendingIntent.getBroadcast(this, reqCounter.incrementAndGet(), res,
                        PendingIntent.FLAG_UPDATE_CURRENT);
                i.putExtra(TERMUX_SERVICE.EXTRA_PENDING_INTENT, pi);
            } else {
                // 0 = yeni oturuma geç ve etkinliği (tam terminali) aç
                i.putExtra(TERMUX_SERVICE.EXTRA_SESSION_ACTION, "0");
            }
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(i);
            else startService(i);
        } catch (Exception e) {
            if (background) termError(id, "Motor çağrısı başarısız: " + e.getMessage());
        }
    }

    /* ---------------- JS köprüsü ---------------- */

    public class Bridge {
        private boolean ok(String t) {
            return token.equals(t);
        }

        @JavascriptInterface
        public String info(String t) {
            if (!ok(t)) return "{}";
            try {
                JSONObject o = new JSONObject();
                o.put("termux", true);
                o.put("perm", true);
                o.put("embedded", true);
                o.put("ready", engineReady());
                o.put("sdk", Build.VERSION.SDK_INT);
                o.put("model", Build.MODEL);
                o.put("termuxVersion", "gömülü");
                return o.toString();
            } catch (Exception e) {
                return "{}";
            }
        }

        /** Gömülü motorda izin gerekmez; arayüz uyumu için. */
        @JavascriptInterface
        public void requestTermuxPerm(String t) {
            if (!ok(t)) return;
            js("window.onTermuxPerm&&window.onTermuxPerm(true)");
        }

        /** Tam terminal ekranını (gerçek Termux oturumu) açar. */
        @JavascriptInterface
        public void termuxOpen(String t) {
            if (!ok(t)) return;
            runOnUiThread(() -> {
                try {
                    startActivity(new Intent(DarknesActivity.this, TermuxActivity.class));
                } catch (Exception e) {
                    Toast.makeText(DarknesActivity.this, "Terminal açılamadı: " + e.getMessage(), Toast.LENGTH_SHORT).show();
                }
            });
        }

        /** Komutu arka planda çalıştırır; sonuç window.__term ile döner. */
        @JavascriptInterface
        public void termuxRun(String t, final String id, final String cmd) {
            if (!ok(t)) return;
            runOnUiThread(() -> execInEngine(id, cmd, true));
        }

        /** Komutu tam terminalde (canlı çıktıyla) yeni bir oturumda çalıştırır. */
        @JavascriptInterface
        public void termuxRunInTerminal(String t, final String cmd) {
            if (!ok(t)) return;
            runOnUiThread(() -> execInEngine(null, cmd, false));
        }

        /** Akışlı HTTP isteği (CORS yok). Olaylar: start(status) / data(parça) / end / error(mesaj). */
        @JavascriptInterface
        public void http(String t, final String id, final String method, final String url, final String headersJson, final String body) {
            if (!ok(t)) return;
            pool.execute(() -> {
                HttpURLConnection c = null;
                try {
                    c = (HttpURLConnection) new URL(url).openConnection();
                    conns.put(id, c);
                    c.setRequestMethod(method);
                    c.setConnectTimeout(20000);
                    c.setReadTimeout(180000);
                    JSONObject h = new JSONObject(headersJson == null || headersJson.isEmpty() ? "{}" : headersJson);
                    Iterator<String> it = h.keys();
                    while (it.hasNext()) {
                        String k = it.next();
                        c.setRequestProperty(k, h.getString(k));
                    }
                    if (body != null && !body.isEmpty()) {
                        c.setDoOutput(true);
                        byte[] bytes = body.getBytes("UTF-8");
                        try (OutputStream os = c.getOutputStream()) {
                            os.write(bytes);
                        }
                    }
                    int code = c.getResponseCode();
                    emitNet(id, "start", String.valueOf(code));
                    InputStream is = code >= 400 ? c.getErrorStream() : c.getInputStream();
                    if (is != null) {
                        BufferedReader r = new BufferedReader(new InputStreamReader(is, "UTF-8"));
                        char[] buf = new char[2048];
                        int n;
                        while ((n = r.read(buf)) > 0) emitNet(id, "data", new String(buf, 0, n));
                    }
                    emitNet(id, "end", "");
                } catch (Exception e) {
                    emitNet(id, "error", String.valueOf(e.getMessage()));
                } finally {
                    conns.remove(id);
                    if (c != null) {
                        try { c.disconnect(); } catch (Exception ignored) { }
                    }
                }
            });
        }

        @JavascriptInterface
        public void httpCancel(String t, String id) {
            if (!ok(t)) return;
            final HttpURLConnection c = conns.remove(id);
            if (c != null) pool.execute(() -> {
                try { c.disconnect(); } catch (Exception ignored) { }
            });
        }

        @JavascriptInterface
        public String clipboard(String t) {
            if (!ok(t)) return "";
            final String[] out = {""};
            final Object lock = new Object();
            runOnUiThread(() -> {
                try {
                    ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                    if (cm != null && cm.hasPrimaryClip() && cm.getPrimaryClip().getItemCount() > 0) {
                        CharSequence cs = cm.getPrimaryClip().getItemAt(0).coerceToText(DarknesActivity.this);
                        if (cs != null) out[0] = cs.toString();
                    }
                } catch (Exception ignored) { }
                synchronized (lock) { lock.notifyAll(); }
            });
            synchronized (lock) {
                try { lock.wait(1500); } catch (InterruptedException ignored) { }
            }
            return out[0];
        }

        @JavascriptInterface
        public void copy(String t, final String text) {
            if (!ok(t)) return;
            runOnUiThread(() -> {
                ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("Darknes Lord", text));
            });
        }

        /** Dosyayı İndirilenler/DarknesLord klasörüne kaydeder; yolu döndürür. */
        @JavascriptInterface
        public String saveFile(String t, String name, String content) {
            if (!ok(t)) return "";
            try {
                String safe = name.replaceAll("[^\\p{L}\\p{N} ._-]", "_");
                if (safe.isEmpty()) safe = "dosya.txt";
                byte[] data = content.getBytes("UTF-8");
                if (Build.VERSION.SDK_INT >= 29) {
                    ContentValues v = new ContentValues();
                    v.put(MediaStore.Downloads.DISPLAY_NAME, safe);
                    v.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/DarknesLord");
                    Uri uri = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
                    if (uri == null) return "";
                    try (OutputStream os = getContentResolver().openOutputStream(uri)) {
                        os.write(data);
                    }
                    return "İndirilenler/DarknesLord/" + safe;
                } else {
                    File dir = new File(getExternalFilesDir(null), "DarknesLord");
                    dir.mkdirs();
                    File f = new File(dir, safe);
                    try (FileOutputStream os = new FileOutputStream(f)) {
                        os.write(data);
                    }
                    return f.getAbsolutePath();
                }
            } catch (Exception e) {
                return "";
            }
        }

        @JavascriptInterface
        public void openUrl(String t, final String url) {
            if (!ok(t)) return;
            runOnUiThread(() -> {
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
                } catch (Exception ignored) { }
            });
        }

        @JavascriptInterface
        public void toast(String t, final String msg) {
            if (!ok(t)) return;
            runOnUiThread(() -> Toast.makeText(DarknesActivity.this, msg, Toast.LENGTH_SHORT).show());
        }
    }
}
