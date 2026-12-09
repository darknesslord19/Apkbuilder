# Darknes Lord

Gömülü gerçek Termux motoru (bash, pkg/apt, terminal) olan, yapay zekâ API'leriyle çalışan Türkçe arayüz.

## Kurulum
1. Cihazda **resmi Termux varsa önce kaldırın** (aynı paket adı `com.termux`; gerekirse `~` yedeğini alın).
2. Releases > `oodleco-latest` içinden **DarknesLord-arm64.apk** dosyasını kurun (çoğu telefon). Olmazsa `universal`.
3. İlk açılışta terminal motoru birkaç dakika hazırlanır.

## Derleme
`.github/workflows/build.yml`: Termux v0.118.3 kaynağını alır, `overlay/` ekini `scripts/apply_overlay.py` ile uygular ve APK üretir. `legacy/` eski WebView sürümüdür.

## Lisans
Termux'tan türetildiği için GPLv3.
