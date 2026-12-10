package com.novahub.overlay;

import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

final class Backup {
    private Backup() {
    }

    static boolean write(Context c, String json) {
        String name = "nova-hub-yedek-" + new SimpleDateFormat("yyyy-MM-dd-HHmm", Locale.US).format(new Date()) + ".json";
        byte[] data = json.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                ContentValues v = new ContentValues();
                v.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
                v.put(MediaStore.MediaColumns.MIME_TYPE, "application/json");
                v.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/NOVA");
                Uri u = c.getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
                if (u == null) throw new Exception("insert");
                try (OutputStream o = c.getContentResolver().openOutputStream(u)) {
                    o.write(data);
                }
                return true;
            }
        } catch (Exception ignored) {
        }
        try {
            File d = c.getExternalFilesDir(null);
            if (d == null) d = c.getFilesDir();
            File f = new File(d, name);
            try (FileOutputStream o = new FileOutputStream(f)) {
                o.write(data);
            }
            return true;
        } catch (Exception e) {
            return false;
        }
    }
}
