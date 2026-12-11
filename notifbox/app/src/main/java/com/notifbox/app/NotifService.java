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
    /** Servis sisteme gerçekten bağlı mı, kaç bildirim gördü (ayarlarda tanı için). */
    static volatile boolean connected;
    static volatile int seen;
    static volatile String lastSeen = "";
    /** Gizleme sonuçları: kaldırılan, kaldırılamayan ve son başarısızlığın nedeni. */
    static volatile int hideOk;
    static volatile int hideFail;
    static volatile String hideInfo = "";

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

    private void cancelQuiet(String key) {
        try {
            cancelNotification(key);
        } catch (Throwable t) {
        }
    }

    /**
     * Üst panelden kaldırır. Bazı uygulamalar bildirimi hemen yeniden gönderdiği için birkaç kez dener,
     * en sonda gerçekten kalkıp kalmadığına bakıp sonucu kaydeder.
     */
    private void hide(final String key, final String pkg) {
        cancelQuiet(key);
        main.postDelayed(new Runnable() {
            @Override
            public void run() {
                cancelQuiet(key);
            }
        }, 400);
        main.postDelayed(new Runnable() {
            @Override
            public void run() {
                try {
                    StatusBarNotification[] a = getActiveNotifications(new String[]{key});
                    if (a != null && a.length > 0) {
                        hideFail++;
                        Notification x = a[0].getNotification();
                        hideInfo = pkg + " bayrak=" + Integer.toHexString(x.flags)
                                + (a[0].isClearable() ? "" : " silinemez");
                        cancelQuiet(key);
                    } else {
                        hideOk++;
                    }
                } catch (Throwable t) {
                }
            }
        }, 1500);
    }

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        handle(sbn, -1);
    }

    @Override
    public void onListenerConnected() {
        connected = true;
        try {
            // Servis kapalıyken gelip panelde kalan bildirimleri de topla.
            long base = Store.get(this).lastTs();
            StatusBarNotification[] a = getActiveNotifications();
            if (a != null) {
                for (StatusBarNotification x : a) handle(x, base);
            }
        } catch (Throwable t) {
        }
    }

    /** base >= 0 ise tarama modu: base'den eski bildirimler kaydedilmez ama gizlenir. */
    private void handle(StatusBarNotification sbn, long base) {
        try {
            String p = sbn.getPackageName();
            if (p == null || p.equals(getPackageName())) return;
            if (base < 0) {
                seen++;
                lastSeen = p;
            }
            Store s = Store.get(this);
            if (!s.apps().contains(p)) return;

            Notification n = sbn.getNotification();
            if (n == null) return;
            boolean doHide = s.hide();

            // Grup özeti ("3 yeni mesaj") kaydedilmez ama panelde kalmasın diye kaldırılır.
            if ((n.flags & Notification.FLAG_GROUP_SUMMARY) != 0) {
                if (doHide) hide(sbn.getKey(), p);
                return;
            }
            if (sbn.isOngoing() || (n.flags & Notification.FLAG_FOREGROUND_SERVICE) != 0) {
                if (doHide) {
                    hideFail++;
                    hideInfo = p + " sürekli bildirim (kaldırılamaz)";
                }
                return;
            }

            boolean added = false;
            try {
                added = capture(sbn, n, s, p, base);
            } catch (Throwable t) {
                // Kayıt başarısız olsa bile bildirim yine de gizlenir.
            }
            if (doHide) hide(sbn.getKey(), p);
            if (added) {
                Runnable r = onNew;
                if (r != null) r.run();
            }
        } catch (Throwable t) {
            // Servis hiçbir durumda çökmemeli.
        }
    }

    private boolean capture(StatusBarNotification sbn, Notification n, Store s, String p, long base) {
        Bundle e = n.extras;
        if (e == null) return false;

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
        if (who.isEmpty() && txt.isEmpty()) return false;

        // Sohbet adı: grup başlığı varsa o, yoksa bildirim başlığı.
        String conv = str(e.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE));
        if (conv.isEmpty()) {
            conv = who;
            int at = conv.indexOf(" @ ");
            int co = conv.indexOf(": ");
            if (at > 0) conv = conv.substring(at + 3);
            else if (co > 0) conv = conv.substring(0, co);
        }
        conv = conv.replaceAll("\\s*\\(\\d+[^)]*\\)\\s*$", "").trim();
        if (conv.isEmpty()) conv = who;

        long ts = sbn.getPostTime() > 0 ? sbn.getPostTime() : System.currentTimeMillis();
        if (base >= 0 && ts <= base) return false;
        long id = s.add(p, who, conv, txt, ts);
        if (id > 0 && n.contentIntent != null) OPEN.put(id, n.contentIntent);
        return id > 0;
    }

    @Override
    public void onListenerDisconnected() {
        connected = false;
        try {
            NotificationListenerService.requestRebind(new ComponentName(this, NotifService.class));
        } catch (Throwable t) {
        }
    }
}
