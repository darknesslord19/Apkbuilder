package com.tubedock.app;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Sadece izin ister ve yüzen servisi başlatır. */
public class MainActivity extends Activity {

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
        }
        if (Settings.canDrawOverlays(this)) { launch(); return; }

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setBackgroundColor(Color.parseColor("#111111"));
        box.setPadding(dp(28), dp(28), dp(28), dp(28));
        TextView t = new TextView(this);
        t.setText("Tube Dock");
        t.setTextColor(Color.WHITE);
        t.setTextSize(26);
        t.setGravity(Gravity.CENTER);
        box.addView(t);
        TextView d = new TextView(this);
        d.setText("\nEkranın üstünde yüzmesi için “Diğer uygulamaların üzerinde göster” iznini açman gerekir.");
        d.setTextColor(Color.parseColor("#a8a8a8"));
        d.setTextSize(14);
        d.setGravity(Gravity.CENTER);
        box.addView(d);
        Button btn = new Button(this);
        btn.setText("İzni aç ve başlat");
        btn.setTextColor(Color.WHITE);
        btn.setBackgroundColor(Color.parseColor("#ff2d2d"));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(52));
        lp.topMargin = dp(28);
        btn.setOnClickListener(v -> startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:" + getPackageName()))));
        box.addView(btn, lp);
        setContentView(box);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (Settings.canDrawOverlays(this)) launch();
    }

    private void launch() {
        startForegroundService(new Intent(this, OverlayService.class));
        finish();
    }
}
