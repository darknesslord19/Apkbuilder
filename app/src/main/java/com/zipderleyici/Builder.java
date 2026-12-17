package com.zipderleyici;

import android.content.Context;
import android.net.Uri;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import com.android.apksig.ApkSigner;
import com.android.tools.r8.*;
import java.io.*;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.*;
import java.security.cert.X509Certificate;
import java.util.*;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.*;

/** ZIP -> aapt2 -> ecj -> d8 -> imzali APK */
class Builder {
    private final Context ctx;
    private final Consumer<String> log;

    private final android.content.SharedPreferences p;

    Builder(Context ctx, Consumer<String> log) {
        this.ctx = ctx;
        this.log = log;
        p = ctx.getSharedPreferences("s", Context.MODE_PRIVATE);
    }

    File build(Uri zip) throws Exception {
        File work = new File(ctx.getCacheDir(), "build");
        delete(work);
        work.mkdirs();
        File last = new File(ctx.getFilesDir(), "last.apk");
        android.content.SharedPreferences cache = ctx.getSharedPreferences("c", Context.MODE_PRIVATE);
        String hash = fingerprint(zip);
        File signed = new File(work, "signed.apk");
        if (p.getBoolean("fast", true) && last.isFile() && hash.equals(cache.getString("hash", ""))) {
            log.accept("Değişiklik yok: önbellekteki APK kullanılıyor");
            Files.copy(last.toPath(), signed.toPath());
            return signed;
        }
        long start = System.currentTimeMillis();
        File src = dir(work, "src"), gen = dir(work, "gen"), classes = dir(work, "classes"), dex = dir(work, "dex");

        log.accept("1/5 ZIP açılıyor");
        unzip(zip, src);
        File manifest = findManifest(src);
        if (manifest == null) throw new IOException("AndroidManifest.xml bulunamadı");
        File main = manifest.getParentFile();
        File res = new File(main, "res");
        File java = new File(main, "java");
        if (!java.isDirectory()) java = new File(main, "src");

        prepareGradle(main, java, manifest);

        File androidJar = asset("android.jar");
        File stubs = asset("core-lambda-stubs.jar");
        String aapt2 = ctx.getApplicationInfo().nativeLibraryDir + "/libaapt2.so";

        log.accept("2/5 Kaynaklar derleniyor (aapt2)");
        File compiled = new File(work, "res.zip");
        File base = new File(work, "base.apk");
        List<String> link = new ArrayList<>(Arrays.asList(aapt2, "link",
                "-I", androidJar.getPath(), "--manifest", manifest.getPath(),
                "--java", gen.getPath(), "-o", base.getPath(),
                "--min-sdk-version", p.getString("minSdk", "26"),
                "--target-sdk-version", p.getString("targetSdk", "34"),
                "--version-code", p.getString("vcode", "1"),
                "--version-name", p.getString("vname", "1.0")));
        if (p.getBoolean("debuggable", true) && !p.getBoolean("optimize", false)) link.add("--debug-mode");
        if (res.isDirectory()) {
            run(aapt2, "compile", "--dir", res.getPath(), "-o", compiled.getPath());
            link.add(compiled.getPath());
        }
        File assets = new File(main, "assets");
        if (assets.isDirectory()) { link.add("-A"); link.add(assets.getPath()); }
        run(link.toArray(new String[0]));

        log.accept("3/5 Java derleniyor (ecj)");
        List<String> ecj = new ArrayList<>(Arrays.asList("-" + p.getString("java", "1.8"), "-proc:none",
                "-bootclasspath", androidJar + File.pathSeparator + stubs,
                "-d", classes.getPath()));
        if (!p.getBoolean("warnings", false)) ecj.add("-nowarn");
        ecj.add(p.getBoolean("optimize", false) ? "-g:none" : "-g");
        collect(java, ".java", ecj);
        collect(gen, ".java", ecj);
        StringWriter out = new StringWriter();
        PrintWriter pw = new PrintWriter(out);
        boolean ok = new org.eclipse.jdt.internal.compiler.batch.Main(pw, pw, false, null, null)
                .compile(ecj.toArray(new String[0]));
        if (!ok) throw new IOException("Java hataları:\n" + out);
        if (out.getBuffer().length() > 0) log.accept(out.toString());

        log.accept("4/5 DEX üretiliyor (d8)");
        List<String> classFiles = new ArrayList<>();
        collect(classes, ".class", classFiles);
        D8Command.Builder d8 = D8Command.builder()
                .addLibraryFiles(androidJar.toPath())
                .setMinApiLevel(Integer.parseInt(p.getString("minSdk", "26")))
                .setMode(p.getBoolean("release", false) || p.getBoolean("optimize", false) ? CompilationMode.RELEASE : CompilationMode.DEBUG)
                .setOutput(dex.toPath(), OutputMode.DexIndexed);
        for (String f : classFiles) d8.addProgramFiles(new File(f).toPath());
        D8.run(d8.build());

        log.accept("5/5 Paketleniyor ve imzalanıyor");
        File unsigned = new File(work, "unsigned.apk");
        pack(base, dex, unsigned);
        sign(unsigned, signed, true);
        Files.copy(signed.toPath(), last.toPath(), StandardCopyOption.REPLACE_EXISTING);
        cache.edit().putString("hash", hash).apply();
        log.accept("Süre: " + (System.currentTimeMillis() - start) / 1000 + " sn");
        if (p.getBoolean("clean", true)) {
            for (File f : new File[]{src, gen, classes, dex, base, compiled, unsigned}) delete(f);
        }
        return signed;
    }

