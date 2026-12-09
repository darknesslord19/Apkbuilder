package com.oodleco.app;

import android.Manifest;
import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.app.PendingIntent;
import android.view.KeyEvent;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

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
 * Darknes Lord: tam ekran WebView kabuğu.
 * - Yapay zekâ API çağrılarını (akışlı) yerel olarak yapar (CORS yok).
 * - Komutları Termux'ta (RUN_COMMAND) ya da uygulamanın kendi kabuğunda çalıştırır.
 * Tüm köprü yöntemleri, yalnızca ana sayfanın bildiği rastgele bir jetonla çalışır;
 * böylece önizleme iframe'lerindeki kod köprüyü kullanamaz.
 */
public class MainActivity extends Activity {

    private static final String ACTION_TERMUX_RESULT = "com.oodleco.app.TERMUX_RESULT";
    private static final String TERMUX_PKG = "com.termux";
    private static final String TERMUX_PERM = "com.termux.permission.RUN_COMMAND";
    private static final int REQ_FILE = 1001;
    private static final int REQ_PERM = 1002;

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

        web = new WebView(this);
        setContentView(web);

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(true);
        s.setAllowContentAccess(true);
        s.setMediaPlaybackRequiresUserGesture(false);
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
        s.setCacheMode(WebSettings.LOAD_DEFAULT);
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
                                .put("errmsg", "Termux sonuç döndürmedi (Termux 0.109+ gerekli).");
                    }
                } catch (Exception ignored) { }
                emitTerm(id, o);
            }
        };
        IntentFilter f = new IntentFilter(ACTION_TERMUX_RESULT);
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(resultReceiver, f, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(resultReceiver, f);
        }

        web.loadUrl("file:///android_asset/index.html");
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_BACK) {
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

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        if (requestCode == REQ_PERM) {
            boolean ok = grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED;
            js("window.onTermuxPerm&&window.onTermuxPerm(" + ok + ")");
        }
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

    private boolean termuxInstalled() {
        try {
            getPackageManager().getPackageInfo(TERMUX_PKG, 0);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private boolean termuxPermGranted() {
        return checkSelfPermission(TERMUX_PERM) == PackageManager.PERMISSION_GRANTED;
    }

    private void termuxError(String id, String msg) {
        try {
            JSONObject o = new JSONObject();
            o.put("stdout", "").put("stderr", "").put("exitCode", -1).put("err", 1).put("errmsg", msg);
            emitTerm(id, o);
        } catch (Exception ignored) { }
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
                boolean inst = termuxInstalled();
                o.put("termux", inst);
                o.put("perm", termuxPermGranted());
                o.put("sdk", Build.VERSION.SDK_INT);
                o.put("model", Build.MODEL);
                if (inst) {
                    PackageInfo pi = getPackageManager().getPackageInfo(TERMUX_PKG, 0);
                    o.put("termuxVersion", pi.versionName);
                }
                return o.toString();
            } catch (Exception e) {
                return "{}";
            }
        }

        @JavascriptInterface
        public void requestTermuxPerm(String t) {
            if (!ok(t)) return;
            runOnUiThread(() -> {
                if (Build.VERSION.SDK_INT >= 23) {
                    requestPermissions(new String[]{TERMUX_PERM}, REQ_PERM);
                }
            });
        }

        @JavascriptInterface
        public void termuxOpen(String t) {
            if (!ok(t)) return;
            runOnUiThread(() -> {
                Intent i = getPackageManager().getLaunchIntentForPackage(TERMUX_PKG);
                if (i != null) startActivity(i);
                else Toast.makeText(MainActivity.this, "Termux kurulu değil", Toast.LENGTH_SHORT).show();
            });
        }

        /** Komutu Termux'ta (arka planda) çalıştırır; sonuç window.__term ile döner. */
        @JavascriptInterface
        public void termuxRun(String t, final String id, final String cmd) {
            if (!ok(t)) return;
            if (!termuxInstalled()) {
                termuxError(id, "Termux kurulu değil. F-Droid'den Termux'u kurun.");
                return;
            }
            if (!termuxPermGranted()) {
                termuxError(id, "Darknes Lord'a Termux'ta komut çalıştırma izni verilmemiş. Terminal > Termux kurulumu bölümünden izin isteyin.");
                return;
            }
            try {
                Intent i = new Intent("com.termux.RUN_COMMAND");
                i.setClassName(TERMUX_PKG, "com.termux.app.RunCommandService");
                i.putExtra("com.termux.RUN_COMMAND_PATH", "/data/data/com.termux/files/usr/bin/bash");
                i.putExtra("com.termux.RUN_COMMAND_ARGUMENTS", new String[]{"-lc", cmd});
                i.putExtra("com.termux.RUN_COMMAND_WORKDIR", "/data/data/com.termux/files/home");
                i.putExtra("com.termux.RUN_COMMAND_BACKGROUND", true);

                Intent res = new Intent(ACTION_TERMUX_RESULT);
                res.setPackage(getPackageName());
                res.putExtra("id", id);
                int flags = PendingIntent.FLAG_UPDATE_CURRENT;
                if (Build.VERSION.SDK_INT >= 31) flags |= PendingIntent.FLAG_MUTABLE;
                PendingIntent pi = PendingIntent.getBroadcast(MainActivity.this, reqCounter.incrementAndGet(), res, flags);
                i.putExtra("com.termux.RUN_COMMAND_PENDING_INTENT", pi);

                try {
                    startService(i);
                } catch (IllegalStateException e) {
                    startForegroundService(i);
                }
            } catch (SecurityException se) {
                termuxError(id, "İzin reddedildi. Termux'ta ~/.termux/termux.properties dosyasına allow-external-apps=true ekleyin ve Termux'u yeniden başlatın.");
            } catch (Exception e) {
                termuxError(id, "Termux çağrısı başarısız: " + e.getMessage());
            }
        }

        /** Uygulamanın kendi kabuğunda (Termux olmadan) çalıştırır. */
        @JavascriptInterface
        public void localRun(String t, final String id, final String cmd) {
            if (!ok(t)) return;
            pool.execute(() -> {
                JSONObject o = new JSONObject();
                try {
                    ProcessBuilder pb = new ProcessBuilder("/system/bin/sh", "-c", cmd);
                    pb.directory(getFilesDir());
                    Process p = pb.start();
                    final StringBuilder out = new StringBuilder();
                    final StringBuilder err = new StringBuilder();
                    Thread te = new Thread(() -> drain(p.getErrorStream(), err));
                    te.start();
                    drain(p.getInputStream(), out);
                    int code = p.waitFor();
                    te.join(2000);
                    o.put("stdout", out.toString()).put("stderr", err.toString()).put("exitCode", code).put("err", -1).put("errmsg", "");
                } catch (Exception e) {
                    try {
                        o.put("stdout", "").put("stderr", "").put("exitCode", -1).put("err", 1).put("errmsg", String.valueOf(e.getMessage()));
                    } catch (Exception ignored) { }
                }
                emitTerm(id, o);
            });
        }

        private void drain(InputStream is, StringBuilder sb) {
            try (BufferedReader r = new BufferedReader(new InputStreamReader(is, "UTF-8"))) {
                char[] buf = new char[2048];
                int n;
                while ((n = r.read(buf)) > 0 && sb.length() < 400000) sb.append(buf, 0, n);
            } catch (Exception ignored) { }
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
            HttpURLConnection c = conns.remove(id);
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
                        CharSequence cs = cm.getPrimaryClip().getItemAt(0).coerceToText(MainActivity.this);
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
                    File dir = new File(getExternalFilesDir(null), "Darknes Lord");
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
            runOnUiThread(() -> Toast.makeText(MainActivity.this, msg, Toast.LENGTH_SHORT).show());
        }
    }
}
