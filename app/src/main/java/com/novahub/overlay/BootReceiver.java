package com.novahub.overlay;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.provider.Settings;

public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent in) {
        try {
            if (c.getSharedPreferences("nova", Context.MODE_PRIVATE).getBoolean("enabled", false)
                    && Settings.canDrawOverlays(c)) {
                c.startForegroundService(new Intent(c, OverlayService.class));
            }
        } catch (Exception ignored) {
        }
    }
}
