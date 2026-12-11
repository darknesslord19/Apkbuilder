package com.notifbox.app;

import android.app.Activity;
import android.app.ActivityOptions;
import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.net.Uri;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.util.Base64;
import android.webkit.JavascriptInterface;
import android.webkit.WebSettings;
import android.webkit.WebView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class MainActivity extends Activity {
    private WebView wv;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Map<String, String> iconCache = new HashMap<String, String>();
    private String installedCache;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(0xFF0D0E14);
        getWindow().setNavigationBarColor(0xFF0D0E14);

        wv = new WebView(this);
        wv.setBackgroundColor(0xFF0D0E14);
        WebSettings ws = wv.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setDomStorageEnabled(true);
        ws.setAllowFileAccess(true);
        wv.addJavascriptInterface(new Bridge(), "Native");
        wv.loadUrl("file:///android_asset/index.html");
        setContentView(wv);

        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 1);
        }
        if (Store.get(this).keep()) startKeep();
    }

    private void startKeep() {
        try {
            Intent i = new Intent(this, KeepAlive.class);
            startForegroundService(i);
        } catch (Throwable t) {
        }
    }

    private boolean batteryOk() {
        try {
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            return pm.isIgnoringBatteryOptimizations(getPackageName());
        } catch (Throwable t) {
            return false;
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        NotifService.onNew = new Runnable() {
            @Override
            public void run() {
                js("window.nbRefresh && nbRefresh()");
            }
        };
        try {
            // İzin açık ama servis bağlı değilse (yeniden kurulum sonrası olur) sistemden yeniden bağlanmasını iste.
            if (hasAccess() && !NotifService.connected) {
                NotifService.requestRebind(new ComponentName(this, NotifService.class));
            }
        } catch (Throwable t) {
        }
        js("window.nbRefresh && nbRefresh()");
        ui.postDelayed(new Runnable() {
            @Override
            public void run() {
                js("window.nbRefresh && nbRefresh()");
            }
        }, 1500);
    }

    @Override
    protected void onPause() {
        super.onPause();
        NotifService.onNew = null;
    }

    @Override
    public void onBackPressed() {
        wv.evaluateJavascript("(window.nbBack ? nbBack() : false)", new android.webkit.ValueCallback<String>() {
            @Override
            public void onReceiveValue(String v) {
                if (!"true".equals(v)) finish();
            }
        });
    }

    private void js(final String code) {
        ui.post(new Runnable() {
            @Override
            public void run() {
                if (wv != null) wv.evaluateJavascript(code, null);
            }
        });
    }

    private String icon(String pkg) {
        String c = iconCache.get(pkg);
        if (c != null) return c;
        String r = "";
        try {
            int size = 64;
            Drawable d = getPackageManager().getApplicationIcon(pkg);
            Bitmap bm = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
            Canvas cv = new Canvas(bm);
            d.setBounds(0, 0, size, size);
            d.draw(cv);
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            bm.compress(Bitmap.CompressFormat.PNG, 100, o);
            r = "data:image/png;base64," + Base64.encodeToString(o.toByteArray(), Base64.NO_WRAP);
        } catch (Throwable t) {
            r = "";
        }
        iconCache.put(pkg, r);
        return r;
    }

    private String label(String pkg) {
        try {
            PackageManager pm = getPackageManager();
            return pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString();
        } catch (Throwable t) {
            return pkg;
        }
    }

    private boolean hasAccess() {
        String flat = Settings.Secure.getString(getContentResolver(), "enabled_notification_listeners");
        return flat != null && flat.contains(getPackageName());
    }

    public class Bridge {
        @JavascriptInterface
        public String state() {
            try {
                Store s = Store.get(MainActivity.this);
                JSONObject o = new JSONObject();
                o.put("perm", hasAccess());
                o.put("conn", NotifService.connected);
                o.put("seen", NotifService.seen);
                o.put("last", NotifService.lastSeen);
                o.put("hide", s.hide());
                o.put("group", s.group());
                o.put("batt", batteryOk());
                o.put("keep", s.keep());
                JSONArray pins = new JSONArray();
                for (String k : s.pins()) pins.put(k);
                o.put("pins", pins);
                o.put("hok", NotifService.hideOk);
                o.put("hfail", NotifService.hideFail);
                o.put("hinfo", NotifService.hideInfo);
                o.put("theme", s.theme());
                JSONArray apps = new JSONArray();
                Set<String> set = s.apps();
                for (String p : set) {
                    JSONObject a = new JSONObject();
                    a.put("p", p);
                    a.put("label", label(p));
                    a.put("icon", icon(p));
                    apps.put(a);
                }
                o.put("apps", apps);
                o.put("items", s.items());
                return o.toString();
            } catch (Throwable t) {
                return "{}";
            }
        }

        @JavascriptInterface
        public String installed() {
            if (installedCache != null) return installedCache;
            try {
                PackageManager pm = getPackageManager();
                Intent i = new Intent(Intent.ACTION_MAIN);
                i.addCategory(Intent.CATEGORY_LAUNCHER);
                List<ResolveInfo> l = pm.queryIntentActivities(i, 0);
                Map<String, String> seen = new HashMap<String, String>();
                for (ResolveInfo ri : l) {
                    String p = ri.activityInfo.packageName;
                    if (p.equals(getPackageName()) || seen.containsKey(p)) continue;
                    seen.put(p, ri.loadLabel(pm).toString());
                }
                List<String[]> rows = new ArrayList<String[]>();
                for (Map.Entry<String, String> e : seen.entrySet()) {
                    rows.add(new String[]{e.getKey(), e.getValue()});
                }
                Collections.sort(rows, new Comparator<String[]>() {
                    @Override
                    public int compare(String[] a, String[] b) {
                        return a[1].compareToIgnoreCase(b[1]);
                    }
                });
                JSONArray out = new JSONArray();
                for (String[] r : rows) {
                    JSONObject o = new JSONObject();
                    o.put("p", r[0]);
                    o.put("label", r[1]);
                    o.put("icon", icon(r[0]));
                    out.put(o);
                }
                installedCache = out.toString();
                return installedCache;
            } catch (Throwable t) {
                return "[]";
            }
        }

        @JavascriptInterface
        public void setApp(String p, boolean on) {
            Store.get(MainActivity.this).setApp(p, on);
        }

        @JavascriptInterface
        public void setHide(boolean b) {
            Store.get(MainActivity.this).setHide(b);
        }

        @JavascriptInterface
        public void setPin(String key, boolean on) {
            Store.get(MainActivity.this).setPin(key, on);
        }

        /** Uygulamanın Android bildirim ayarlarını açar (açılır banner ve sesi kapatmak için). */
        @JavascriptInterface
        public void openNotifSettings(final String p) {
            ui.post(new Runnable() {
                @Override
                public void run() {
                    try {
                        Intent i = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS);
                        i.putExtra(Settings.EXTRA_APP_PACKAGE, p);
                        startActivity(i);
                    } catch (Throwable t) {
                    }
                }
            });
        }

        @JavascriptInterface
        public void setKeep(final boolean on) {
            Store.get(MainActivity.this).setKeep(on);
            ui.post(new Runnable() {
                @Override
                public void run() {
                    if (on) startKeep();
                    else stopService(new Intent(MainActivity.this, KeepAlive.class));
                }
            });
        }

        @JavascriptInterface
        public void askBattery() {
            ui.post(new Runnable() {
                @Override
                public void run() {
                    try {
                        Intent i = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                                Uri.parse("package:" + getPackageName()));
                        startActivity(i);
                    } catch (Throwable t) {
                        try {
                            startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
                        } catch (Throwable x) {
                        }
                    }
                }
            });
        }

        /** Xiaomi/MIUI otomatik başlatma ekranı; yoksa uygulama bilgisi. */
        @JavascriptInterface
        public void openAutostart() {
            ui.post(new Runnable() {
                @Override
                public void run() {
                    try {
                        Intent i = new Intent();
                        i.setComponent(new ComponentName("com.miui.securitycenter",
                                "com.miui.permcenter.autostart.AutoStartManagementActivity"));
                        startActivity(i);
                    } catch (Throwable t) {
                        try {
                            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                    Uri.parse("package:" + getPackageName())));
                        } catch (Throwable x) {
                        }
                    }
                }
            });
        }

        @JavascriptInterface
        public void setGroup(boolean b) {
            Store.get(MainActivity.this).setGroup(b);
        }

        @JavascriptInterface
        public void clearIds(String csv) {
            Store.get(MainActivity.this).deleteIds(csv);
        }

        @JavascriptInterface
        public void setTheme(int i) {
            Store.get(MainActivity.this).setTheme(i);
        }

        @JavascriptInterface
        public void setBars(final String hex) {
            ui.post(new Runnable() {
                @Override
                public void run() {
                    try {
                        int c = Color.parseColor(hex);
                        getWindow().setStatusBarColor(c);
                        getWindow().setNavigationBarColor(c);
                        wv.setBackgroundColor(c);
                    } catch (Throwable t) {
                    }
                }
            });
        }

        @JavascriptInterface
        public void clear(String p) {
            Store.get(MainActivity.this).clear(p);
        }

        @JavascriptInterface
        public void openAccess() {
            ui.post(new Runnable() {
                @Override
                public void run() {
                    try {
                        Intent i = new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS);
                        startActivity(i);
                    } catch (Throwable t) {
                    }
                }
            });
        }

        /** Mesajın geldiği sohbeti açar; niyet yoksa uygulamayı açar. */
        @JavascriptInterface
        public void openItem(final long id, final String p) {
            ui.post(new Runnable() {
                @Override
                public void run() {
                    try {
                        PendingIntent pi = NotifService.openIntent(id);
                        if (pi != null) {
                            if (Build.VERSION.SDK_INT >= 34) {
                                ActivityOptions o = ActivityOptions.makeBasic();
                                o.setPendingIntentBackgroundActivityStartMode(
                                        ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED);
                                pi.send(MainActivity.this, 0, null, null, null, null, o.toBundle());
                            } else {
                                pi.send();
                            }
                            return;
                        }
                    } catch (Throwable t) {
                    }
                    try {
                        Intent i = getPackageManager().getLaunchIntentForPackage(p);
                        if (i != null) startActivity(i);
                    } catch (Throwable t) {
                    }
                }
            });
        }

        @JavascriptInterface
        public void openApp(final String p) {
            ui.post(new Runnable() {
                @Override
                public void run() {
                    try {
                        Intent i = getPackageManager().getLaunchIntentForPackage(p);
                        if (i != null) startActivity(i);
                    } catch (Throwable t) {
                    }
                }
            });
        }
    }
}
