package com.zipderleyici;

import android.content.Context;
import android.util.Base64;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.*;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.function.Consumer;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/** Depoyu GitHub Actions'ta derletir, APK'yi indirip telefonda imzalar. */
class GitHub {
    private static final String BRANCH = "zip-derleyici-istek";
    private final Context ctx;
    private final Consumer<String> log;
    private final String api, token;

    GitHub(Context ctx, Consumer<String> log, String builderRepo, String token) {
        this.ctx = ctx;
        this.log = log;
        this.api = "https://api.github.com/repos/" + builderRepo;
        this.token = token;
    }

    File build(String input, String ref, boolean release) throws Exception {
        String repo = input.trim().replaceFirst("^https?://github\\.com/", "").replaceFirst("(\\.git)?/?$", "");
        if (!repo.matches("[\\w.-]+/[\\w.-]+")) throw new IOException("Depo adresi kullanıcı/depo olmalı");
        if (!ref.matches("[\\w./-]*")) throw new IOException("Geçersiz dal adı");

        log.accept("İstek gönderiliyor: " + repo);
        String sha = null;
        try {
            sha = json("GET", api + "/contents/request.json?ref=" + BRANCH, null).getString("sha");
        } catch (FileNotFoundException first) {
            // ilk istek
        }
        String request = new JSONObject().put("repo", repo).put("ref", ref)
                .put("release", release).put("time", System.currentTimeMillis()).toString();
        JSONObject body = new JSONObject().put("message", "Derleme istegi: " + repo).put("branch", BRANCH)
                .put("content", Base64.encodeToString(request.getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP));
        if (sha != null) body.put("sha", sha);
        String commit = json("PUT", api + "/contents/request.json", body).getJSONObject("commit").getString("sha");

        long id = waitFor(commit);
        JSONArray list = json("GET", api + "/actions/runs/" + id + "/artifacts", null).getJSONArray("artifacts");
        if (list.length() == 0) throw new IOException("APK bulunamadı");

        log.accept("APK indiriliyor");
        File work = new File(ctx.getCacheDir(), "github");
        work.mkdirs();
        File raw = new File(work, "raw.apk"), signed = new File(work, "signed.apk");
        raw.delete();
        try (ZipInputStream zip = new ZipInputStream(open("GET", list.getJSONObject(0).getString("archive_download_url"), null))) {
            for (ZipEntry e; (e = zip.getNextEntry()) != null; ) {
                if (!e.getName().endsWith(".apk")) continue;
                Files.copy(zip, raw.toPath());
                break;
            }
        }
        if (!raw.isFile()) throw new IOException("İndirilen pakette APK yok");
        log.accept("Telefonda imzalanıyor");
        new Builder(ctx, log).sign(raw, signed, false);
        return signed;
    }

    private long waitFor(String commit) throws Exception {
        String last = "";
        for (int i = 0; i < 360; i++) {
            Thread.sleep(5000);
            JSONArray runs = json("GET", api + "/actions/runs?head_sha=" + commit, null).getJSONArray("workflow_runs");
            if (runs.length() == 0) {
                if (i > 24) throw new IOException("Derleme başlamadı. Depoda Actions açık mı?");
                continue;
            }
            JSONObject run = runs.getJSONObject(0);
            String status = run.getString("status");
            if (!status.equals(last)) log.accept("GitHub: " + status);
            last = status;
            if (!status.equals("completed")) continue;
            if (run.getString("conclusion").equals("success")) return run.getLong("id");
            showError(run.getLong("id"));
            throw new IOException("GitHub derlemesi başarısız");
        }
        throw new IOException("Zaman aşımı (30 dakika)");
    }

    private void showError(long id) {
        try {
            long job = json("GET", api + "/actions/runs/" + id + "/jobs", null)
                    .getJSONArray("jobs").getJSONObject(0).getLong("id");
            String[] lines = read(open("GET", api + "/actions/jobs/" + job + "/logs", null)).split("\n");
            int shown = 0;
            for (String line : lines) {
                if (shown < 40 && (line.contains("error:") || line.contains("What went wrong")
                        || line.contains("> ") && line.contains("fail") || line.contains("e: file"))) {
                    log.accept(line.length() > 29 ? line.substring(29) : line);
                    shown++;
                }
            }
            if (shown == 0) for (int i = Math.max(0, lines.length - 30); i < lines.length; i++) log.accept(lines[i]);
        } catch (Exception e) {
            log.accept("Günlük alınamadı: " + e.getMessage());
        }
    }

    private JSONObject json(String method, String url, JSONObject body) throws Exception {
        return new JSONObject(read(open(method, url, body)));
    }

    private InputStream open(String method, String url, JSONObject body) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setInstanceFollowRedirects(false);
        c.setConnectTimeout(20000);
        c.setReadTimeout(60000);
        c.setRequestMethod(method);
        c.setRequestProperty("Accept", "application/vnd.github+json");
        c.setRequestProperty("Authorization", "Bearer " + token);
        if (body != null) {
            c.setDoOutput(true);
            try (OutputStream o = c.getOutputStream()) { o.write(body.toString().getBytes(StandardCharsets.UTF_8)); }
        }
        int code = c.getResponseCode();
        if (code == 302) {
            // indirme adresi baska sunucuda: anahtar oraya gonderilmez
            return new URL(c.getHeaderField("Location")).openStream();
        }
        if (code == 404) throw new FileNotFoundException("GitHub 404: depo/dal yok ya da anahtarın yetkisi yok");
        if (code >= 300) throw new IOException("GitHub hatası " + code + (code == 401 || code == 403 ? ": erişim anahtarını kontrol et" : ""));
        return c.getInputStream();
    }

    private static String read(InputStream in) throws IOException {
        try (InputStream i = in; ByteArrayOutputStream o = new ByteArrayOutputStream()) {
            byte[] b = new byte[65536];
            for (int n; (n = i.read(b)) > 0; ) o.write(b, 0, n);
            return o.toString("UTF-8");
        }
    }
}
