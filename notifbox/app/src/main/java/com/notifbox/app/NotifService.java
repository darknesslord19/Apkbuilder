package com.notifbox.app;

import android.app.Notification;
import android.app.PendingIntent;
import android.content.ComponentName;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Parcelable;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** Seçilen uygulamaların bildirimlerini yakalar, kutuya kaydeder, istenirse üst panelden kaldırır. */
public class NotifService extends NotificationListenerService {
    /** Uygulama açıkken arayüzü yenilemek için. */
    static volatile Runnable onNew;

    /** Bildirime basınca ilgili sohbeti açmak için son bildirimlerin açma niyetleri (bellekte). */
    private static final Map<Long, PendingIntent> OPEN = Collections.synchronizedMap(
            new LinkedHashMap<Long, PendingIntent>() {
                @Override
                protected boolean removeEldestEntry(Map.Entry<Long, PendingIntent> e) {
                    return size() > 300;
                }
            });

    static PendingIntent openIntent(long id) {
        return OPEN.get(id);
    }

    private final Handler main = new Handler(Looper.getMainLooper());

    private static String str(CharSequence c) {
        return c == null ? "" : c.toString().trim();
    }

    /** Üst panelden kaldırır; bazı uygulamalar hemen yeniden gönderdiği için bir kez daha dener. */
    private void hide(final String key) {
        try {
            cancelNotification(key);
        } catch (Throwable t) {
        }
        main.postDelayed(new Runnable() {
            @Override
            public void run() {
                try {
                    cancelNotification(key);
                } catch (Throwable t) {
                }
            }
        }, 500);
    }

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        try {
            String p = sbn.getPackageName();
            if (p == null || p.equals(getPackageName())) return;
            Store s = Store.get(this);
            if (!s.apps().contains(p)) return;

            Notification n = sbn.getNotification();
            if (n == null) return;

            // Grup özeti ("3 yeni mesaj") kaydedilmez ama panelde kalmasın diye kaldırılır.
            if ((n.flags & Notification.FLAG_GROUP_SUMMARY) != 0) {
                if (s.hide()) hide(sbn.getKey());
                return;
            }
            if (sbn.isOngoing() || (n.flags & Notification.FLAG_FOREGROUND_SERVICE) != 0) return;
            Bundle e = n.extras;
            if (e == null) return;

            String who = str(e.getCharSequence(Notification.EXTRA_TITLE));
            String txt = str(e.getCharSequence(Notification.EXTRA_BIG_TEXT));
            if (txt.isEmpty()) txt = str(e.getCharSequence(Notification.EXTRA_TEXT));

            Parcelable[] ms = e.getParcelableArray(Notification.EXTRA_MESSAGES);
            if (ms != null && ms.length > 0 && ms[ms.length - 1] instanceof Bundle) {
                Bundle b = (Bundle) ms[ms.length - 1];
                String t = str(b.getCharSequence("text"));
                if (!t.isEmpty()) {
                    txt = t;
                    String sender = str(b.getCharSequence("sender"));
                    if (!sender.isEmpty() && !sender.equals(who)) txt = sender + ": " + txt;
                }
            }
            if (who.isEmpty() && txt.isEmpty()) return;

            long id = s.add(p, who, txt, System.currentTimeMillis());
            if (id > 0 && n.contentIntent != null) OPEN.put(id, n.contentIntent);
            if (s.hide()) hide(sbn.getKey());

            Runnable r = onNew;
            if (r != null) r.run();
        } catch (Throwable t) {
            // Servis hiçbir durumda çökmemeli.
        }
    }

    @Override
    public void onListenerDisconnected() {
        try {
            NotificationListenerService.requestRebind(new ComponentName(this, NotifService.class));
        } catch (Throwable t) {
        }
    }
}
