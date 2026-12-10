package com.tubedock.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.os.IBinder;
import android.os.PowerManager;

/** Uygulama arka plandayken sesin kesilmemesi için ön plan servisi. */
public class KeepAliveService extends Service {
    private PowerManager.WakeLock wl;

    @Override
    public int onStartCommand(Intent i, int f, int id) {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        nm.createNotificationChannel(new NotificationChannel("td", "Tube Dock", NotificationManager.IMPORTANCE_LOW));
        PendingIntent pi = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification n = new Notification.Builder(this, "td")
                .setSmallIcon(R.drawable.ic_stat)
                .setContentTitle("Tube Dock")
                .setContentText("Arka planda oynatılıyor")
                .setContentIntent(pi)
                .setOngoing(true)
                .build();
        startForeground(7, n);
        if (wl == null) {
            wl = ((PowerManager) getSystemService(POWER_SERVICE)).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "tubedock:play");
            wl.setReferenceCounted(false);
            wl.acquire(6 * 60 * 60 * 1000L);
        }
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        if (wl != null && wl.isHeld()) wl.release();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent i) { return null; }
}
