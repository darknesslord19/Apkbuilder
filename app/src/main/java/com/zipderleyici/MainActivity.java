package com.zipderleyici;

import android.app.Activity;
import android.app.Dialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.provider.DocumentsContract;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.*;
import java.io.*;
import java.nio.file.Files;

public class MainActivity extends Activity {
    private static final int PICK = 1, SAVE = 2, FOLDER = 3, KEY = 4, CERT = 5;
    private static final String APK = "application/vnd.android.package-archive";
    private static final String[] NAMES = {"Kırmızı", "Mavi", "Yeşil", "Mor", "Turuncu", "Pembe", "Turkuaz", "Altın", "İndigo", "Gri"};
    private static final String[] TOP = {"#8E1B1B", "#2563EB", "#15803D", "#7E22CE", "#C2410C", "#BE185D", "#0F766E", "#A16207", "#4338CA", "#52525B"};
    private static final String[] BOTTOM = {"#5E1010", "#173A8A", "#0E4F27", "#4C1680", "#7C2A0A", "#7A0F3A", "#0A4A46", "#6B4004", "#27216F", "#303036"};
    private SharedPreferences p;
    private Uri zip, saved;
    private File apk;
    private boolean settings, busy;
    private final StringBuilder log = new StringBuilder("Hazır.\n");
    private TextView logView;
    private ScrollView logScroll;
    private int bg, card, line, a1, a2;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        p = getSharedPreferences("s", MODE_PRIVATE);
        draw();
    }

    @Override public void onBackPressed() {
        if (settings) { settings = false; draw(); } else super.onBackPressed();
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private void draw() {
        boolean blue = p.getString("theme", "Dark").equals("Mavi Dark");
        bg = Color.parseColor(blue ? "#0A1222" : "#0E0E10");
        card = Color.parseColor(blue ? "#14213D" : "#202024");
        line = Color.parseColor(blue ? "#24365E" : "#2E2E33");
        int at = Math.max(0, java.util.Arrays.asList(NAMES).indexOf(p.getString("accent", "Kırmızı")));
        a1 = Color.parseColor(TOP[at]);
        a2 = Color.parseColor(BOTTOM[at]);
        getWindow().setStatusBarColor(bg);
        getWindow().setNavigationBarColor(bg);
        if (busy && p.getBoolean("screen", true)) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        LinearLayout root = column();
        root.setBackgroundColor(bg);
        root.setPadding(dp(18), dp(24), dp(18), dp(12));

        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(text(settings ? "Ayarlar" : "Zip Derleyici", 24), new LinearLayout.LayoutParams(0, -2, 1));
        TextView gear = chip(settings ? "✕" : "⚙", card, card, v -> { settings = !settings; draw(); });
        head.addView(gear, new LinearLayout.LayoutParams(dp(52), dp(48)));
        root.addView(head);

        if (settings) {
            drawSettings(root);
            setContentView(root);
        } else {
            drawMain(root);
            ScrollView page = new ScrollView(this);
            page.setBackgroundColor(bg);
            page.setFillViewport(true);
            page.addView(root);
            setContentView(page);
        }
    }

    private void drawMain(LinearLayout root) {
        add(root, row("Kaynak ZIP", zip == null ? "Seçmek için dokun" : name(zip), v -> {
            if (busy) return;
            startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("application/zip")
                    .addCategory(Intent.CATEGORY_OPENABLE), PICK);
        }));
        add(root, row("APK kayıt yeri", folderName(), v -> pickFolder()));
        add(root, action("ZIP'i telefonda derle", zip != null && !busy, v -> compile(false)));
        input(root, "GitHub deposu (kullanıcı/depo)", "ghRepo", "");
        input(root, "Dal (boş: varsayılan)", "ghRef", "");
        add(root, action("GitHub'da derle", !busy, v -> compile(true)));

        LinearLayout two = new LinearLayout(this);
        TextView save = action("Kaydet", apk != null && !busy, v -> saveAs());
        TextView install = action("Yükle", saved != null && !busy, v -> install());
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(0, dp(52), 1);
        l.rightMargin = dp(10);
        two.addView(save, l);
        two.addView(install, new LinearLayout.LayoutParams(0, dp(52), 1));
        add(root, two);

        logView = text(log.toString(), Integer.parseInt(p.getString("logSize", "12")));
        logView.setTypeface(Typeface.MONOSPACE);
        logView.setTextIsSelectable(true);
        logScroll = new ScrollView(this);
        logScroll.setBackground(box(card, card));
        logScroll.setPadding(dp(14), dp(12), dp(14), dp(12));
        logScroll.addView(logView);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(220));
        lp.topMargin = dp(12);
        root.addView(logScroll, lp);
    }

    private void drawSettings(LinearLayout root) {
        LinearLayout list = column();
        section(list, "GitHub");
        input(list, "Derleme deposu", "ghBuilder", "darknesslord19/Apkbuilder");
        add(list, row("Erişim anahtarı (token)", secret().isEmpty() ? "Girilmedi" : "Kayıtlı", v -> editToken()));

        section(list, "Görünüm");
        choice(list, "Tema", "theme", "Dark", "Dark", "Mavi Dark");
        choice(list, "Tema rengi", "accent", "Kırmızı", NAMES);
        choice(list, "Günlük yazı boyutu", "logSize", "12", "10", "12", "14", "16");

        section(list, "Çıktı");
        add(list, row("Kayıt klasörü", folderName(), v -> pickFolder()));
        add(list, row("Klasör seçimini sıfırla", "Her seferinde elle kaydet", v -> {
            p.edit().remove("tree").apply();
            draw();
        }));
        input(list, "APK adı", "apkName", "uygulama");
        toggle(list, "Derleyince yükleyiciyi aç", "autoInstall", false);

        section(list, "Uygulama sürümü");
        input(list, "Sürüm kodu", "vcode", "1");
        input(list, "Sürüm adı", "vname", "1.0");
        choice(list, "Min SDK", "minSdk", "26", "21", "24", "26", "29");
        choice(list, "Target SDK", "targetSdk", "34", "28", "30", "33", "34");

        section(list, "Derleyici");
        choice(list, "Java sürümü", "java", "1.8", "1.7", "1.8");
        toggle(list, "Java uyarılarını göster", "warnings", false);
        toggle(list, "Hata ayıklanabilir APK", "debuggable", true);
        toggle(list, "Release modunda DEX", "release", false);

        section(list, "Hız ve optimizasyon");
        toggle(list, "Hızlı derleme (değişmeyen ZIP'i yeniden derleme)", "fast", true);
        toggle(list, "APK'yı optimize et (küçük çıktı)", "optimize", false);

        section(list, "İmza");
        add(list, row("Özel anahtar (.pk8)", key("key.pk8"), v -> pickFile(KEY)));
        add(list, row("Sertifika (.x509.pem)", key("cert.pem"), v -> pickFile(CERT)));
        add(list, row("Cihaz anahtarına dön", "Yüklenen anahtarı siler", v -> {
            new File(getFilesDir(), "key.pk8").delete();
            new File(getFilesDir(), "cert.pem").delete();
            draw();
        }));
        toggle(list, "v1 imza", "v1", true);
        toggle(list, "v3 imza", "v3", true);

        section(list, "Diğer");
        toggle(list, "Derlerken ekran açık kalsın", "screen", true);
        toggle(list, "Geçici dosyaları temizle", "clean", true);
        add(list, row("Varsayılanlara dön", "Tüm ayarları sıfırlar", v -> {
            p.edit().clear().apply();
            draw();
        }));

        ScrollView s = new ScrollView(this);
        s.addView(list);
        root.addView(s, new LinearLayout.LayoutParams(-1, 0, 1));
    }

    private LinearLayout column() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    private void add(LinearLayout parent, View v) {
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(-1, -2);
        l.topMargin = dp(12);
        parent.addView(v, l);
    }

    private TextView text(String s, int size) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(Color.parseColor("#ECECF1"));
        return t;
    }

    private GradientDrawable box(int top, int bottom) {
        GradientDrawable d = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{top, bottom});
        d.setCornerRadius(dp(18));
        d.setStroke(dp(1), line);
        return d;
    }

    private TextView chip(String s, int top, int bottom, View.OnClickListener l) {
        TextView t = text(s, 17);
        t.setGravity(Gravity.CENTER);
        t.setBackground(box(top, bottom));
        t.setElevation(dp(4));
        t.setOnClickListener(l);
        return t;
    }

    private TextView action(String s, boolean on, View.OnClickListener l) {
        TextView t = chip(s, a1, a2, l);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setMinHeight(dp(52));
        t.setEnabled(on);
        t.setAlpha(on ? 1f : 0.35f);
        return t;
    }

    private View row(String title, String sub, View.OnClickListener l) {
        LinearLayout r = column();
        r.setBackground(box(card, card));
        r.setPadding(dp(16), dp(12), dp(16), dp(12));
        r.setElevation(dp(4));
        r.addView(text(title, 16));
        TextView s = text(sub, 12);
        s.setAlpha(0.6f);
        r.addView(s);
        r.setOnClickListener(l);
        return r;
    }

    private void section(LinearLayout parent, String s) {
        TextView t = text(s, 13);
        t.setAlpha(0.55f);
        t.setPadding(dp(4), dp(10), 0, 0);
        add(parent, t);
    }

    private void toggle(LinearLayout parent, String title, String key, boolean def) {
        Switch s = new Switch(this);
        s.setText(title);
        s.setTextSize(16);
        s.setTextColor(Color.parseColor("#ECECF1"));
        s.setBackground(box(card, card));
        s.setPadding(dp(16), dp(16), dp(16), dp(16));
        s.setChecked(p.getBoolean(key, def));
        int[][] states = {{android.R.attr.state_checked}, {}};
        s.setThumbTintList(new ColorStateList(states, new int[]{a1, Color.parseColor("#9A9AA2")}));
        s.setTrackTintList(new ColorStateList(states, new int[]{a1, line}));
        s.setOnCheckedChangeListener((v, on) -> p.edit().putBoolean(key, on).apply());
        add(parent, s);
    }

    /** Temaya uyumlu pencere: koyu kart, yuvarlak kose */
    private Dialog sheet(String title, View body) {
        Dialog d = new Dialog(this);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout box = column();
        box.setBackground(box(card, card));
        box.setPadding(dp(16), dp(18), dp(16), dp(16));
        TextView t = text(title, 20);
        t.setPadding(dp(4), 0, 0, dp(4));
        box.addView(t);
        box.addView(body);
        d.setContentView(box);
        d.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        d.getWindow().setDimAmount(0.75f);
        d.show();
        d.getWindow().setLayout(getResources().getDisplayMetrics().widthPixels - dp(40), -2);
        return d;
    }

    private void choice(LinearLayout parent, String title, String key, String def, String... items) {
        add(parent, row(title, p.getString(key, def), v -> {
            LinearLayout list = column();
            ScrollView scroll = new ScrollView(this);
            scroll.addView(list);
            Dialog d = sheet(title, scroll);
            for (int i = 0; i < items.length; i++) {
                String item = items[i];
                boolean on = item.equals(p.getString(key, def));
                TextView o = chip(item, on ? a1 : bg, on ? a2 : bg, x -> {
                    p.edit().putString(key, item).apply();
                    d.dismiss();
                    draw();
                });
                o.setGravity(Gravity.CENTER_VERTICAL);
                o.setPadding(dp(16), 0, dp(16), 0);
                o.setMinHeight(dp(46));
                o.setElevation(0);
                if (key.equals("accent")) {
                    GradientDrawable dot = new GradientDrawable();
                    dot.setShape(GradientDrawable.OVAL);
                    dot.setColor(Color.parseColor(TOP[i]));
                    dot.setStroke(dp(1), Color.WHITE);
                    dot.setBounds(0, 0, dp(18), dp(18));
                    o.setCompoundDrawables(dot, null, null, null);
                    o.setCompoundDrawablePadding(dp(12));
                }
                LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(-1, -2);
                l.topMargin = dp(8);
                list.addView(o, l);
            }
        }));
    }

    private void input(LinearLayout parent, String title, String key, String def) {
        add(parent, row(title, p.getString(key, def), v -> {
            LinearLayout body = column();
            EditText e = new EditText(this);
            e.setSingleLine();
            e.setText(p.getString(key, def));
            e.setTextColor(Color.parseColor("#ECECF1"));
            e.setBackground(box(bg, bg));
            e.setPadding(dp(16), dp(14), dp(16), dp(14));
            add(body, e);
            LinearLayout buttons = new LinearLayout(this);
            add(body, buttons);
            Dialog d = sheet(title, body);
            LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(0, dp(48), 1);
            l.rightMargin = dp(10);
            buttons.addView(chip("İptal", bg, bg, x -> d.dismiss()), l);
            buttons.addView(action("Tamam", true, x -> {
                String val = e.getText().toString().trim();
                if (key.equals("vcode") && !val.matches("[1-9][0-9]{0,8}")) val = def;
                if (key.equals("apkName")) val = val.replaceAll("[/\\\\:*?\"<>|]", "_");
                p.edit().putString(key, val.isEmpty() ? def : val).apply();
                d.dismiss();
                draw();
            }), new LinearLayout.LayoutParams(0, dp(48), 1));
        }));
    }

    private String secret() { return getSharedPreferences("gh", MODE_PRIVATE).getString("token", ""); }

    private void editToken() {
        LinearLayout body = column();
        EditText e = new EditText(this);
        e.setSingleLine();
        e.setHint("github_pat_…");
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        e.setTextColor(Color.parseColor("#ECECF1"));
        e.setHintTextColor(Color.GRAY);
        e.setBackground(box(bg, bg));
        e.setPadding(dp(16), dp(14), dp(16), dp(14));
        add(body, e);
        TextView ok = action("Kaydet", true, null);
        add(body, ok);
        Dialog d = sheet("Erişim anahtarı", body);
        ok.setOnClickListener(v -> {
            getSharedPreferences("gh", MODE_PRIVATE).edit().putString("token", e.getText().toString().trim()).apply();
            d.dismiss();
            draw();
        });
    }

    private String key(String file) { return new File(getFilesDir(), file).isFile() ? "Yüklendi" : "Seçilmedi"; }

    private void pickFile(int req) {
        startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*")
                .addCategory(Intent.CATEGORY_OPENABLE), req);
    }

    private String folderName() {
        String t = p.getString("tree", null);
        return t == null ? "Seçilmedi" : DocumentsContract.getTreeDocumentId(Uri.parse(t)).replace("primary:", "Dahili depolama/");
    }

    private String name(Uri u) {
        try (android.database.Cursor c = getContentResolver().query(u,
                new String[]{android.provider.OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) return c.getString(0);
        }
        return "ZIP seçildi";
    }

    private String apkName() { return p.getString("apkName", "uygulama") + ".apk"; }

    private void pickFolder() {
        if (!busy) startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), FOLDER);
    }

    private void saveAs() {
        startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).setType(APK)
                .addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE, apkName()), SAVE);
    }

    private void saveToFolder() {
        String t = p.getString("tree", null);
        if (t == null) return;
        try {
            Uri tree = Uri.parse(t);
            Uri dir = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree));
            write(DocumentsContract.createDocument(getContentResolver(), dir, APK, apkName()));
        } catch (Exception e) {
            append("Klasöre kaydedilemedi: " + e);
        }
    }

    private void write(Uri to) throws IOException {
        try (OutputStream out = getContentResolver().openOutputStream(to)) {
            Files.copy(apk.toPath(), out);
        }
        saved = to;
        append("APK kaydedildi.");
    }

    private void install() {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(saved, APK)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
        } catch (Exception e) {
            append("Yükleyici açılamadı: " + e);
        }
    }

    private void append(String s) {
        runOnUiThread(() -> {
            log.append(s).append('\n');
            if (logView != null) {
                logView.setText(log);
                logScroll.post(() -> logScroll.fullScroll(View.FOCUS_DOWN));
            }
        });
    }

    private void compile(boolean remote) {
        busy = true;
        apk = null;
        saved = null;
        log.setLength(0);
        draw();
        new Thread(() -> {
            File result = null;
            try {
                if (remote) {
                    if (secret().isEmpty()) throw new IOException("Ayarlar → GitHub bölümünden erişim anahtarı gir");
                    result = new GitHub(getApplicationContext(), this::append,
                            p.getString("ghBuilder", "darknesslord19/Apkbuilder"), secret())
                            .build(p.getString("ghRepo", ""), p.getString("ghRef", ""), p.getBoolean("release", false));
                } else {
                    result = new Builder(getApplicationContext(), this::append).build(zip);
                }
                append("Başarılı!");
            } catch (Throwable e) {
                append("HATA: " + e);
            }
            File r = result;
            runOnUiThread(() -> {
                apk = r;
                busy = false;
                if (r != null) {
                    saveToFolder();
                    if (saved != null && p.getBoolean("autoInstall", false)) install();
                }
                draw();
            });
        }).start();
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        if (res != RESULT_OK || data == null) return;
        Uri u = data.getData();
        if (req == PICK) {
            zip = u;
            apk = null;
            saved = null;
        } else if (req == KEY || req == CERT) {
            try (InputStream in = getContentResolver().openInputStream(u)) {
                Files.copy(in, new File(getFilesDir(), req == KEY ? "key.pk8" : "cert.pem").toPath(),
                        java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException e) { append("Dosya okunamadı: " + e); }
        } else if (req == FOLDER) {
            getContentResolver().takePersistableUriPermission(u,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            p.edit().putString("tree", u.toString()).apply();
        } else if (req == SAVE && apk != null) {
            try { write(u); } catch (IOException e) { append("Kaydedilemedi: " + e); }
        }
        draw();
    }
}
