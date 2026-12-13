# Kripto Trade Pro – Android başlangıç projesi

Bu depo Android için Kotlin + Jetpack Compose arayüz prototipini içerir.

## APK oluşturma
GitHub deposunda Actions sekmesine girip **Build Android APK** iş akışını çalıştırın. İşlem tamamlanınca workflow sayfasındaki Artifacts bölümünden `KriptoTradePro-debug-apk` dosyasını indirin. ZIP içindeki `app-debug.apk` dosyasını Android tablette açarak yükleyebilirsiniz.

## Mevcut sürümün sınırları
- Bu sürüm yalnızca arayüz prototipidir.
- Canlı Binance TR fiyat bağlantısı henüz eklenmemiştir.
- Sanal bakiye demo amaçlıdır; gerçek portföy değildir.
- Gerçek emir gönderimi veya API anahtarı kullanımı yoktur.
- Otomatik bot anahtarı yalnızca arayüz durumunu değiştirir; gerçek bir işlem motoru çalıştırmaz.

Sonraki aşama: güvenli sunucu API'si, doğrulanmış piyasa verisi, gerçek sanal işlem defteri, testler ve risk kontrolleri.
