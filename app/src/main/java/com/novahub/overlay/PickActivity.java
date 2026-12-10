package com.novahub.overlay;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.net.Uri;
import android.os.Bundle;
import android.util.Base64;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;

public class PickActivity extends Activity {
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (b == null) {
            Intent i = new Intent(Intent.ACTION_GET_CONTENT);
            i.setType(backup() ? "*/*" : "image/*");
            i.addCategory(Intent.CATEGORY_OPENABLE);
            try {
                startActivityForResult(i, 7);
            } catch (Exception e) {
                finish();
            }
        }
    }

    private boolean backup() {
        return "backup".equals(getIntent().getStringExtra("mode"));
    }

    private String readText(Uri u) throws Exception {
        try (InputStream in = getContentResolver().openInputStream(u)) {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0 && bo.size() < 8 * 1024 * 1024) bo.write(buf, 0, n);
            return bo.toString("UTF-8");
        }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        String out = null;
        if (res == RESULT_OK && data != null && data.getData() != null) {
            try {
                out = backup() ? readText(data.getData()) : encode(data.getData());
            } catch (Throwable ignored) {
            }
        }
        OverlayService.pickDone();
        if (out != null) {
            if (backup()) OverlayService.deliverRestore(out);
            else OverlayService.deliverImage(out);
        }
        finish();
    }

    @Override
    protected void onDestroy() {
        OverlayService.pickDone();
        super.onDestroy();
    }

    private String encode(Uri u) throws Exception {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        try (InputStream in = getContentResolver().openInputStream(u)) {
            BitmapFactory.decodeStream(in, null, o);
        }
        int s = 1;
        while (Math.max(o.outWidth, o.outHeight) / s > 1024) s *= 2;
        o = new BitmapFactory.Options();
        o.inSampleSize = s;
        Bitmap bm;
        try (InputStream in = getContentResolver().openInputStream(u)) {
            bm = BitmapFactory.decodeStream(in, null, o);
        }
        if (bm == null) return null;
        int rot = 0;
        try (InputStream in = getContentResolver().openInputStream(u)) {
            int ori = new android.media.ExifInterface(in).getAttributeInt(
                    android.media.ExifInterface.TAG_ORIENTATION, 1);
            if (ori == 6) rot = 90;
            else if (ori == 3) rot = 180;
            else if (ori == 8) rot = 270;
        } catch (Throwable ignored) {
        }
        if (rot != 0) {
            Matrix m = new Matrix();
            m.postRotate(rot);
            bm = Bitmap.createBitmap(bm, 0, 0, bm.getWidth(), bm.getHeight(), m, true);
        }
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        bm.compress(Bitmap.CompressFormat.JPEG, 88, bo);
        return "data:image/jpeg;base64," + Base64.encodeToString(bo.toByteArray(), Base64.NO_WRAP);
    }
}
