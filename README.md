# Kripto Trade Pro — Paper Trading

Android app with a black/yellow/white interface and a virtual trading prototype.

## Included
- Reads public Binance Spot 24-hour ticker data (USDT pairs) without API keys.
- Refreshes every 30 seconds while the app is open and bot is active.
- Ranks candidates using a simple momentum/liquidity pre-screen.
- Virtual portfolio starting at 10,000 USDT.
- Virtual positions only; no real Binance orders are sent.
- Basic demo exits: +3% take profit and -2% stop loss.
- Up to twelve concurrent virtual positions (4 columns × 3 rows in the home screen); nominal stake is 2% of virtual equity.

## Important limitations
- This is a prototype, not a profit predictor. Scores are a simple 24h momentum/liquidity screen, not a validated daily/weekly/monthly forecasting model.
- The The home screen now shows purchased virtual coins in a 4-column grid (up to 3 rows), followed by a searchable vertical list of eligible Binance USDT spot pairs. The former Daily/Weekly/Monthly opportunity tabs have been removed from the home screen.
- Android periodic refresh runs only while the app process is alive; this is not a cloud 24/7 bot. For true 24/7 operation, deploy a separate secure backend worker.
- Paper portfolio cash is persisted locally; open positions/history are currently in app memory and reset when the app process restarts.
- No API key or secret is required. Never put Binance credentials in the app or GitHub.


## Background mode (tablet screen off)
- Tap **ARKA PLAN BOTUNU BAŞLAT** in the app.
- Android starts a foreground data-sync service with an ongoing notification.
- The service acquires a partial CPU wake lock and scans public Binance USDT ticker data every 30 seconds while the service remains alive.
- Virtual positions, virtual cash, and the closed-trade journal are stored in app SharedPreferences and updated by the background service.
- Tap **BOTU DURAKLAT** to stop the service.
- Allow notifications and set the app battery usage to **Unrestricted / Don't optimize** in Android settings for best reliability.

### Android limitations
This is an on-device foreground-service design, not a guaranteed cloud 24/7 service. Android vendors may still stop apps due to battery management, memory pressure, force-stop, reboot, connectivity loss, or OS policy. The service does not automatically start after device reboot in this build. A force-stopped app cannot keep running. Continuous partial wake lock can increase battery use and device heat; keep the tablet plugged in and well ventilated.


## Build
The repository includes a GitHub Actions workflow. Push the files to the repository and download the APK from the workflow's Artifacts after a successful build. The project could not be compiled locally in this environment because Gradle is not installed; use the GitHub Actions build result to validate the Android build.


## 2.3.0 arayüz ve analiz güncellemesi
- Ana sayfada Ayarlar erişimi geri eklendi; tüm işlemleri sıfırlama açık pozisyonları ve geçmişi temizler, diğer uygulama ayarlarını korur.
- Coin satırlarında SANAL AL / SAT kontrolleri bulunur. Coin adına veya fiyatına dokununca detay ekranı açılır.
- Coin detay ekranında Binance mum verilerinden 15 dakika, 1 saat, 4 saat, 1 gün ve 1 hafta periyotları; mum grafiği, hacim çubukları, SMA 20, RSI 14 ve son mum OHLC değerleri gösterilir.
- Detay ekranından da sanal alım/satım yapılabilir. Gerçek borsa emri gönderilmez.


## 2.4.0 arayüz ve piyasa verileri

- Ana sayfada Türk bayrağı ve Ayarlar erişimi korunur.
- USD/TRY ve EUR/TRY referans kurları; gram altın tahmini ve BIST 100 günlük hacmi/değişimi üst bilgi kartlarında gösterilir.
- Döviz referans kurları Frankfurter/ECB verisinden, altın göstergesi GC=F altın vadeli işlem fiyatının USD/TRY ile gram karşılığına çevrilmesinden, BIST 100 verisi Yahoo Finance grafik verisinden alınır. Kaynakların gecikmesi ve erişilebilirliği değişebilir; kartta veri alınamazsa “—” görünür.
- Altın ve BIST kartlarındaki yeşil ▲ / kırmızı ▼ oklar günlük yüzde değişimi gösterir.
- Coin detay grafiğinde EMA 9/20/50/200, SMA 20/50, Bollinger Bantları ve VWAP seçilebilir; seçilen çizgiler mum grafiğine eklenir.
- Sanal alımda otomatik tutar kullanılmaz. Kullanıcı USDT tutarını girer ve “ALIMI ONAYLA” demeden pozisyon açılmaz. Minimum sanal alım 1 USDT'dir.
- Sürüm: 2.4.0 (versionCode 6).

Piyasa kartları bilgilendirme amaçlıdır; gecikmeli/üçüncü taraf veri kaynakları kullanır. Gerçek yatırım emri veya gerçek zamanlı borsa terminali değildir.


## 2.5.0 yenilikleri
- Ayarlar içinde JSON yedek oluşturma ve yedekten geri yükleme.
- İndirilen APK dosyasını seçerek Android paket yükleyicisiyle uygulama güncelleme.
- Günlük, haftalık, aylık, 6 aylık ve 1 yıllık dönemlere göre Fırsat Merkezi taraması.
- Kısa/uzun vadeli görünüm, teknik puan, RSI, dönem getirisi ve risk etiketi.
- Fırsat listesinden coin grafik sayfasına geçiş.

Fırsat puanı geçmiş fiyat ve hacim verilerinden türetilen bir tarama ölçüsüdür; gelecekteki getiriyi garanti etmez ve otomatik emir göndermez. Yedek dosyasını güvenli bir yerde saklayın.


