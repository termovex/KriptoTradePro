## 2.9.32 – Kıymetli maden veri bağlantısı güçlendirildi
- Altın, gümüş ve bakır fiyatlarında Yahoo Finance chart API için query1/query2 yedek sunucu denemesi eklendi.
- Güncel piyasa fiyatı dönmediğinde son geçerli günlük mum kapanışı kullanılır.
- Altın ve gümüş için alternatif Yahoo sembolleri denenir; mevcut alış/satış ekran düzeni korunur.

# KriptoTradePro 2.9.18 — Ayrı Döviz ve Kıymetli Maden Bot Merkezleri

Android/Kotlin + Jetpack Compose application. This release adds an automatic **paper-only** trading cycle to the existing background market scanner.

## 2.9.16 changes
- Compact dashboard market tiles for USD/TRY, EUR/TRY, gram gold, gram silver, copper per kg, and BIST volume.
- Green up / red down daily arrows when previous-close data is available; neutral arrow when unavailable.
- Larger OFF button now stops the market monitor service before closing the app.

## 2.9.10 changes
- Bot settings must be saved and explicitly approved in Settings > Genel before the paper engine can place automatic virtual orders.
- The bot scans public Binance Spot USDT ticker data every 30 seconds and displays up to five qualifying watchlist candidates.
- The paper engine can open up to five virtual positions, using the configured percentage of initial virtual capital per position.
- Default entry screen: score >= 72, 24-hour change between +1% and +7%, quote volume >= 2,000,000 USDT. Minimum score and volume are configurable in Settings > Genel; the 24-hour change band is fixed in this version.
- Default exits: -2% hard stop; at +3% profit the trailing stop activates; sell after a 1.5% pullback from the highest observed price after activation. These are configurable.
- Simulation fee assumption: 0.10% on each side. It is an illustrative model and should be checked against actual exchange fees before any real-trading use.
- Positions, peak prices, trailing-stop state, virtual cash, and trade history persist in local SharedPreferences.
- USD/TL capital entry shows the opposite-currency equivalent using the app's latest Frankfurter/ECB reference rate. It is a reference rate, not a guaranteed exchange execution rate.
- Main-screen portfolio figures use compact number formatting; OFF closes the app UI while the foreground bot service may continue running.
- Settings tabs are ordered General, Paribu connection, News, Backup, Update. Paribu's GM news page is embedded in the app.

## Safety and limitations
- The automatic engine is **virtual only**. It does not call Paribu order endpoints and does not submit real exchange orders.
- Market symbols and ticker prices used by the paper engine are Binance USDT public-market data, not Paribu TRY order-book prices.
- The score is a simple 24-hour momentum/liquidity pre-screen, not a validated prediction model. No profit is guaranteed.
- The Android foreground service scans while Android allows it to run. This is not a guaranteed cloud 24/7 bot; battery policies, force-stop, reboot, memory pressure, and connectivity can interrupt it.
- API credentials are not required for the paper bot. Do not share API secrets in chat or add withdrawal/transfer permissions to exchange API keys.

## Build
The repository includes a GitHub Actions workflow that runs `gradle :app:assembleRelease` using Gradle 8.9 and Java 17, signed with the permanent release keystore stored in GitHub Actions Secrets. Gradle is not installed in the editing environment, so the Android APK build has **not** been verified locally. Run the GitHub Actions workflow and install the resulting APK over the existing app only if its signing key matches.


## 2.9.16
- Coin başına otomatik alım tutarı en fazla sanal portföy sermayesinin %10’u.
- Otomatik alımlarda toplam bağlı sermaye en fazla başlangıç sanal sermayesinin %50’si.
- Aynı anda en fazla 5 açık pozisyon.
- İlk açılışta önceki %2 işlem büyüklüğü ayarı bir kez %10 varsayılanına yükseltilir.

## 2.9.17 – Döviz ve değerli metal sanal botları
- Akıllı Bot Merkezi'ne ayrı Döviz & Değerli Metaller Botları ekranı eklendi.
- Sermaye havuzu toplam sanal sermayenin %50'sidir; havuz içi dağılım USD %20, EUR %20, altın %25, gümüş %20, bakır %15.
- USD/TRY, EUR/TRY, GBP/TRY, CHF/TRY, JPY/TRY, altın, gümüş ve bakır fiyatları Yahoo Finance piyasa verisi üzerinden izlenir. İlk sürümde GBP/CHF/JPY izleme amaçlıdır; sanal işlem dağılımına USD ve EUR dahildir.
- Ayrı sanal nakit ve pozisyon kayıtları kullanılır. Kurallar: -%2 zarar kes, +%3'te takip stopu etkinleştirme, zirveden %1,5 geri çekilmede satış, işlem başına %0,10 simülasyon maliyeti.
- Otomatik sanal tarama ekran açıkken beş dakikada bir çalışır. Ekran/uygulama kapalıyken kesintisiz arka plan otomasyonu bu sürümde yoktur.
- Gerçek döviz/emtia emirleri gönderilmez; gerçek işlem bağlantısı henüz eklenmemiştir.


