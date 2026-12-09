# Darknes Lord

Telefonda çalışan, yapay zekâ destekli bir Android stüdyosu: sohbet, canlı web önizlemesi, APK/ELF analizi, ADB merkezi ve **Termux** üzerinden gerçek komut çalıştırma.

## Özellikler

- **Yapay zekâ API'leri:** OpenAI uyumlu (OpenAI, OpenRouter, Groq, Gemini, Ollama…) ve Anthropic. Yanıtlar akışlı gelir; istekler uygulama içinden yapıldığı için CORS sorunu yoktur.
- **Termux entegrasyonu:** Yapay zekânın verdiği `termux` kod bloklarını tek dokunuşla çalıştırın, çıktıyı yapay zekâya geri gönderin. İsteğe bağlı **ajan modu** komutları otomatik çalıştırır.
- **Terminal, ADB Merkezi, Eklentiler:** hepsi Termux üzerinden çalışır (`pkg install` ile kotlin, jadx, apktool, android-tools, binutils…).
- **Canlı HTML önizleme:** `html` kod blokları anında sandbox'lı bir çerçevede çalışır.
- Görsel/dosya ekleme, sohbet geçmişi, tema rengi.

## APK'yı indirme

Her `oodleco` dalı gönderiminde GitHub Actions APK'yı derler:

- **Releases → "Darknes Lord (son derleme)"** altından `DarknesLord.apk` dosyasını indirin, ya da
- **Actions → son çalışma → Artifacts → DarknesLord-APK**.

APK sabit bir anahtarla imzalanır; yeni sürümler eskisinin üzerine güncelleme olarak kurulur.

## Termux kurulumu (bir kez)

1. Termux'u **F-Droid** veya **GitHub** sürümünden kurun.
2. Termux'ta şunu çalıştırın:
   ```sh
   mkdir -p ~/.termux && echo "allow-external-apps=true" >> ~/.termux/termux.properties && termux-reload-settings
   ```
3. Darknes Lord → Ayarlar → **Termux kurulumu** → **İzin iste** → izni verin → **Bağlantıyı test et**.

## API ayarı

Ayarlar → sağlayıcıyı seçin, API anahtarını yazın, modeli seçin (veya **Getir** ile listeleyin). Anahtar yalnızca cihazda saklanır.

## Yerelde derleme

```sh
gradle assembleRelease   # Gradle 8.7+, JDK 17, Android SDK 34
```

> Not: `app/oodleco.keystore` kişisel kullanım içindir; herkese açık dağıtım yapacaksanız kendi anahtarınızı üretin.

## Güvenlik notu

Köprü yöntemleri yalnızca ana sayfanın bildiği rastgele bir jetonla çalışır; önizleme çerçevelerindeki (yapay zekâ üretimi) kod Termux'a erişemez. Ajan modu komutları onaysız çalıştırır — yalnızca güvendiğiniz model/sağlayıcıyla kullanın.
