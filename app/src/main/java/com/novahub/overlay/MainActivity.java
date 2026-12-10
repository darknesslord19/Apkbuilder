package com.novahub.overlay;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

public class MainActivity extends Activity {

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        handleShare(getIntent());

        if (Settings.canDrawOverlays(this)) {
            // izin zaten var: simgeyi başlat ve çık
            startOverlay();
            finish();
            return;
        }

        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
        }

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setBackgroundColor(Color.parseColor("#070b1f"));
        box.setPadding(dp(28), dp(28), dp(28), dp(28));

        ImageView logo = new ImageView(this);
        logo.setImageResource(R.mipmap.ic_launcher);
        box.addView(logo, new LinearLayout.LayoutParams(dp(120), dp(120)));

        TextView t = new TextView(this);
        t.setText("NOVA Hub");
        t.setTextColor(Color.WHITE);
        t.setTextSize(26);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, dp(18), 0, dp(8));
        box.addView(t);

        TextView d = new TextView(this);
        d.setText("Ekranın üstünde yüzen kısayol simgesi.\nBaşlatmak için “Diğer uygulamaların üzerinde göster” iznini açman gerekir.");
        d.setTextColor(Color.parseColor("#9fb0d8"));
        d.setTextSize(14);
        d.setGravity(Gravity.CENTER);
        box.addView(d);

        Button btn = new Button(this);
        btn.setText("İzni aç ve başlat");
        btn.setTextColor(Color.WHITE);
        btn.setBackgroundColor(Color.parseColor("#6d28d9"));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(52));
        lp.topMargin = dp(28);
        btn.setOnClickListener(v -> {
            Intent i = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName()));
            startActivity(i);
        });
        box.addView(btn, lp);

        setContentView(box);
    }

    private void handleShare(Intent in) {
        try {
            if (in != null && Intent.ACTION_SEND.equals(in.getAction())) {
                String t = in.getStringExtra(Intent.EXTRA_TEXT);
                if (t != null && t.trim().length() > 0) OverlayService.deliverShared(t);
            }
        } catch (Exception ignored) {
        }
    }

    @Override
    protected void onNewIntent(Intent in) {
        super.onNewIntent(in);
        setIntent(in);
        handleShare(in);
        if (Settings.canDrawOverlays(this)) {
            startOverlay();
            finish();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (Settings.canDrawOverlays(this)) {
            startOverlay();
            finish();
        }
    }

    private void askBattery() {
        try {
            android.content.SharedPreferences sp = getSharedPreferences("nova", MODE_PRIVATE);
            android.os.PowerManager pm = (android.os.PowerManager) getSystemService(POWER_SERVICE);
            if (!sp.getBoolean("askedBatt", false) && !pm.isIgnoringBatteryOptimizations(getPackageName())) {
                sp.edit().putBoolean("askedBatt", true).apply();
                startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                        Uri.parse("package:" + getPackageName())));
            }
        } catch (Exception ignored) {
        }
    }

    private void startOverlay() {
        askBattery();
        Intent i = new Intent(this, OverlayService.class);
        startForegroundService(i);
        Toast.makeText(this, "NOVA Hub simgesi açıldı", Toast.LENGTH_SHORT).show();
    }
}