## 2.9.18 — Arayüz ve bot ayrımı
- Döviz Bot Merkezi ile Kıymetli Maden Bot Merkezi ayrı ekranlar ve ayrı sanal portföy kayıtları kullanır.
- Toplam sanal sermayenin %25’i döviz, %25’i kıymetli maden botuna ayrılır; kripto botu için %50 korunur.
- Ana ekranda Akıllı Bot ve Fırsat Merkezi yan yana; döviz ve kıymetli maden merkezleri ayrı kısa yollarla sunulur.
- Ana ekrandaki makro piyasa şeridi daraltıldı.
- Derleme bu ortamda doğrulanamadı; Gradle/gradlew mevcut değil.


## 2.9.20 — Kalıcı imza ve uygulama içinden güncelleme
- Android paket kimliği `com.kriptotradepro` korunur. `versionCode` 31'e yükseltildi.
- Güncelleme ekranı APK seçip Android paket yükleyicisini açar; aynı imza ile kurulan sürümlerde uygulama verileri silinmeden güncellenir.
- GitHub Actions artık kalıcı release keystore ile imzalı APK üretir. Keystore ve parolalar GitHub Actions Secrets içinde saklanmalıdır.

### İlk kurulum için kalıcı imza (bir kez)
1. Kendi bilgisayarında bir release anahtarı üret: `keytool -genkeypair -v -keystore kriptotradepro-release.jks -keyalg RSA -keysize 2048 -validity 10000 -alias kriptotradepro`
2. Keystore dosyasını Base64'e çevir ve çıktıyı GitHub repository Settings → Secrets and variables → Actions bölümünde `KTP_KEYSTORE_BASE64` adıyla kaydet. Windows PowerShell: `[Convert]::ToBase64String([IO.File]::ReadAllBytes('.\kriptotradepro-release.jks'))`
3. Aynı bölümde `KTP_KEYSTORE_PASSWORD`, `KTP_KEY_ALIAS` (`kriptotradepro`) ve `KTP_KEY_PASSWORD` secret'larını oluştur. Parolaları kimseyle paylaşma; keystore dosyasını repoya veya ZIP'e koyma.
4. Workflow'u çalıştır; `KriptoTradePro-2.9.21-update` artifact içindeki APK'yı indir.
5. **Önemli geçiş:** Telefonda/tablette yüklü uygulama daha önce farklı/geçici debug anahtarıyla imzalandıysa Android yeni kalıcı imzayı güncelleme olarak kabul etmez. Bu durumda yalnızca ilk geçişte uygulamayı kaldırıp kalıcı imzalı 2.9.21 APK'yı kurmak gerekir. Sonraki sürümlerde silmeden güncelleme yapılır. Uygulamayı kaldırmadan önce uygulama içinden Yedekleme → Yedek oluştur işlemini yap.

`versionCode` her yeni APK'da artırılmalıdır. Aynı imza tek başına yeterli değildir; yeni APK'nın sürüm kodu da mevcut sürümden yüksek olmalıdır.


## 2.9.21 — Tarama modu, ayarlanabilir pozisyon ve sermaye
- Akıllı Bot Merkezi'ne **SADECE TARA • ALIM YAPMA** tek seferlik tarama düğmesi eklendi. Bu işlem açık pozisyonları değiştirmez, alım/satım yapmaz.
- **TARA VE UYGUNSA SANAL ALIM YAP** düğmesi otomatik sanal işlem motorunu başlatır/durdurur. Gerçek Paribu emri gönderilmez.
- Akıllı Sanal Bot Ayarları'na 1–50 arası maksimum açık pozisyon alanı eklendi; manuel kripto alımı, otomatik kripto alımı ve döviz/maden botları aynı kayıtlı pozisyon sınırını kullanır.
- Toplam sanal sermaye alanının yanında Kripto, Döviz ve Kıymetli Maden için ayrı USD bütçeleri bulunur. Üç bütçenin toplamı toplam sanal sermayeyi aşamaz. Kripto alımları kripto bütçesiyle, döviz ve maden sanal işlemleri kendi ayrı bütçeleriyle sınırlandırılır.
- Açık kripto pozisyonlarının listesi artık yalnızca ilk beş pozisyonla sınırlı değildir.
- `versionCode=32`, `versionName=2.9.21`.
- Kaynak değişiklikleri yapıldı; bu ortamda Android derlemesi çalıştırılamadığı için APK derlemesi ve cihaz testi henüz doğrulanmadı.


## 2.9.22 — Ana sayfa düzeni ve piyasa hareketleri
- Hesap & Cüzdan kısayolu ana sayfanın üst başlığına, Ayarlar düğmesinin hemen önüne taşındı; alt kısımdaki yinelenen düğme kaldırıldı.
- Günün Hareketi tam satır genişliğine alındı; yükselen/düşen her coin için fiyat ve 24 saatlik değişim birlikte gösterilir.
- Döviz ve kıymetli maden kutuları Günün Hareketi altında yan yana konumlandırıldı.
- `versionCode=33`, `versionName=2.9.22`.


## 2.9.23 – Fırsat Merkezi ve döviz/maden sanal işlemleri