## 2.5.0 yenilikleri
- Ayarlar içinde JSON yedek oluşturma ve yedekten geri yükleme.
- İndirilen APK dosyasını seçerek Android paket yükleyicisiyle uygulama güncelleme.
- Günlük, haftalık, aylık, 6 aylık ve 1 yıllık dönemlere göre Fırsat Merkezi taraması.
- Kısa/uzun vadeli görünüm, teknik puan, RSI, dönem getirisi ve risk etiketi.
- Fırsat listesinden coin grafik sayfasına geçiş.

Fırsat puanı geçmiş fiyat ve hacim verilerinden türetilen bir tarama ölçüsüdür; gelecekteki getiriyi garanti etmez ve otomatik emir göndermez. Yedek dosyasını güvenli bir yerde saklayın.


## 2.6.0 hazırlık — profesyonel ayarlar ve Paribu kimlik bilgileri (önceki sürüm)
- Ayarlar ekranı Paribu bağlantısı, Genel, Yedekleme ve Güncelleme bölümlerine ayrıldı.
- Paribu API Key ve Secret alanları eklendi; bilgiler Android Keystore destekli EncryptedSharedPreferences alanında saklanır.
- API Secret bilgileri JSON yedeğine dahil edilmez.
- Bu ara sürümde gerçek Paribu bağlantı testi/bakiye çekme henüz etkin değildir. Paribu'nun güncel API imza algoritması ve hesap-bakiye endpoint'i doğrulanmadan sahte bağlantı durumu gösterilmez.
- İlk bağlantı için Paribu'da sadece okuma yetkili API anahtarı kullanılmalıdır.

## 2.7.0 — Paribu HMAC bağlantı testi
- Paribu HMAC-SHA256 imzalı `GET /user/assets` isteği için bağlantı testi eklendi.
- API Key ve Secret, Android Keystore destekli EncryptedSharedPreferences içinde tutulur; JSON yedeğine dahil edilmez.
- Bağlantı testi yalnızca bakiye/varlık uç noktasını okur. Gerçek emir oluşturma, iptal ve otomatik alım-satım bu sürümde kapalıdır.
- Paribu API base URL: `https://api.paribu.com`. İstek başlıkları `Authorization`, `X-Signature` ve `X-Timestamp` kullanır.
- HMAC imza üretimi, timestamp + query + body metninin HMAC-SHA256/Base64 olarak imzalanması şeklindedir; Paribu'nun API dokümanındaki güncellemelerle yeniden doğrulanmalıdır.
- Bu proje gerçek Paribu hesabıyla test edilmemiştir. API yanıtı ve imza kabulü kullanıcının cihazında bağlantı testiyle doğrulanmalıdır.


## 2.8.0 – Paribu hesap senkronizasyonu

- HMAC bağlantı testini korur.
- Paribu varlık yanıtını esnek JSON ayrıştırma ile bakiye satırlarına dönüştürmeyi dener.
- Ayarlar > Paribu Bağlantısı bölümünde manuel bakiye senkronizasyonu ve varlık listesi gösterimi eklenmiştir.
- Yanıt şeması eşleşmezse uygulama bunu açıkça bildirir; tahmini bakiye üretmez.
- Gerçek emir gönderimi bu sürümde etkin değildir. Emir uç noktası ve imza kuralları doğrulanmadan canlı işlem açılmaz.


## 2.9.0 – Ana sayfa günlük piyasa hareketi
- Ana sayfaya az yer kaplayan iki sütunlu günlük hareket kartı eklendi.
- Mevcut piyasa listesinden 24 saatlik değişime göre en çok yükselen 5 ve en çok düşen 5 coin gösterilir.
- Satırlara dokunulduğunda ilgili coin detayına gidilir.
- Liste, ana piyasa verisi her yenilendiğinde (30 saniye) otomatik güncellenir.
- Bu sürümde sıralama mevcut coin veri kaynağı olan Binance USDT 24 saatlik ticker listesinden hesaplanır; Paribu piyasalarına özel sıralama olarak değerlendirilmemelidir.


## 2.9.1 – Profesyonel piyasa özeti
- Ana sayfadaki günlük yükselen/düşen coin alanı yeniden tasarlandı.
- Koyu premium kart, ayrı yeşil/kırmızı paneller, sıralama numaraları ve okunaklı yüzde değişimleri eklendi.
- Beşer coinlik liste kompakt tutuldu; satırlara dokunarak coin detayına geçiş korunmuştur.


## 2.9.2 – Paribu İşlem Merkezi

- Ana sayfaya Paribu İşlem Merkezi giriş kartı eklendi.
- Açık emirler, gerçekleşen alım-satım geçmişi ve hesap varlıkları için ayrı sekmeler eklendi.
- Veriler kaydedilmiş API anahtarıyla Paribu'dan okunur; ekran yenileme düğmesiyle yeniden senkronize edilir.
- Gerçek Paribu hesabı verileri, uygulamanın sanal Paper Trading portföyünden ayrı tutulur.
- Bu sürümde işlem merkezi salt okunurdur; gerçek emir gönderme/iptal etme ve canlı bot alım-satımı etkin değildir.
- Paribu API Secret Android Keystore destekli şifreli tercihlerde saklanır ve sohbet/yedek dosyasına aktarılmaz.


## 2.9.4 Grafik iyileştirmeleri
- Coin detayındaki Açılış/Yüksek/Düşük/Kapanış değerleri daha büyük ve renkli kartlara taşındı.
- Fiyat grafiğine sağ tarafta sayısal fiyat ölçeği eklendi.
- İki parmakla yakınlaştırma/uzaklaştırma ve tek parmakla yatay kaydırma eklendi.