    /** Gradle projesi: uyumsuzlari bastan bildir, paket adini build.gradle'dan al. */
    private void prepareGradle(File main, File java, File manifest) throws IOException {
        File module = main.getParentFile() == null ? null : main.getParentFile().getParentFile();
        if (module == null) return;
        File gradle = new File(module, "build.gradle");
        if (!gradle.isFile()) gradle = new File(module, "build.gradle.kts");
        if (!gradle.isFile()) return;
        String text = new String(Files.readAllBytes(gradle.toPath()), "UTF-8")
                .replaceAll("(?s)/\\*.*?\\*/", "").replaceAll("(?m)^\\s*//.*$", "");

        List<String> kotlin = new ArrayList<>();
        collect(java, ".kt", kotlin);
        boolean libraries = Pattern
                .compile("(?m)^\\s*(implementation|api)\\b").matcher(text).find();
        if (!kotlin.isEmpty() || libraries) {
            throw new IOException("Bu proje " + (kotlin.isEmpty() ? "harici kütüphane" : "Kotlin")
                    + " kullanıyor, telefonda derlenemez. Ana ekrandaki \"GitHub'da derle\" seçeneğini kullan.");
        }

        String xml = new String(Files.readAllBytes(manifest.toPath()), "UTF-8");
        if (xml.matches("(?s).*<manifest[^>]*\\spackage\\s*=.*")) return;
        Matcher m = Pattern
                .compile("(?:namespace|applicationId)\\s*=?\\s*[\"']([A-Za-z][\\w.]*)[\"']").matcher(text);
        if (!m.find()) throw new IOException("Paket adı build.gradle içinde bulunamadı");
        Files.write(manifest.toPath(),
                xml.replaceFirst("<manifest\\b", "<manifest package=\"" + m.group(1) + "\"").getBytes("UTF-8"));
        log.accept("Paket adı: " + m.group(1));
    }

    private void run(String... cmd) throws Exception {
        Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        copy(p.getInputStream(), out);
        if (p.waitFor() != 0) throw new IOException("aapt2 hatası:\n" + out);
    }

    private void unzip(Uri uri, File to) throws IOException {
        String root = to.getCanonicalPath() + File.separator;
        try (ZipInputStream in = new ZipInputStream(ctx.getContentResolver().openInputStream(uri))) {
            for (ZipEntry e; (e = in.getNextEntry()) != null; ) {
                File f = new File(to, e.getName());
                if (!f.getCanonicalPath().startsWith(root)) throw new IOException("Güvensiz ZIP yolu");
                if (e.isDirectory()) { f.mkdirs(); continue; }
                f.getParentFile().mkdirs();
                try (OutputStream o = new FileOutputStream(f)) { copy(in, o); }
            }
        }
    }

    private File findManifest(File d) {
        File m = new File(d, "AndroidManifest.xml");
        if (m.isFile()) return m;
        File[] list = d.listFiles();
        if (list != null) for (File f : list) {
            if (!f.isDirectory() || f.getName().equals("build")) continue;
            File r = findManifest(f);
            if (r != null) return r;
        }
        return null;
    }

    private void pack(File base, File dex, File out) throws IOException {
        try (ZipFile in = new ZipFile(base); ZipOutputStream o = new ZipOutputStream(new FileOutputStream(out))) {
            if (p.getBoolean("optimize", false)) o.setLevel(9);
            for (ZipEntry e : Collections.list(in.entries())) {
                ZipEntry n = new ZipEntry(e.getName());
                n.setMethod(e.getMethod());
                if (e.getMethod() == ZipEntry.STORED) {
                    n.setSize(e.getSize());
                    n.setCompressedSize(e.getSize());
                    n.setCrc(e.getCrc());
                }
                o.putNextEntry(n);
                try (InputStream i = in.getInputStream(e)) { copy(i, o); }
                o.closeEntry();
            }
            for (File f : dex.listFiles()) {
                o.putNextEntry(new ZipEntry(f.getName()));
                try (InputStream i = new FileInputStream(f)) { copy(i, o); }
                o.closeEntry();
            }
        }
    }

