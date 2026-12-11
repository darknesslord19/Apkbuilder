package com.notifbox.app;

import android.app.Notification;
import android.content.ComponentName;
import android.os.Bundle;
import android.os.Parcelable;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

/** Seçilen uygulamaların bildirimlerini yakalar, kutuya kaydeder, istenirse üst panelden kaldırır. */
public class NotifService extends NotificationListenerService {
    /** Uygulama açıkken arayüzü yenilemek için. */
    static volatile Runnable onNew;

    private static String str(CharSequence c) {
        return c == null ? "" : c.toString().trim();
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
            if ((n.flags & Notification.FLAG_GROUP_SUMMARY) != 0) return;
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

            s.add(p, who, txt, System.currentTimeMillis());
            if (s.hide()) cancelNotification(sbn.getKey());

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
