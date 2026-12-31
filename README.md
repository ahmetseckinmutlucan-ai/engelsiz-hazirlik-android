# Engelsiz Hazırlık

**Engelsiz Hazırlık**; Türkiye'de EKPSS, YKS (TYT/AYT), LGS, KPSS ve benzeri sınavlara hazırlanan görme engelli ve az gören bireyler için geliştirilmiş, tamamen ücretsiz, reklamsız ve erişilebilirlik öncelikli (accessibility-first) bir Android 15 (API 35) uygulamasıdır.

TalkBack, Jieshuo (Commentary Screen Reader), Braille ekranlar ve harici Bluetooth klavyelerle tam uyumlu çalışır. PDF, Word (`.docx`), EPUB (`.epub`) ve Türkçe düz metin (`.txt` — UTF-8 ve Windows-1254) kitaplarını cihaz içinde çevrimdışı olarak ayrıştırır.

---

## Temel Özellikler

- **Ücretsiz ve Çevrimdışı Ayrıştırma:** Çift sütunlu PDF okuma sırası, taranmış sayfalar için gömülü Google ML Kit OCR, Word altı çizili sözcük (`<w:u/>`) ve OMML matematik desteği, EPUB `<sup>`/`<sub>`/`<u>` koruma ve Windows-1254 Türkçe kodlama tespiti.
- **Türkçe Sınav Odaklı Seslendirme:** Matematiksel ifadeler için doğal Türkçe okuma (`x²` → "x kare", kesir sınırları), Romen rakamlı öncüllerin ("1. öncül, 2. öncül") dönüştürülmesi ve olumsuz soru kökü vurgusu.
- **Erişilebilirlik Standartları:** WCAG 2.2 AA (Sarı-Siyah temada AAA), en az 48dp (şıklarda 56dp) dokunma hedefleri, tek odaklı ayar anahtarları, TalkBack özel eylemleri ve okuma sırasını bölmeyen sessiz geri sayım sayacı.
- **İsteğe Bağlı Yapay Zeka (BYOK):** Ayarlar'dan kendi API anahtarınızı (ChatGPT, Gemini, Claude, Grok veya DeepSeek) cihazınızda şifrelenmiş olarak ekleyerek kırpılmış şekiller için sesli betimleme ve yanlış/boş sorular için adım adım sesli çözüm açıklaması alabilirsiniz.

---

## GitHub Actions Üzerinden `.apk` İndirme

Proje, `main` dalına her gönderimde otomatik olarak test çalıştırıp kurulabilir `.apk` dosyası üreten bir CI iş akışına (`.github/workflows/android-build.yml`) sahiptir:

1. GitHub deponuzda üst menüdeki **Actions** sekmesini açın.
2. Sol listeden **Engelsiz Hazırlık Android CI** iş akışını seçin.
3. Yeşil onay işaretiyle tamamlanmış en son çalıştırmaya tıklayın.
4. Sayfanın alt kısmındaki **Artifacts** bölümünden **`engelsiz-hazirlik-debug-apk`** paketini indirin.
5. İndirilen `.zip` dosyasını açın, içindeki `app-debug.apk` dosyasını Android telefonunuza aktarın ve kurun (gerekirse telefon ayarlarından "Bilinmeyen uygulamaları yükle" iznini onaylayın).

---

## Yerel Bilgisayarda Derleme ve Test

Projede Java 17+ ve Android SDK (API 35) kurulu olmalıdır:

```bash
./gradlew testDebugUnitTest lintDebug assembleDebug
```

Üretilen APK dosyası şu konumda yer alır:

`app/build/outputs/apk/debug/app-debug.apk`

> Uygulama, `google-services.json` veya herhangi bir API anahtarı eklenmeden de sıfır kurulumla derlenir ve **"Üye Olmadan Devam Et"** (yerel misafir) modunda tam işlevsel çalışır.

---

## İleride Firebase (`google-services.json`) Ekleme Adımları

Kullanıcıların kitaplıklarını, test ilerlemelerini ve notlarını cihazlar arasında bulutta eşitlemesini isterseniz Firebase'i daha sonra kolayca etkinleştirebilirsiniz:

1. [Firebase Console](https://console.firebase.google.com/) adresine gidip yeni bir proje oluşturun (veya mevcut projenizi seçin).
2. Projeye bir **Android uygulaması** ekleyin; paket adı olarak tam olarak **`com.engelsizhazirlik.app`** girin.
3. Firebase konsolundan indirilen **`google-services.json`** dosyasını proje içindeki şu konuma kopyalayın:
   `app/google-services.json`
4. Sol menüden **Build → Authentication → Sign-in method** bölümüne gidip kullanmak istediğiniz giriş yöntemlerini (E-posta/Şifre, Google, Apple) etkinleştirin.
5. **Build → Firestore Database** bölümünden Cloud Firestore veritabanını oluşturun ve kullanıcıların yalnızca kendi kayıtlarına (`users/{uid}/**`) erişebileceği güvenlik kurallarını tanımlayın.
6. `app/build.gradle.kts` dosyası `app/google-services.json` varlığını otomatik olarak algılayıp `com.google.gms.google-services` eklentisini etkinleştirir; ek kod değişikliği gerekmez. Uygulamayı yeniden derlediğinizde bulut girişi ve eşitleme aktif olur.