    void sign(File in, File out, boolean ownMinSdk) throws Exception {
        PrivateKey key;
        X509Certificate cert;
        File k = new File(ctx.getFilesDir(), "key.pk8"), c = new File(ctx.getFilesDir(), "cert.pem");
        if (k.isFile() != c.isFile()) throw new IOException("Anahtar ve sertifika birlikte yüklenmeli");
        if (k.isFile()) {
            key = KeyFactory.getInstance("RSA").generatePrivate(
                    new java.security.spec.PKCS8EncodedKeySpec(Files.readAllBytes(k.toPath())));
            try (InputStream i = new FileInputStream(c)) {
                cert = (X509Certificate) java.security.cert.CertificateFactory.getInstance("X.509").generateCertificate(i);
            }
        } else {
            KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
            ks.load(null);
            if (!ks.containsAlias("debug")) {
                KeyPairGenerator g = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_RSA, "AndroidKeyStore");
                g.initialize(new KeyGenParameterSpec.Builder("debug", KeyProperties.PURPOSE_SIGN)
                        .setKeySize(2048)
                        .setDigests(KeyProperties.DIGEST_SHA256, KeyProperties.DIGEST_SHA512)
                        .setSignaturePaddings(KeyProperties.SIGNATURE_PADDING_RSA_PKCS1)
                        .build());
                g.generateKeyPair();
            }
            key = (PrivateKey) ks.getKey("debug", null);
            cert = (X509Certificate) ks.getCertificate("debug");
        }
        ApkSigner.SignerConfig signer = new ApkSigner.SignerConfig.Builder("debug",
                key, Collections.singletonList(cert)).build();
        ApkSigner.Builder apksigner = new ApkSigner.Builder(Collections.singletonList(signer));
        // baskasinin APK'sinda minSdk kendi manifestinden okunur
        if (ownMinSdk) apksigner.setMinSdkVersion(Integer.parseInt(p.getString("minSdk", "26")));
        apksigner.setInputApk(in).setOutputApk(out)
                .setV1SigningEnabled(p.getBoolean("v1", true)).setV2SigningEnabled(true)
                .setV3SigningEnabled(p.getBoolean("v3", true))
                .build().sign();
    }

    private String fingerprint(Uri zip) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        List<InputStream> inputs = new ArrayList<>();
        inputs.add(ctx.getContentResolver().openInputStream(zip));
        for (String n : new String[]{"key.pk8", "cert.pem"}) {
            File f = new File(ctx.getFilesDir(), n);
            if (f.isFile()) inputs.add(new FileInputStream(f));
        }
        byte[] b = new byte[65536];
        for (InputStream i : inputs) {
            try (InputStream in = i) {
                for (int n; (n = in.read(b)) > 0; ) md.update(b, 0, n);
            }
        }
        md.update(new TreeMap<>(p.getAll()).toString().getBytes("UTF-8"));
        md.update(Long.toString(updated()).getBytes("UTF-8"));
        return Base64.getEncoder().encodeToString(md.digest());
    }

    private long updated() throws Exception {
        return ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0).lastUpdateTime;
    }

    private File asset(String name) throws Exception {
        File f = new File(ctx.getFilesDir(), name);
        if (f.isFile() && f.lastModified() > updated()) return f;
        try (InputStream i = ctx.getAssets().open(name); OutputStream o = new FileOutputStream(f)) { copy(i, o); }
        return f;
    }

    private static File dir(File parent, String name) {
        File f = new File(parent, name);
        f.mkdirs();
        return f;
    }

    private static void collect(File d, String ext, List<String> out) {
        File[] list = d.listFiles();
        if (list == null) return;
        for (File f : list) {
            if (f.isDirectory()) collect(f, ext, out);
            else if (f.getName().endsWith(ext)) out.add(f.getPath());
        }
    }

    private static void delete(File f) {
        File[] list = f.listFiles();
        if (list != null) for (File c : list) delete(c);
        f.delete();
    }

    private static void copy(InputStream i, OutputStream o) throws IOException {
        byte[] b = new byte[65536];
        for (int n; (n = i.read(b)) > 0; ) o.write(b, 0, n);
    }
}