- Fırsat Merkezi dönemleri günlük, 7 günlük, 30 günlük, 180 günlük ve 365 günlük günlük mum verileriyle hesaplanır. Altı aylık ve yıllık dönemlerde önceki hatalı 30 günlük veri kullanımını giderir.
- Fırsat Merkezi'ne manuel GÜNCELLE düğmesi eklendi; dönem veya yenileme değişince tarama yeniden yapılır. RSI için ayrıca günlük mum serisi kullanılır.
- Döviz ve kıymetli maden ekranlarında her gösterge için AL/SAT kontrolleri bulunur. Alım tutarı USD girilir; satış mevcut pozisyonun tamamını kapatır.
- Alım işlemleri yalnızca ilgili döviz/maden sanal nakdini ve ayrılmış sermaye limitini kullanır; açık pozisyon ve pozisyon adedi kontrolleri uygulanır. İşlem başına %0,10 simülasyon maliyeti uygulanır. Gerçek emir gönderilmez.
- APK derlemesi ve cihaz testi bu kaynak paketinde yapılmamıştır.


## 2.9.24 – MacroBots Kotlin derleme düzeltmesi
- Döviz/maden fiyat verisi için dört alanlı `Triple` kullanımı kaldırıldı; `MacroRawQuote` veri sınıfı eklendi.
- USD/TRY normalizasyonu ve fiyat alanlarının eşlemesi korundu.
- `versionCode=35`, `versionName=2.9.24`.


## 2.9.25
- Ana ekrandaki döviz ve kıymetli maden kutuları büyütüldü; fiyat, alış, satış ve yüzde değişimi daha okunaklı gösterilir.
- Döviz ve emtia alış/satış fiyatları sağlayıcıdan gerçek bid/ask alanları varsa gösterilir; yoksa tahmini değer üretilmez ve çizgi gösterilir.
- Yüzdesel değişimler üç ondalık basamakla gösterilir.
- Günün Hareketi başlığı, yükselen ve düşen başlıklarının ortasına taşındı; satır yazıları büyütüldü.


## 2.9.26 — TTPS Üçgen Fırsat Sistemi ilk ekranı
- Ana sayfaya TTPS • Üçgen Fırsat Sistemi kısayolu eklendi.
- Yeni ayrı ekranda Coin, Döviz ve Kıymetli Maden piyasaları aynı yerde karşılaştırılır; mevcut sanal sermaye payları ve yaklaşık bütçeleri gösterilir.
- İlk gösterge, Coin tarafında hacmi yüksek ilk 20 USDT paritesinin ortalama günlük değişimini; döviz ve maden tarafında mevcut günlük değişim verilerinin ortalamasını kullanır.
- Altı yönlü piyasa rotasyon güzergâhı tanımlandı. Bu ilk aşama yalnızca izleme/gösterge ekranıdır; günlük değişim tek başına işlem sinyali sayılmaz.
- Piyasalar arası otomatik sanal bakiye aktarımı, birleşik portföy muhasebesi ve rotasyon karar motoru henüz eklenmedi. Gerçek emir/transfer yapılmaz.
- versionCode=37, versionName=2.9.26. Android derlemesi ve cihaz testi bu ortamda doğrulanmadı.


## 2.9.28 — TTPS arka plan sanal rotasyon motoru ve piyasa görünümü
- TTPS için Kripto botundan bağımsız `TtpsMonitorService` ön plan servisi eklendi; ayrı ÇALIŞTIR/DURDUR düğmeleri ve bildirim kanalı kullanır.
- TTPS her 5 dakikada coin, döviz ve kıymetli maden verilerini tarar.
- İlk sürümün karar modeli, coin hacim sıralamasındaki ilk 20 paritenin ortalama günlük değişimi ile döviz ve maden günlük değişim ortalamalarını karşılaştıran açık bir momentum vekilidir. Aday piyasa mevcut piyasayı 15 puan geçtiğinde, en az 60 dakika bekleme ve günde en fazla 2 rotasyon şartıyla sanal pay defterinde en fazla 10 yüzde puan aktarır.
- Sanal pay bantları korunur: Coin %20–60, Döviz %10–40, Maden %10–40. Rotasyon geçmişi `ttps_rotation_history` içinde tutulur.
- Önemli sınır: Bu sürüm gerçek varlık alıp satmaz ve mevcut Kripto/Döviz/Maden bot cüzdanlarına para aktarmaz; yalnızca TTPS'ye ait sanal dağılım defterini günceller. RSI, spread ve işlem maliyetini birleştiren tam puan modeli henüz uygulanmamıştır.
- TTPS ayrı Android ön plan servisidir. Android pil/arka plan politikaları, zorla durdurma, bağlantı kesilmesi ve işletim sistemi servis limitleri kesintisiz çalışmayı engelleyebilir. 7/24 bulut garantisi değildir.
- Döviz ekranında USD/EUR değerleri tam sayı, ad ve fiyat tipografisi daha büyük; altın/gümüş/bakırda ondalık hassasiyet korunur.
- `versionCode=39`, `versionName=2.9.28`.
- APK derlemesi ve gerçek cihaz testi bu ortamda doğrulanmadı.
