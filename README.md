# RemoteDesk – AnyDesk benzeri Android uzaktan erişim uygulaması

## Mimari

```
 Viewer (Android)                 Sinyal sunucusu (Node)              Host (Android)
 ────────────────                 ──────────────────────              ──────────────
 ID + şifre ──── connect ───────▶ şifre doğrula ───── incoming ─────▶ "İzin ver?" penceresi
                                                                      MediaProjection izni
 ◀──────────── accepted ───────── ◀─────────────────── accepted ───── ekran yakalama başlar
 ◀──────────── signal(offer) ──── ◀─────────────────── signal(offer)
 ──── signal(answer) ───────────▶ ───────────────────▶ signal(answer)
 ◀════════ WebRTC (STUN/TURN): video + DataChannel (şifreli, DTLS-SRTP) ════════▶
 dokunuş (0..1 koordinat) ───────────────────────────────────────────▶ ControlService
                                                                      (AccessibilityService)
```

- **Ekran görüntüsü sunucudan geçmez.** Sunucu sadece ID, şifre ve sinyalleşmeyi yönetir.
- **Video:** Host `ScreenCapturerAndroid` ile 720 px genişlikte, 30 fps yakalar, WebRTC ile yollar.
- **Kontrol:** Viewer dokunuşu `{"t":"tap","x":0.4,"y":0.7}` gibi normalize koordinatlarla DataChannel'dan yollar. Host bunu `AccessibilityService.dispatchGesture` ile uygular. Geri/Ana/Son uygulamalar için `performGlobalAction`, yazı için `ACTION_SET_TEXT` kullanılır.
- **Güvenlik:** wss (TLS), rastgele 8 karakter şifre, sunucuda zamanlama-güvenli karşılaştırma ve 5 hatalı denemede engelleme, her bağlantıda host kullanıcısının açık onayı, oturum boyunca kalıcı bildirim ve "Durdur" düğmesi.

## Kurulum

### 1) Sinyal sunucusu
```
cd server
npm install
PORT=8080 node server.js
```
Herkese açık kullanım için nginx/Caddy ile TLS (wss://) arkasına koyun.

### 2) TURN sunucusu (önerilir)
Farklı ağlardaki (mobil veri, CGNAT) cihazların çoğu doğrudan bağlanamaz. `coturn` kurun ve `Config.kt` içindeki `iceServers()` listesine ekleyin.

### 3) Android
1. `android/` klasörünü Android Studio ile açın (JDK 17, Android SDK 34).
2. `Config.kt` içindeki `SERVER_URL` değerini kendi sunucunuza çevirin.
3. Çalıştırın. İki telefonda da uygulamayı açın.
4. **Host telefonda** "Uzaktan kontrolü etkinleştir" ile Erişilebilirlik ayarlarından RemoteDesk'i açın.
5. Viewer telefonda host'un ID ve şifresini girip Bağlan'a basın; host'ta izin verin.

## Bilinen sınırlar / sonraki adımlar
- Host ekranı döndürülürse yakalama boyutu otomatik değişmez (yeniden başlatma gerekir).
- Sinyal bağlantısı uygulama arka plandayken Android tarafından kesilebilir; kalıcı erişim için sinyal bağlantısını ayrı bir foreground service'e taşıyın veya FCM ile uyandırın.
- Şifre yenileme bir sonraki uygulama açılışında sunucuya yansır.
- Henüz yok: dosya transferi, sohbet, ses, klavye kısayolları, çoklu dokunuş/pinch, kayıtlı cihazlar, kalite ayarı.
- Bu kod derlenip cihazda test edilmedi; ilk derlemede küçük düzeltmeler gerekebilir.
