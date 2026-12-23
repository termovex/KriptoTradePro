package com.kriptotradepro

import android.os.Bundle
import android.Manifest
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.result.contract.ActivityResultContracts
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.net.URL
import java.text.DecimalFormat
import kotlin.math.max
import kotlin.math.min

private val Black = Color(0xFF0A1017)
private val Panel = Color(0xFF121C27)
private val Yellow = Color(0xFFB7D833)
private val White = Color(0xFFEAF0F6)
private val Muted = Color(0xFF91A0AF)
private val Green = Color(0xFF38D996)
// Paribu'nun web marka görsellerindeki zeytin/lime yeşiline yakın kurumsal ton.
private val ParibuBrandGreen = Color(0xFFB7D833)
private val ParibuBrandDeep = Color(0xFF829C20)
private val Red = Color(0xFFFF6868)
private val fmt = DecimalFormat("#,##0.0")

data class Coin(val symbol: String, val price: Double, val change: Double, val volume: Double, val score: Int, val weeklyChange: Double? = null, val monthlyChange: Double? = null)
data class Position(val symbol: String, val entry: Double, val qty: Double, val openedAt: Long, val peakPrice: Double = entry, val trailingActive: Boolean = false, val autoManaged: Boolean = false, val invested: Double = entry * qty)
data class ClosedTrade(val symbol: String, val pnl: Double, val percent: Double, val closedAt: Long)
data class Candle(val open: Double, val high: Double, val low: Double, val close: Double, val volume: Double)
data class Opportunity(val coin: Coin, val periodChange: Double, val rsi: Double, val score: Int, val risk: String)
data class MacroData(
    val usdTry: Double? = null, val usdChange: Double? = null,
    val eurTry: Double? = null, val eurChange: Double? = null,
    val goldGramTry: Double? = null, val goldChange: Double? = null,
    val silverGramTry: Double? = null, val silverChange: Double? = null,
    val copperKgTry: Double? = null, val copperChange: Double? = null,
    val bistVolume: Double? = null, val bistChange: Double? = null,
    val usdBid: Double? = null, val usdAsk: Double? = null,
    val eurBid: Double? = null, val eurAsk: Double? = null,
    val goldBid: Double? = null, val goldAsk: Double? = null,
    val silverBid: Double? = null, val silverAsk: Double? = null,
    val copperBid: Double? = null, val copperAsk: Double? = null
)
internal data class ParibuDashboardData(
    val assets: List<ParibuApi.AssetBalance>,
    val openOrders: List<ParibuApi.ActivityRow>,
    val trades: List<ParibuApi.ActivityRow>,
    val updatedAt: Long = System.currentTimeMillis()
)

class MainActivity : ComponentActivity() {
    private lateinit var paperPrefs: android.content.SharedPreferences
    private val backupLauncher = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri: Uri? ->
        if (uri != null) try {
            contentResolver.openOutputStream(uri)?.use { it.write(exportPaperPrefs(paperPrefs).toByteArray(Charsets.UTF_8)) }
            Toast.makeText(this, "Yedek dosyası oluşturuldu.", Toast.LENGTH_LONG).show()
        } catch (e: Exception) { Toast.makeText(this, "Yedek oluşturulamadı: ${e.message}", Toast.LENGTH_LONG).show() }
    }
    private val restoreLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) try {
            val json = contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: error("Dosya okunamadı")
            importPaperPrefs(paperPrefs, json)
            Toast.makeText(this, "Yedek geri yüklendi. Uygulama yenileniyor.", Toast.LENGTH_LONG).show()
            recreate()
        } catch (e: Exception) { Toast.makeText(this, "Yedek geri yüklenemedi: ${e.message}", Toast.LENGTH_LONG).show() }
    }
    private val updateApkLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) try {
            val install = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(install)
        } catch (e: Exception) { Toast.makeText(this, "APK açılamadı: ${e.message}", Toast.LENGTH_LONG).show() }
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("paper", MODE_PRIVATE)
        paperPrefs = prefs
        if (!prefs.contains("bot_autostart")) prefs.edit().putBoolean("bot_autostart", true).apply()
        // User-approved Paribu limits; migrate the previous 9,999 TL default to 10,000 TL.
        if (!prefs.contains("real_trade_limit_tl") || prefs.getFloat("real_trade_limit_tl", 0f) == 9999f) prefs.edit().putFloat("real_trade_limit_tl", 10000f).apply()
        if (!prefs.contains("real_daily_limit_tl")) prefs.edit().putFloat("real_daily_limit_tl", 100000f).apply()
        if (!prefs.contains("real_risk_profile")) prefs.edit().putString("real_risk_profile", "BALANCED").apply()
        if (!prefs.contains("real_auto_trade_enabled")) prefs.edit().putBoolean("real_auto_trade_enabled", false).apply()
        if (!prefs.contains("bot_trade_limit")) prefs.edit().putFloat("bot_trade_limit", 9999f).apply()
        if (prefs.getBoolean("bot_autostart", true)) {
            val botIntent = Intent(this, MarketMonitorService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(botIntent) else startService(botIntent)
        }
        setContent {
            var coins by remember { mutableStateOf<List<Coin>>(emptyList()) }
            var positions by remember { mutableStateOf(decodePositions(prefs.getString("bg_positions", "[]") ?: "[]")) }
            var cash by remember { mutableDoubleStateOf(prefs.getFloat("bg_cash", prefs.getFloat("bg_initial_cash", 10000f)).toDouble()) }
            var initialCapital by remember { mutableDoubleStateOf(prefs.getFloat("bg_initial_cash", 10000f).toDouble()) }
            var activeBasis by remember { mutableDoubleStateOf(prefs.getFloat("bg_active_basis", prefs.getFloat("bg_initial_cash", 10000f)).toDouble()) }
            var running by remember { mutableStateOf(prefs.getBoolean("bot_active", false) || prefs.getBoolean("bot_autostart", false)) }
            var loading by remember { mutableStateOf(false) }
            var message by remember { mutableStateOf("Piyasa verisi bekleniyor…") }
            var search by remember { mutableStateOf("") }
            var selectedCoin by remember { mutableStateOf<String?>(null) }
            var settingsOpen by remember { mutableStateOf(false) }
            var paribuCenterOpen by remember { mutableStateOf(false) }
            var paribuInitialSide by remember { mutableStateOf("AL") }
            var accountOpen by remember { mutableStateOf(false) }
            var walletOpen by remember { mutableStateOf(false) }
            var opportunityOpen by remember { mutableStateOf(false) }
            var ttpsOpen by remember { mutableStateOf(false) }
            var botCenterOpen by remember { mutableStateOf(false) }
            var macroBotsOpen by remember { mutableStateOf(false) }
            var metalsBotsOpen by remember { mutableStateOf(false) }
            var showResetConfirm by remember { mutableStateOf(false) }
            var macro by remember { mutableStateOf(MacroData()) }
            var paribuAssets by remember { mutableStateOf<List<ParibuApi.AssetBalance>>(emptyList()) }
            var paribuTickers by remember { mutableStateOf<List<ParibuApi.MarketTicker>>(emptyList()) }
            var paribuTrades by remember { mutableStateOf<List<ParibuApi.ActivityRow>>(emptyList()) }
            var paribuStatus by remember { mutableStateOf("Paribu hesabı kontrol ediliyor…") }
            var paribuUpdatedAt by remember { mutableLongStateOf(0L) }
            var buyDialogSymbol by remember { mutableStateOf<String?>(null) }
            var buyAmount by remember { mutableStateOf("100") }
            var buyError by remember { mutableStateOf("") }

            suspend fun refresh() {
                loading = true
                try {
                    coins = withContext(Dispatchers.IO) { fetchCoins() }
                    positions = decodePositions(prefs.getString("bg_positions", "[]") ?: "[]")
                    cash = prefs.getFloat("bg_cash", prefs.getFloat("bg_initial_cash", 10000f)).toDouble()
                    initialCapital = prefs.getFloat("bg_initial_cash", 10000f).toDouble()
                    activeBasis = prefs.getFloat("bg_active_basis", prefs.getFloat("bg_initial_cash", 10000f)).toDouble()
                    message = "${coins.size} USDT coin ve altcoin listelendi"
                } catch (e: Exception) { message = "Bağlantı hatası: ${e.message ?: "veri alınamadı"}" }
                finally { loading = false }
            }
            LaunchedEffect(Unit) { while (true) { refresh(); delay(30_000) } }
            LaunchedEffect(Unit) {
                while (true) {
                    macro = withContext(Dispatchers.IO) { fetchMacroData() }
                    delay(300_000)
                }
            }
            LaunchedEffect(Unit) {
                while (true) {
                    try {
                        paribuTickers = withContext(Dispatchers.IO) { ParibuApi.getMarketTickers() }
                    } catch (_: Exception) {
                        // Son alınan piyasa fiyatlarını ekranda tut; bir sonraki turda yeniden dene.
                    }
                    try {
                        val secure = secureParibuPrefs(this@MainActivity)
                        val key = secure.getString("api_key", "").orEmpty()
                        val secret = secure.getString("api_secret", "").orEmpty()
                        if (key.isBlank() || secret.isBlank()) {
                            paribuAssets = emptyList()
                            paribuStatus = ""
                        } else {
                            val result = withContext(Dispatchers.IO) { ParibuApi.testConnection(key, secret) }
                            paribuAssets = result.assets.filter { assetAmount(it) > 0.0 }
                            try {
                                paribuTrades = withContext(Dispatchers.IO) { ParibuApi.getTradeHistory(key, secret).rows }
                            } catch (_: Exception) {
                                // İşlem geçmişi alınamazsa son başarılı K/Z verisini koru.
                            }
                            paribuStatus = if (paribuAssets.isEmpty()) "Paribu hesabında sıfırdan büyük coin bakiyesi bulunamadı." else "${paribuAssets.size} varlık • Paribu hesabından alındı"
                            paribuUpdatedAt = System.currentTimeMillis()
                        }
                    } catch (e: Exception) {
                        paribuStatus = "Paribu hesabı okunamadı: ${e.message ?: "bağlantıyı kontrol et"}"
                    }
                    delay(60_000)
                }
            }

            val marketValue = positions.sumOf { p -> p.qty * (coins.firstOrNull { it.symbol == p.symbol }?.price ?: p.entry) }
            val equity = cash + marketValue
            val totalPnl = equity - activeBasis
            val coinQuery = search.trim().uppercase()
            val matchingCoins = coins.filter { it.symbol.contains(coinQuery) }
            // Keep the initial screen compact; searching reveals every matching market.
            val visibleCoins = if (coinQuery.isBlank()) matchingCoins.take(15) else matchingCoins
            val positionRows = positions.chunked(4)

            MaterialTheme(colorScheme = darkColorScheme(background = Black, surface = Panel, primary = Yellow, onBackground = White, onSurface = White)) {
                when {
                    ttpsOpen -> TtpsScreen(coins = coins, macro = macro, totalCapital = initialCapital, prefs = prefs, onBack = { ttpsOpen = false })
                    accountOpen -> AccountProfileScreen(prefs = prefs, onBack = { accountOpen = false })
                    walletOpen -> AccountWalletScreen(
                        prefs = prefs,
                        cryptoEquity = equity,
                        cryptoCash = cash,
                        cryptoOpenPnl = marketValue - positions.sumOf { it.entry * it.qty },
                        cryptoPositions = positions,
                        initialCapital = initialCapital,
                        onBack = { walletOpen = false }
                    )
                    macroBotsOpen -> MacroBotsScreen(prefs = prefs, totalCapital = initialCapital, marketType = "FX", onBack = { macroBotsOpen = false })
                    metalsBotsOpen -> MacroBotsScreen(prefs = prefs, totalCapital = initialCapital, marketType = "METALS", onBack = { metalsBotsOpen = false })
                    botCenterOpen -> BotCenterScreen(
                        running = running,
                        coinCount = prefs.getInt("bg_coin_count", 0),
                        lastScan = prefs.getLong("bg_last_scan", 0L),
                        error = prefs.getString("bg_error", "").orEmpty(),
                        paperCash = cash,
                        openPositions = positions.size,
                        closedTrades = prefs.getInt("bg_closed_count", 0),
                        watchlistRaw = prefs.getString("bot_watchlist", "[]").orEmpty(),
                        onBack = { botCenterOpen = false },
                        onMacroBots = { macroBotsOpen = true },
                        onMetalsBots = { metalsBotsOpen = true },
                        onScanOnly = {
                            val intent = Intent(this@MainActivity, MarketMonitorService::class.java).apply { action = MarketMonitorService.ACTION_SCAN_ONLY }
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(intent) else startService(intent)
                        },
                        onToggle = {
                            val intent = Intent(this@MainActivity, MarketMonitorService::class.java)
                            if (running) {
                                stopService(intent); running = false
                                prefs.edit().putBoolean("bot_active", false).putBoolean("bot_autostart", false).apply()
                            } else {
                                if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 7302)
                                prefs.edit().putBoolean("emergency_stop", false).apply()
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(intent) else startService(intent)
                                running = true; prefs.edit().putBoolean("bot_active", true).putBoolean("bot_autostart", true).apply()
                            }
                        },
                        onEmergencyStop = {
                            stopService(Intent(this@MainActivity, MarketMonitorService::class.java))
                            stopService(Intent(this@MainActivity, TtpsMonitorService::class.java).apply { action = TtpsMonitorService.ACTION_STOP })
                            running = false
                            prefs.edit()
                                .putBoolean("emergency_stop", true)
                                .putBoolean("bot_active", false)
                                .putBoolean("bot_autostart", false)
                                .putBoolean("fx_bots_active", false)
                                .putBoolean("metals_bots_active", false)
                                .putBoolean("ttps_active", false)
                                .apply()
                        }
                    )
                    paribuCenterOpen -> {
                        val secure = secureParibuPrefs(this@MainActivity)
                        ParibuTradeCenterScreen(
                            initialSide = paribuInitialSide,
                            apiKey = secure.getString("api_key", "").orEmpty(),
                            apiSecret = secure.getString("api_secret", "").orEmpty(),
                            prefs = prefs,
                            onBack = { paribuCenterOpen = false },
                            onRefresh = {
                                val key = secure.getString("api_key", "").orEmpty()
                                val secret = secure.getString("api_secret", "").orEmpty()
                                coroutineScope {
                                    val a = async(Dispatchers.IO) { ParibuApi.testConnection(key, secret) }
                                    val o = async(Dispatchers.IO) { ParibuApi.getOpenOrders(key, secret) }
                                    val t = async(Dispatchers.IO) { ParibuApi.getTradeHistory(key, secret) }
                                    ParibuDashboardData(a.await().assets, o.await().rows, t.await().rows)
                                }
                            }
                        )
                    }
                    settingsOpen -> SettingsScreen(
                        prefs = prefs,
                        onBack = { settingsOpen = false },
                        onReset = { showResetConfirm = true },
                        initialCapital = initialCapital,
                        usdTry = macro.usdTry,
                        onSaveInitialCapital = { amount ->
                            val investedCost = positions.sumOf { it.invested }
                            val adjustedCash = (amount - investedCost).coerceAtLeast(0.0)
                            initialCapital = amount
                            cash = adjustedCash
                            activeBasis = amount
                            prefs.edit()
                                .putFloat("bg_initial_cash", amount.toFloat())
                                .putFloat("bg_cash", adjustedCash.toFloat())
                                .putFloat("bg_active_basis", amount.toFloat())
                                .apply()
                        },
                        onBackup = { backupLauncher.launch("KriptoTradePro-Yedek-${java.text.SimpleDateFormat("yyyyMMdd-HHmm", java.util.Locale.US).format(java.util.Date())}.json") },
                        onRestore = { restoreLauncher.launch(arrayOf("application/json", "text/json", "application/octet-stream")) },
                        onUpdate = { updateApkLauncher.launch(arrayOf("application/vnd.android.package-archive", "application/octet-stream")) },
                        onStopBot = {
                            stopService(Intent(this@MainActivity, MarketMonitorService::class.java))
                            running = false
                            prefs.edit().putBoolean("bot_active", false).apply()
                        }
                    )
                    opportunityOpen -> OpportunityScreen(
                        onBack = { opportunityOpen = false },
                        onOpenCoin = { symbol -> opportunityOpen = false; selectedCoin = symbol }
                    )
                    selectedCoin != null -> CoinDetailScreen(
                        symbol = selectedCoin!!,
                        coin = coins.firstOrNull { it.symbol == selectedCoin },
                        owned = positions.firstOrNull { it.symbol == selectedCoin },
                        onBack = { selectedCoin = null },
                        onBuy = { buyDialogSymbol = selectedCoin; buyAmount = "100"; buyError = "" },
                        onSell = { sellCoin(selectedCoin!!, coins, positions, cash, prefs) { newPositions, newCash -> positions = newPositions; cash = newCash } }
                    )
                    else -> Column(Modifier.fillMaxSize().background(Black).verticalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 12.dp)) {
                        Surface(color = Color(0xFF0E1822), shape = RoundedCornerShape(15.dp), modifier = Modifier.fillMaxWidth()) {
                            Row(Modifier.fillMaxWidth().padding(horizontal = 13.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                                Column(Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                        Text("KTP", color = Yellow, fontWeight = FontWeight.Black, fontSize = 21.sp, letterSpacing = 1.2.sp)
                                        Column {
                                            Text("KRİPTO TRADE PRO", color = White, fontWeight = FontWeight.ExtraBold, fontSize = 13.sp, letterSpacing = 0.7.sp)
                                            Text("PROFESSIONAL TRADING TERMINAL • 3.1.0", color = Muted, fontSize = 8.sp, letterSpacing = 0.45.sp)
                                        }
                                    }
                                    Spacer(Modifier.height(7.dp))
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                        Surface(color = Color(0xFF17372F), shape = RoundedCornerShape(20.dp)) { Text("● PİYASA AKTİF", color = Green, fontSize = 8.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) }
                                        Text("${coins.size} market izleniyor", color = Muted, fontSize = 9.sp)
                                    }
                                }
                                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(1.dp), verticalAlignment = Alignment.CenterVertically) {
                                        TextButton(onClick = { accountOpen = true }, contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp)) { Text("HESAP", color = Green, fontWeight = FontWeight.Bold, fontSize = 9.sp) }
                                        TextButton(onClick = { walletOpen = true }, contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp)) { Text("CÜZDAN", color = Green, fontWeight = FontWeight.Bold, fontSize = 9.sp) }
                                    }
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        TextButton(onClick = { settingsOpen = true }, contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp)) { Text("⚙ AYARLAR", color = Yellow, fontWeight = FontWeight.Bold, fontSize = 9.sp) }
                                        Button(onClick = { stopService(Intent(this@MainActivity, MarketMonitorService::class.java)); finishAffinity() }, modifier = Modifier.height(29.dp).width(43.dp), contentPadding = PaddingValues(0.dp), colors = ButtonDefaults.buttonColors(containerColor = Red, contentColor = Black)) { Text("OFF", fontWeight = FontWeight.Black, fontSize = 10.sp) }
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        Surface(color = Color(0xFF101A24), shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 10.dp, vertical = 7.dp), horizontalArrangement = Arrangement.spacedBy(15.dp)) {
                                coins.take(8).forEach { ticker ->
                                    Column {
                                        Text(ticker.symbol.removeSuffix("USDT"), color = Muted, fontSize = 8.sp, fontWeight = FontWeight.Bold)
                                        Text("$${formatCompact(ticker.price)}", color = White, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                                        Text("${if (ticker.change >= 0) "+" else ""}${String.format(java.util.Locale.US, "%.2f", ticker.change)}%", color = if (ticker.change >= 0) Green else Red, fontSize = 8.sp)
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(9.dp))
                        Surface(color = Panel, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Text("PORTFÖY ÖZETİ", color = Muted, fontWeight = FontWeight.Bold, fontSize = 9.sp, letterSpacing = 1.sp)
                                    Text("SANAL HESAP", color = Yellow, fontWeight = FontWeight.Bold, fontSize = 8.sp)
                                }
                                Spacer(Modifier.height(4.dp))
                                Text("TOPLAM PORTFÖY DEĞERİ", color = Muted, fontSize = 9.sp)
                                Text("$${formatWhole(equity)}", color = White, fontWeight = FontWeight.ExtraBold, fontSize = 28.sp, letterSpacing = 0.2.sp, maxLines = 1)
                                Spacer(Modifier.height(8.dp))
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Column(Modifier.weight(1f)) {
                                        Text("TOPLAM KÂR / ZARAR", color = Muted, fontSize = 8.sp)
                                        Text("${if (totalPnl >= 0) "+" else ""}$${formatCompact(totalPnl)}", color = if (totalPnl >= 0) Green else Red, fontWeight = FontWeight.Bold, fontSize = 16.sp, maxLines = 1)
                                    }
                                    Column(Modifier.weight(1f)) {
                                        Text("KULLANILABİLİR BAKİYE", color = Muted, fontSize = 8.sp)
                                        Text("$${formatWhole(cash)}", color = Yellow, fontWeight = FontWeight.Bold, fontSize = 16.sp, maxLines = 1)
                                    }
                                    Column(Modifier.weight(0.75f)) {
                                        Text("AÇIK POZİSYON", color = Muted, fontSize = 8.sp)
                                        Text("${positions.size}", color = White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        ParibuAccountSummary(
                            assets = paribuAssets,
                            tickers = paribuTickers,
                            trades = paribuTrades,
                            status = paribuStatus,
                            perTradeLimit = prefs.getFloat("real_trade_limit_tl", 10000f).toDouble(),
                            dailyLimit = prefs.getFloat("real_daily_limit_tl", 100000f).toDouble(),
                            updatedAt = paribuUpdatedAt,
                            onOpen = { paribuCenterOpen = true },
                            onBuy = { paribuInitialSide = "AL"; paribuCenterOpen = true },
                            onSell = { paribuInitialSide = "SAT"; paribuCenterOpen = true }
                        )
                        Spacer(Modifier.height(10.dp))
                        Button(onClick = {
                            val intent = Intent(this@MainActivity, MarketMonitorService::class.java)
                            if (running) { stopService(intent); running = false; prefs.edit().putBoolean("bot_active", false).apply() }
                            else {
                                if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 7302)
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(intent) else startService(intent)
                                running = true; prefs.edit().putBoolean("bot_active", true).apply()
                            }
                        }, colors = ButtonDefaults.buttonColors(containerColor = Yellow, contentColor = Black), modifier = Modifier.fillMaxWidth()) {
                            Text(if (running) "BOTU DURAKLAT" else "ARKA PLAN BOTUNU BAŞLAT", fontWeight = FontWeight.Bold)
                        }
                        val bgScan = prefs.getLong("bg_last_scan", 0L)
                        val bgScanText = if (bgScan > 0L) java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.getDefault()).format(java.util.Date(bgScan)) else "henüz yok"
                        Text("$message • Son arka plan taraması: $bgScanText", color = Muted, fontSize = 9.sp, modifier = Modifier.padding(vertical = 5.dp))
                        Text("Arka plan servisi bildirim çubuğunda görünür. Android pil kısıtlamaları çalışmayı etkileyebilir.", color = Yellow, fontSize = 9.sp)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                            Button(onClick = { botCenterOpen = true }, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF132B38), contentColor = Green), contentPadding = PaddingValues(horizontal = 4.dp, vertical = 9.dp)) { Text("🤖 AKILLI BOT", fontWeight = FontWeight.Bold, fontSize = 11.sp, maxLines = 1) }
                            OutlinedButton(onClick = { opportunityOpen = true }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 4.dp, vertical = 9.dp), colors = ButtonDefaults.outlinedButtonColors(contentColor = Yellow)) { Text("✦ FIRSAT MERKEZİ", fontWeight = FontWeight.Bold, fontSize = 11.sp, maxLines = 1) }
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                            Button(onClick = { ttpsOpen = true }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF3A2B12), contentColor = Yellow), contentPadding = PaddingValues(horizontal = 4.dp, vertical = 10.dp)) { Text("△ TTPS • ÜÇGEN FIRSAT SİSTEMİ", fontWeight = FontWeight.Bold, fontSize = 12.sp, maxLines = 1) }
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                            OutlinedButton(onClick = { macroBotsOpen = true }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 3.dp, vertical = 7.dp)) { Text("DÖVİZ BOTU", fontSize = 10.sp, maxLines = 1) }
                            OutlinedButton(onClick = { metalsBotsOpen = true }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 3.dp, vertical = 7.dp)) { Text("KIYMETLİ MADEN BOTU", fontSize = 10.sp, maxLines = 1) }
                        }
                        Spacer(Modifier.height(4.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            Button(onClick = { paribuCenterOpen = true }, modifier = Modifier.width(132.dp).height(34.dp), contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp), colors = ButtonDefaults.buttonColors(containerColor = ParibuBrandGreen, contentColor = Color.White)) {
                                Text("PARİBU HESABI", fontWeight = FontWeight.Bold, fontSize = 10.sp, maxLines = 1)
                            }
                        }

                        val dailyGainers = coins.sortedByDescending { it.change }.take(3)
                        val dailyLosers = coins.sortedBy { it.change }.take(3)
                        Spacer(Modifier.height(7.dp))
                        ParibuOwnedAssetsCompact(
                            assets = paribuAssets,
                            tickers = paribuTickers,
                            trades = paribuTrades,
                            status = paribuStatus,
                            updatedAt = paribuUpdatedAt
                        )
                        DailyMoversCompact(gainers = dailyGainers, losers = dailyLosers, onOpen = { selectedCoin = it }, modifier = Modifier.fillMaxWidth())
                        Spacer(Modifier.height(7.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.Top) {
                            MacroMiniWallet(title = "DÖVİZ", rows = listOf(
                                MacroWalletRow("USD", macro.usdTry, macro.usdChange, macro.usdBid, macro.usdAsk),
                                MacroWalletRow("EUR", macro.eurTry, macro.eurChange, macro.eurBid, macro.eurAsk)
                            ), modifier = Modifier.weight(1f))
                            MacroMiniWallet(title = "KIYMETLİ MADEN", rows = listOf(
                                MacroWalletRow("ALTIN", macro.goldGramTry, macro.goldChange, macro.goldBid, macro.goldAsk),
                                MacroWalletRow("GÜMÜŞ", macro.silverGramTry, macro.silverChange, macro.silverBid, macro.silverAsk),
                                MacroWalletRow("BAKIR", macro.copperKgTry, macro.copperChange, macro.copperBid, macro.copperAsk)
                            ), modifier = Modifier.weight(1f))
                        }
                        Spacer(Modifier.height(7.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("ALINAN COİNLER", color = Yellow, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                            Text("${positions.size} / ${prefs.getInt("bot_max_positions", 5)}", color = Muted, fontSize = 10.sp)
                        }
                        Text("Sanal olarak aldığın coinleri buradan takip edip satabilirsin.", color = Muted, fontSize = 9.sp)
                        if (positions.isEmpty()) Surface(color = Panel, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) { Text("Henüz alınan coin yok. Coin listesinden AL seçebilirsin.", color = Muted, fontSize = 11.sp, modifier = Modifier.padding(14.dp)) }
                        positionRows.forEach { rowPositions ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                rowPositions.forEach { p ->
                                    val current = coins.firstOrNull { it.symbol == p.symbol }?.price ?: p.entry
                                    PositionCard(p, current, onOpen = { selectedCoin = p.symbol }, onSell = { sellCoin(p.symbol, coins, positions, cash, prefs) { np, nc -> positions = np; cash = nc } }, modifier = Modifier.weight(1f))
                                }
                                repeat(4 - rowPositions.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                        Divider(color = Color(0xFF333333), modifier = Modifier.padding(vertical = 5.dp))
                        Text("COİN / ALTCOİN LİSTESİ", color = Yellow, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        Text("Bir coine dokunarak detaylı grafik ve teknik analiz ekranını aç.", color = Muted, fontSize = 9.sp, modifier = Modifier.padding(top = 2.dp, bottom = 6.dp))
                        OutlinedTextField(value = search, onValueChange = { search = it }, modifier = Modifier.fillMaxWidth(), placeholder = { Text("Coin ara: BTC, ETH, SOL…", color = Muted) }, singleLine = true, colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Yellow, unfocusedBorderColor = Color.DarkGray, focusedTextColor = White, unfocusedTextColor = White, cursorColor = Yellow))
                        visibleCoins.forEach { c ->
                            val owned = positions.any { it.symbol == c.symbol }
                            CoinRow(c, owned, onOpen = { selectedCoin = c.symbol }, onBuy = { buyDialogSymbol = c.symbol; buyAmount = "100"; buyError = "" }, onSell = { sellCoin(c.symbol, coins, positions, cash, prefs) { np, nc -> positions = np; cash = nc } })
                        }
                        Divider(color = Color(0xFF333333), modifier = Modifier.padding(top = 5.dp))
                        Row(Modifier.fillMaxWidth().padding(top = 7.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Açık: ${positions.size}  •  Kapanan: ${prefs.getInt("bg_closed_count", 0)}", color = Muted, fontSize = 10.sp)
                            Text("GERÇEK EMİR GÖNDERİLMEZ", color = Yellow, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
                if (buyDialogSymbol != null) AlertDialog(
                    onDismissRequest = { buyDialogSymbol = null },
                    title = { Text("Sanal al • $buyDialogSymbol") },
                    text = {
                        Column {
                            Text("Almak istediğin tutarı USDT olarak gir. Onaylamadan işlem yapılmaz.", color = Muted, fontSize = 12.sp)
                            Spacer(Modifier.height(8.dp))
                            OutlinedTextField(value = buyAmount, onValueChange = { buyAmount = it; buyError = "" }, label = { Text("Alım tutarı (USDT)") }, singleLine = true)
                            if (buyError.isNotBlank()) Text(buyError, color = Red, fontSize = 11.sp)
                            Text("Kullanılabilir bakiye: $${fmt.format(cash)}", color = Muted, fontSize = 10.sp)
                        }
                    },
                    confirmButton = { TextButton(onClick = {
                        val amount = buyAmount.replace(",", ".").toDoubleOrNull()
                        if (amount == null || amount <= 0.0) buyError = "Geçerli bir tutar gir."
                        else {
                            val result = buyCoin(buyDialogSymbol!!, amount, coins, positions, cash, prefs) { np, nc -> positions = np; cash = nc }
                            if (result.isBlank()) buyDialogSymbol = null else buyError = result
                        }
                    }) { Text("ALIMI ONAYLA", color = Green) } },
                    dismissButton = { TextButton(onClick = { buyDialogSymbol = null }) { Text("İPTAL") } }
                )
                if (showResetConfirm) AlertDialog(
                    onDismissRequest = { showResetConfirm = false },
                    title = { Text("Tüm işlemler sıfırlansın mı?") },
                    text = { Text("Sanal bakiye ${fmt.format(initialCapital)} USDT yapılacak; açık pozisyonlar ve işlem geçmişi silinecek. Diğer ayarlar korunur.") },
                    confirmButton = { TextButton(onClick = {
                        stopService(Intent(this@MainActivity, MarketMonitorService::class.java)); running = false
                        prefs.edit().putFloat("bg_cash", initialCapital.toFloat()).putFloat("bg_active_basis", initialCapital.toFloat()).putString("bg_positions", "[]").putString("bg_history", "[]").putBoolean("bot_active", false).putInt("bg_closed_count", 0).remove("bg_last_scan").apply()
                        positions = emptyList(); cash = initialCapital; activeBasis = initialCapital; showResetConfirm = false
                    }) { Text("SIFIRLA", color = Red) } },
                    dismissButton = { TextButton(onClick = { showResetConfirm = false }) { Text("VAZGEÇ") } }
                )
            }
        }
    }
}

private fun assetAmount(asset: ParibuApi.AssetBalance): Double {
    val total = asset.total.replace(",", ".").toDoubleOrNull()
    if (total != null) return total
    val available = asset.available.replace(",", ".").toDoubleOrNull() ?: 0.0
    val locked = asset.locked.replace(",", ".").toDoubleOrNull() ?: 0.0
    return available + locked
}

private fun normalizeParibuSymbol(raw: String): String = raw.uppercase()
    .replace("/", "_").removeSuffix("_TL").removeSuffix("TL").removeSuffix("_TRY").removeSuffix("TRY")
    .replace("_", "").trim()

@Composable
private fun AccountProfileScreen(
    prefs: android.content.SharedPreferences,
    onBack: () -> Unit
) {
    var owner by remember { mutableStateOf(prefs.getString("profile_owner", "") ?: "") }
    var phone by remember { mutableStateOf(prefs.getString("profile_phone", "") ?: "") }
    var email by remember { mutableStateOf(prefs.getString("profile_email", "") ?: "") }
    var bankName by remember { mutableStateOf("") }
    var accountHolder by remember { mutableStateOf("") }
    var iban by remember { mutableStateOf("") }
    var banks by remember { mutableStateOf(runCatching { JSONArray(prefs.getString("profile_banks", "[]")) }.getOrElse { JSONArray() }) }
    var message by remember { mutableStateOf("") }

    fun persistBanks(next: JSONArray) {
        banks = next
        prefs.edit().putString("profile_banks", next.toString()).apply()
    }

    Column(Modifier.fillMaxSize().background(Black).verticalScroll(rememberScrollState()).padding(14.dp)) {
        TextButton(onClick = onBack) { Text("← ANA SAYFA", color = Yellow) }
        Text("HESAP", color = Yellow, fontSize = 22.sp, fontWeight = FontWeight.Black)
        Text("KİŞİSEL BİLGİLER VE BANKA HESAPLARI", color = Muted, fontSize = 9.sp)
        Spacer(Modifier.height(12.dp))
        Surface(color = Panel, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(13.dp)) {
                Text("KİŞİSEL BİLGİLER", color = Yellow, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                OutlinedTextField(value = owner, onValueChange = { owner = it }, label = { Text("Ad Soyad") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                OutlinedTextField(value = phone, onValueChange = { phone = it }, label = { Text("Telefon") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                OutlinedTextField(value = email, onValueChange = { email = it }, label = { Text("E-posta") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                Button(onClick = {
                    prefs.edit().putString("profile_owner", owner).putString("profile_phone", phone).putString("profile_email", email).apply()
                    message = "Kişisel bilgiler kaydedildi."
                }, modifier = Modifier.fillMaxWidth()) { Text("KİŞİSEL BİLGİLERİ KAYDET") }
            }
        }
        Spacer(Modifier.height(10.dp))
        Surface(color = Panel, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(13.dp)) {
                Text("BANKA HESAPLARIM", color = Yellow, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                Text("Birden fazla banka hesabı ve IBAN ekleyebilirsin.", color = Muted, fontSize = 9.sp)
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(value = bankName, onValueChange = { bankName = it }, label = { Text("Banka adı") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                OutlinedTextField(value = accountHolder, onValueChange = { accountHolder = it }, label = { Text("Hesap sahibi") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                OutlinedTextField(value = iban, onValueChange = { iban = it }, label = { Text("IBAN") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                Button(onClick = {
                    if (bankName.isBlank() || iban.isBlank()) {
                        message = "Banka adı ve IBAN alanlarını doldur."
                    } else {
                        val next = JSONArray()
                        for (i in 0 until banks.length()) next.put(banks.optJSONObject(i))
                        next.put(JSONObject().put("bank", bankName.trim()).put("holder", accountHolder.trim()).put("iban", iban.trim().replace(" ", "").uppercase()))
                        persistBanks(next)
                        bankName = ""; accountHolder = ""; iban = ""
                        message = "Banka hesabı eklendi."
                    }
                }, modifier = Modifier.fillMaxWidth()) { Text("+ BANKA HESABI EKLE") }
                if (banks.length() == 0) Text("Henüz banka hesabı eklenmedi.", color = Muted, fontSize = 10.sp, modifier = Modifier.padding(top = 10.dp))
                for (i in 0 until banks.length()) {
                    val item = banks.optJSONObject(i) ?: continue
                    Surface(color = Color(0xFF202020), shape = RoundedCornerShape(9.dp), modifier = Modifier.fillMaxWidth().padding(top = 7.dp)) {
                        Row(Modifier.padding(9.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(item.optString("bank"), color = White, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                                if (item.optString("holder").isNotBlank()) Text(item.optString("holder"), color = Muted, fontSize = 9.sp)
                                Text(item.optString("iban"), color = White, fontSize = 10.sp)
                            }
                            TextButton(onClick = {
                                val next = JSONArray()
                                for (j in 0 until banks.length()) if (j != i) next.put(banks.optJSONObject(j))
                                persistBanks(next)
                                message = "Banka hesabı silindi."
                            }) { Text("SİL", color = Red, fontWeight = FontWeight.Bold) }
                        }
                    }
                }
                if (message.isNotBlank()) Text(message, color = Green, fontSize = 10.sp, modifier = Modifier.padding(top = 8.dp))
            }
        }
        Text("Bilgiler cihazındaki uygulama verilerine kaydedilir. Bankaya otomatik para transferi yapılmaz.", color = Muted, fontSize = 9.sp, modifier = Modifier.padding(top = 10.dp))
    }
}

@Composable
private fun AccountWalletScreen(
    prefs: android.content.SharedPreferences,
    cryptoEquity: Double,
    cryptoCash: Double,
    cryptoOpenPnl: Double,
    cryptoPositions: List<Position>,
    initialCapital: Double,
    onBack: () -> Unit
) {
    val fxCash = prefs.getFloat("fx_cash", (initialCapital * .25).toFloat()).toDouble()
    val metalCash = prefs.getFloat("metals_cash", (initialCapital * .25).toFloat()).toDouble()
    val fxRows = runCatching { JSONArray(prefs.getString("fx_positions", "[]")) }.getOrElse { JSONArray() }
    val metalRows = runCatching { JSONArray(prefs.getString("metals_positions", "[]")) }.getOrElse { JSONArray() }
    fun entryValue(a: JSONArray): Double = (0 until a.length()).sumOf { i -> val o = a.optJSONObject(i); (o?.optDouble("entry") ?: 0.0) * (o?.optDouble("qty") ?: 0.0) }
    val fxValue = fxCash + entryValue(fxRows)
    val metalValue = metalCash + entryValue(metalRows)
    val total = cryptoEquity + fxValue + metalValue
    val history = runCatching { JSONArray(prefs.getString("bg_history", "[]")) }.getOrElse { JSONArray() }
    fun isSell(row: org.json.JSONObject): Boolean = row.optString("type", "SELL") != "BUY"
    val realized = (0 until history.length()).sumOf { i -> history.optJSONObject(i)?.takeIf(::isSell)?.optDouble("pnl") ?: 0.0 }
    val totalGrowth = total - (initialCapital + initialCapital * .50)
    Column(Modifier.fillMaxSize().background(Black).verticalScroll(rememberScrollState()).padding(14.dp)) {
        TextButton(onClick = onBack) { Text("← ANA SAYFA", color = Yellow) }
        Text("CÜZDAN / PORTFÖY", color = Yellow, fontSize = 22.sp, fontWeight = FontWeight.Black)
        Text("VARLIKLAR • POZİSYONLAR • İŞLEM GEÇMİŞİ", color = Muted, fontSize = 9.sp)
        Spacer(Modifier.height(12.dp))
        Surface(color = Panel, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp)) {
                Text("TOPLAM SERMAYE • TÜM SANAL CÜZDANLAR", color = Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                Text("$${fmt.format(total)}", color = White, fontSize = 27.sp, fontWeight = FontWeight.Black)
                Text("${if (totalGrowth >= 0) "+" else ""}$${fmt.format(totalGrowth)} • başlangıç dağılımına göre değişim", color = if (totalGrowth >= 0) Green else Red, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            WalletMetric("GERÇEKLEŞEN K/Z", "$${fmt.format(realized)}", if (realized >= 0) Green else Red, Modifier.weight(1f))
            WalletMetric("KRİPTO AÇIK K/Z", "$${fmt.format(cryptoOpenPnl)}", if (cryptoOpenPnl >= 0) Green else Red, Modifier.weight(1f))
        }
        Spacer(Modifier.height(12.dp))
        Text("CÜZDANLAR", color = Yellow, fontWeight = FontWeight.Bold, fontSize = 13.sp)
        listOf(Triple("Kripto", cryptoEquity, cryptoCash), Triple("Döviz", fxValue, fxCash), Triple("Kıymetli maden", metalValue, metalCash)).forEach { (name, value, available) ->
            Surface(color = Panel, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth().padding(top = 6.dp)) {
                Row(Modifier.padding(11.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) { Text("$name", color = White, fontWeight = FontWeight.Bold); Text("Kullanılabilir nakit: $${fmt.format(available)}", color = Muted, fontSize = 9.sp) }
                    Text("$${fmt.format(value)}", color = White, fontWeight = FontWeight.Bold)
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Text("AÇIK KRİPTO POZİSYONLARI", color = Yellow, fontWeight = FontWeight.Bold, fontSize = 13.sp)
        if (cryptoPositions.isEmpty()) Text("Açık pozisyon bulunmuyor.", color = Muted, fontSize = 10.sp)
        cryptoPositions.forEach { p -> Text("${p.symbol} • miktar ${fmt.format(p.qty)} • giriş $${fmt.format(p.entry)} • maliyet $${fmt.format(p.entry * p.qty)}", color = White, fontSize = 10.sp, modifier = Modifier.padding(vertical = 4.dp)) }
        Spacer(Modifier.height(12.dp))
        Text("KRİPTO ALIŞ / SATIŞ GEÇMİŞİ", color = Yellow, fontWeight = FontWeight.Bold, fontSize = 13.sp)
        if (history.length() == 0) Text("Henüz kripto alım veya satım işlemi yok.", color = Muted, fontSize = 10.sp)
        (0 until history.length()).toList().asReversed().take(50).forEach { i ->
            val row = history.optJSONObject(i) ?: return@forEach
            val side = row.optString("type", "SELL")
            val isBuy = side == "BUY"
            val stampValue = row.optLong("timestamp", row.optLong("closedAt", row.optLong("openedAt")))
            val stamp = java.text.SimpleDateFormat("dd.MM.yyyy HH:mm", java.util.Locale.getDefault()).format(java.util.Date(stampValue))
            val pnl = row.optDouble("pnl", 0.0)
            val amount = row.optDouble("amount", row.optDouble("invested", 0.0))
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("${if (isBuy) "ALIŞ" else "SATIŞ"} • ${row.optString("symbol")}", color = if (isBuy) Green else Red, fontWeight = FontWeight.Bold, fontSize = 10.sp)
                    Text("$stamp • ${fmt.format(row.optDouble("qty", 0.0))} adet • fiyat $${fmt.format(row.optDouble("price", 0.0))}", color = Muted, fontSize = 8.sp)
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text("$${fmt.format(amount)}", color = White, fontWeight = FontWeight.Bold, fontSize = 10.sp)
                    if (!isBuy) Text("${if (pnl >= 0) "+" else ""}$${fmt.format(pnl)} K/Z", color = if (pnl >= 0) Green else Red, fontWeight = FontWeight.Bold, fontSize = 9.sp)
                }
            }
            Divider(color = Color(0xFF303030))
        }
        Text("Not: Döviz ve maden cüzdanları şu an botların kayıtlı nakit ve giriş maliyetleriyle gösterilir. Canlı değerleme ve bu botların ayrı işlem geçmişi bir sonraki geliştirme adımında tamamlanacak.", color = Muted, fontSize = 9.sp, modifier = Modifier.padding(top = 10.dp))
    }
}

@Composable private fun WalletMetric(label: String, value: String, color: Color, modifier: Modifier = Modifier) {
    Surface(color = Panel, shape = RoundedCornerShape(10.dp), modifier = modifier) { Column(Modifier.padding(10.dp)) { Text(label, color = Muted, fontSize = 8.sp); Text(value, color = color, fontWeight = FontWeight.Bold, fontSize = 14.sp) } }
}

@Composable
private fun ParibuBrandMark(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        // Paribu'nun geometrik/eğimli marka işaretinden esinlenen sade beyaz sembol.
        val mark = androidx.compose.ui.graphics.Path().apply {
            moveTo(w * 0.08f, h * 0.18f); lineTo(w * 0.42f, h * 0.18f)
            lineTo(w * 0.27f, h * 0.48f); lineTo(w * 0.08f, h * 0.48f); close()
            moveTo(w * 0.49f, h * 0.18f); lineTo(w * 0.92f, h * 0.18f)
            lineTo(w * 0.76f, h * 0.48f); lineTo(w * 0.34f, h * 0.48f); close()
            moveTo(w * 0.34f, h * 0.57f); lineTo(w * 0.76f, h * 0.57f)
            lineTo(w * 0.60f, h * 0.86f); lineTo(w * 0.18f, h * 0.86f); close()
        }
        drawPath(mark, color = Color.White)
    }
}

@Composable
private fun ParibuAccountSummary(
    assets: List<ParibuApi.AssetBalance>,
    tickers: List<ParibuApi.MarketTicker>,
    trades: List<ParibuApi.ActivityRow>,
    status: String,
    perTradeLimit: Double,
    dailyLimit: Double,
    updatedAt: Long,
    onOpen: () -> Unit,
    onBuy: () -> Unit,
    onSell: () -> Unit
) {
    fun amount(raw: String): Double = raw.replace(",", ".").toDoubleOrNull() ?: 0.0
    val tlAsset = assets.firstOrNull { it.symbol.equals("TRY", true) || it.symbol.equals("TL", true) }
    val availableTl = tlAsset?.let { amount(it.available) } ?: 0.0
    val coinValue = assets.filterNot { it.symbol.equals("TRY", true) || it.symbol.equals("TL", true) }
        .sumOf { asset ->
            paribuAssetTryPrice(asset.symbol, tickers)?.let { assetAmount(asset) * it } ?: 0.0
        }
    val totalTl = tlAsset?.let { assetAmount(it) } ?: availableTl
    val estimatedTotal = totalTl + coinValue
    Surface(
        color = Panel,
        shape = RoundedCornerShape(15.dp),
        border = androidx.compose.foundation.BorderStroke(1.5.dp, ParibuBrandGreen),
        modifier = Modifier.fillMaxWidth().clickable(onClick = onOpen)
    ) {
        Column(Modifier.padding(horizontal = 9.dp, vertical = 7.dp)) {
            Surface(color = ParibuBrandGreen, shape = RoundedCornerShape(9.dp), modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 5.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.weight(0.85f)) {
                        ParibuBrandMark(Modifier.size(22.dp))
                        Text("PARİBU", color = Color.White, fontWeight = FontWeight.Black, fontSize = 14.sp, letterSpacing = 0.5.sp, maxLines = 1)
                    }
                    Row(modifier = Modifier.weight(1.55f), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                            Text("KULLANILABİLİR LİMİT", color = Color.Black, fontSize = 10.sp, fontWeight = FontWeight.Black, maxLines = 1)
                            Text("₺${fmt.format(availableTl)}", color = Color.Black, fontSize = 14.sp, fontWeight = FontWeight.Black, maxLines = 1)
                        }
                        Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                            Text("TOPLAM CÜZDAN", color = Color.Black, fontSize = 10.sp, fontWeight = FontWeight.Black, maxLines = 1)
                            Text("₺${fmt.format(estimatedTotal)}", color = Color.Black, fontSize = 14.sp, fontWeight = FontWeight.Black, maxLines = 1)
                        }
                    }
                    TextButton(onClick = onOpen, contentPadding = PaddingValues(start = 4.dp, end = 0.dp, top = 0.dp, bottom = 0.dp)) {
                        Text("›", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
            if (assets.isEmpty()) {
                Text(status, color = Color.White, fontSize = 10.sp, modifier = Modifier.padding(vertical = 5.dp))
            } else {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    val pnl = calculateParibuPnl(trades, assets, tickers)
                ParibuSummaryMetric("TOPLAM KÂR / ZARAR", pnl?.let { "${if (it >= 0) "+" else "−"}₺${fmt.format(kotlin.math.abs(it))}" } ?: "Maliyet verisi yok", Modifier.weight(1f), pnl?.let { if (it >= 0) Green else Red } ?: White)
                    ParibuSummaryMetric("COİN DEĞERİ", "₺${fmt.format(coinValue)}", Modifier.weight(1f))
                }
            }
            Spacer(Modifier.height(5.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ParibuSummaryMetric("İŞLEM BAŞI LİMİT", "₺${fmt.format(perTradeLimit)}", Modifier.weight(1f))
                ParibuSummaryMetric("GÜNLÜK ÜST LİMİT", "₺${fmt.format(dailyLimit)}", Modifier.weight(1f))
            }
            Spacer(Modifier.height(7.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = onBuy, modifier = Modifier.width(66.dp).height(30.dp), colors = ButtonDefaults.buttonColors(containerColor = ParibuBrandGreen, contentColor = Color.White), contentPadding = PaddingValues(horizontal = 2.dp, vertical = 0.dp)) {
                    Text("＋ AL", fontWeight = FontWeight.Black, fontSize = 10.sp)
                }
                Spacer(Modifier.width(6.dp))
                Button(onClick = onSell, modifier = Modifier.width(66.dp).height(30.dp), colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFC74444), contentColor = Color.White), contentPadding = PaddingValues(horizontal = 2.dp, vertical = 0.dp)) {
                    Text("− SAT", fontWeight = FontWeight.Black, fontSize = 10.sp)
                }
            }
            Text("Toplam değer Paribu fiyatlarıyla tahminidir.", color = Color.Black, fontSize = 8.sp, fontWeight = FontWeight.Medium, modifier = Modifier.fillMaxWidth().padding(top = 5.dp, start = 2.dp))
            if (updatedAt > 0L) {
                val stamp = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.getDefault()).format(java.util.Date(updatedAt))
                Text("Son senkronizasyon: $stamp", color = Muted, fontSize = 8.sp)
            }
        }
    }
}

/** FIFO estimate from Paribu's completed trade history, plus mark-to-market value of remaining lots. */
private fun calculateParibuPnl(
    trades: List<ParibuApi.ActivityRow>,
    assets: List<ParibuApi.AssetBalance>,
    tickers: List<ParibuApi.MarketTicker>
): Double? {
    fun number(raw: String): Double? {
        val cleaned = raw.trim().replace("₺", "").replace(" ", "")
        if (cleaned == "—" || cleaned.isBlank()) return null
        return cleaned.replace(",", ".").toDoubleOrNull()
    }
    // Paribu balance responses may include the account's average acquisition price.
    // Use it when trade-history rows are unavailable; never estimate a cost from today's price.
    if (trades.isEmpty()) {
        var pnl = 0.0
        var foundCost = false
        for (asset in assets) {
            if (asset.symbol.uppercase() in setOf("TRY", "TL")) continue
            val cost = number(asset.averageBuyPrice) ?: continue
            val current = paribuAssetTryPrice(asset.symbol, tickers) ?: continue
            val qty = assetAmount(asset)
            if (cost > 0.0 && qty > 0.0) { pnl += (current - cost) * qty; foundCost = true }
        }
        return pnl.takeIf { foundCost }
    }
    data class Lot(var amount: Double, val unitCost: Double)
    val lots = mutableMapOf<String, ArrayDeque<Lot>>()
    var realized = 0.0
    var sawTrade = false
    val ordered = trades.sortedBy { it.time }
    for (trade in ordered) {
        val market = trade.market.uppercase().replace("/", "_").replace("-", "_")
        val parts = market.split("_").filter { it.isNotBlank() }
        if (parts.size < 2) continue
        val base = parts.first()
        val quote = parts.last()
        if (quote !in setOf("TL", "TRY")) continue
        val qty = number(trade.amount) ?: continue
        val price = number(trade.price)
        val total = number(trade.total) ?: price?.times(qty) ?: continue
        if (qty <= 0.0 || total < 0.0) continue
        val side = trade.side.uppercase()
        val queue = lots.getOrPut(base) { ArrayDeque() }
        when {
            side.contains("BUY") || side.contains("AL") -> { queue.addLast(Lot(qty, total / qty)); sawTrade = true }
            side.contains("SELL") || side.contains("SAT") -> {
                var remaining = qty
                var matchedCost = 0.0
                while (remaining > 1e-10 && queue.isNotEmpty()) {
                    val lot = queue.first()
                    val used = minOf(remaining, lot.amount)
                    matchedCost += used * lot.unitCost
                    lot.amount -= used
                    remaining -= used
                    if (lot.amount <= 1e-10) queue.removeFirst()
                }
                if (remaining <= 1e-8) { realized += total - matchedCost; sawTrade = true }
            }
        }
    }
    var unrealized = 0.0
    var sawCostBasis = false
    for (asset in assets) {
        val symbol = asset.symbol.uppercase()
        if (symbol in setOf("TRY", "TL")) continue
        val ticker = tickers.firstOrNull { normalizeParibuSymbol(it.symbol) == symbol && (it.symbol.contains("TL", true) || it.symbol.contains("TRY", true)) }
        val held = assetAmount(asset)
        val queue = lots[symbol]
        if (queue != null && queue.isNotEmpty() && ticker != null) {
            val remainingQty = queue.sumOf { it.amount }
            val covered = minOf(held, remainingQty)
            val remainingCost = queue.sumOf { it.amount * it.unitCost }
            if (covered > 0.0 && remainingQty > 0.0) {
                val coveredCost = remainingCost * (covered / remainingQty)
                unrealized += covered * ticker.last - coveredCost
                sawCostBasis = true
            }
            val uncoveredHeld = (held - covered).coerceAtLeast(0.0)
            val averageCost = number(asset.averageBuyPrice)
            if (uncoveredHeld > 0.0 && averageCost != null && averageCost > 0.0) {
                unrealized += (ticker.last - averageCost) * uncoveredHeld
                sawCostBasis = true
            }
        } else if (ticker != null) {
            val averageCost = number(asset.averageBuyPrice)
            if (averageCost != null && averageCost > 0.0 && held > 0.0) {
                unrealized += (ticker.last - averageCost) * held
                sawCostBasis = true
            }
        }
    }
    return (realized + unrealized).takeIf { sawTrade || sawCostBasis }
}

@Composable
private fun ParibuSummaryMetric(label: String, value: String, modifier: Modifier = Modifier, valueColor: Color = Color.White) {
    Surface(color = Color(0xFF222222), shape = RoundedCornerShape(9.dp), modifier = modifier) {
        Column(Modifier.padding(horizontal = 9.dp, vertical = 8.dp)) {
            Text(label, color = Color.White.copy(alpha = 0.96f), fontSize = 8.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            Text(value, color = valueColor, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, softWrap = false)
        }
    }
}

private fun paribuAssetTryPrice(symbol: String, tickers: List<ParibuApi.MarketTicker>): Double? {
    val base = symbol.uppercase().replace("/", "").replace("_", "").trim()
    val compact = tickers.map { it to it.symbol.uppercase().replace("/", "").replace("_", "").replace("-", "") }
    val direct = compact.firstOrNull { (_, pair) -> pair == "${base}TRY" || pair == "${base}TL" }?.first?.last
    if (direct != null && direct > 0.0) return direct
    val usdt = compact.firstOrNull { (_, pair) -> pair == "${base}USDT" }?.first?.last ?: return null
    val usdtTry = compact.firstOrNull { (_, pair) -> pair == "USDTRY" || pair == "USDTTRY" || pair == "USDTTL" }?.first?.last
    return usdtTry?.takeIf { it > 0.0 }?.let { usdt * it }
}

private fun paribuAssetChangePercent(symbol: String, tickers: List<ParibuApi.MarketTicker>): Double? {
    val base = symbol.uppercase().replace("/", "").replace("_", "").replace("-", "").trim()
    val compact = tickers.map { it to it.symbol.uppercase().replace("/", "").replace("_", "").replace("-", "") }
    // Prefer the direct Paribu TRY/TL market; otherwise use the matching USDT market.
    return compact.firstOrNull { (_, pair) -> pair == "${base}TRY" || pair == "${base}TL" }?.first?.changePercent
        ?: compact.firstOrNull { (_, pair) -> pair == "${base}USDT" }?.first?.changePercent
}

private fun formatParibuQuantity(value: Double): String {
    if (!value.isFinite()) return "—"
    if (value == 0.0) return "0"
    val pattern = when {
        kotlin.math.abs(value) >= 1000 -> "#,##0.0"
        kotlin.math.abs(value) >= 1 -> "#,##0.####"
        kotlin.math.abs(value) >= 0.0001 -> "0.########"
        else -> "0.############"
    }
    return DecimalFormat(pattern, java.text.DecimalFormatSymbols(java.util.Locale("tr", "TR"))).format(value)
}

@Composable
private fun ParibuOwnedAssetsCompact(
    assets: List<ParibuApi.AssetBalance>,
    tickers: List<ParibuApi.MarketTicker>,
    trades: List<ParibuApi.ActivityRow>,
    status: String,
    updatedAt: Long
) {
    val visibleAssets = assets.filterNot { it.symbol.equals("TRY", true) || it.symbol.equals("TL", true) }
    Surface(color = Panel, shape = RoundedCornerShape(11.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 9.dp, vertical = 8.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("PARİBU VARLIKLARI", color = ParibuBrandGreen, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold)
                Text("CANLI TAKİP", color = Muted, fontSize = 8.sp, fontWeight = FontWeight.Bold)
            }
            Text("Paribu hesabındaki gerçek bakiyeler", color = Muted, fontSize = 8.sp, modifier = Modifier.padding(top = 2.dp, bottom = 5.dp))
            if (visibleAssets.isEmpty()) {
                Text(status, color = Muted, fontSize = 9.sp, modifier = Modifier.padding(vertical = 6.dp))
            } else {
                visibleAssets.chunked(3).forEach { group ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        group.forEach { asset ->
                            val qty = assetAmount(asset)
                            val priceTry = paribuAssetTryPrice(asset.symbol, tickers)
                            val valueTry = priceTry?.let { qty * it }
                            Surface(
                                color = Color(0xFF202522),
                                shape = RoundedCornerShape(7.dp),
                                modifier = Modifier.weight(1f).padding(bottom = 5.dp)
                            ) {
                                Column(Modifier.padding(horizontal = 6.dp, vertical = 6.dp)) {
                                    Text(asset.symbol, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                                    Text(formatParibuQuantity(qty), color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
                                    Text(valueTry?.let { "₺${formatMarketPrice(it)}" } ?: "Değer bekleniyor", color = if (valueTry != null) ParibuBrandGreen else Muted, fontSize = 8.sp, maxLines = 1, softWrap = false)
                                    val coinTrades = trades.filter { trade ->
                                        val parts = trade.market.uppercase().replace("/", "_").replace("-", "_").split("_").filter { it.isNotBlank() }
                                        parts.size >= 2 && parts.first() == asset.symbol.uppercase()
                                    }
                                    val coinPnl = calculateParibuPnl(coinTrades, listOf(asset), tickers)
                                    Text(
                                        coinPnl?.let { "K/Z ${if (it >= 0) "+" else "−"}₺${formatMarketPrice(kotlin.math.abs(it))}" } ?: "K/Z bekleniyor",
                                        color = coinPnl?.let { if (it >= 0) Green else Red } ?: Muted,
                                        fontSize = 8.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false
                                    )
                                    val change = paribuAssetChangePercent(asset.symbol, tickers)
                                    val changeColor = when {
                                        change == null -> Muted
                                        change > 0.0 -> Green
                                        change < 0.0 -> Red
                                        else -> Muted
                                    }
                                    val arrow = when {
                                        change == null -> "→"
                                        change > 0.0 -> "↑"
                                        change < 0.0 -> "↓"
                                        else -> "→"
                                    }
                                    Text(
                                        change?.let { "$arrow ${if (it > 0) "+" else ""}${String.format(java.util.Locale.US, "%.2f", it)}%" } ?: "$arrow Veri yok",
                                        color = changeColor, fontSize = 9.sp, fontWeight = FontWeight.ExtraBold,
                                        maxLines = 1, softWrap = false
                                    )
                                }
                            }
                        }
                        repeat(3 - group.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
            if (updatedAt > 0L) {
                val stamp = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.getDefault()).format(java.util.Date(updatedAt))
                Text("Güncelleme: $stamp", color = Muted, fontSize = 8.sp, modifier = Modifier.padding(top = 2.dp))
            }
        }
    }
}

private fun formatMarketPrice(price: Double): String {
    if (!price.isFinite() || price <= 0.0) return "0"
    val pattern = when {
        price >= 1000.0 -> "#,##0.0"
        price >= 1.0 -> "#,##0.00"
        price >= 0.01 -> "0.0000"
        price >= 0.0001 -> "0.000000"
        else -> "0.00000000"
    }
    return DecimalFormat(pattern, java.text.DecimalFormatSymbols(java.util.Locale("tr", "TR"))).format(price)
}

@Composable
private fun DailyMoversCompact(
    gainers: List<Coin>,
    losers: List<Coin>,
    onOpen: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(color = Panel, shape = RoundedCornerShape(11.dp), modifier = modifier) {
        Column(Modifier.padding(horizontal = 10.dp, vertical = 9.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("▲ EN ÇOK YÜKSELEN", color = Green, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.weight(1.15f), maxLines = 1, softWrap = false)
                Text("GÜNÜN HAREKETİ", color = Yellow, fontSize = 18.sp, fontWeight = FontWeight.Black, letterSpacing = 0.2.sp, modifier = Modifier.weight(1.35f), textAlign = androidx.compose.ui.text.style.TextAlign.Center, maxLines = 1, softWrap = false)
                Text("▼ EN ÇOK DÜŞEN", color = Red, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.weight(1.15f), textAlign = androidx.compose.ui.text.style.TextAlign.End, maxLines = 1, softWrap = false)
            }
            Spacer(Modifier.height(7.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f)) {
                    gainers.forEachIndexed { index, coin ->
                        Row(Modifier.fillMaxWidth().clickable { onOpen(coin.symbol) }.padding(vertical = 3.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("${index + 1}. ${coin.symbol.removeSuffix("USDT")}", color = White, fontSize = 12.sp, maxLines = 1, modifier = Modifier.weight(1f))
                            Column(horizontalAlignment = Alignment.End) {
                                Text("$${formatMarketPrice(coin.price)}", color = White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                                Text("+${"%.1f".format(java.util.Locale.US, coin.change)}%", color = Green, fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                            }
                        }
                    }
                }
                Box(Modifier.width(1.dp).height(65.dp).background(Color(0xFF333333)))
                Column(Modifier.weight(1f)) {
                    losers.forEachIndexed { index, coin ->
                        Row(Modifier.fillMaxWidth().clickable { onOpen(coin.symbol) }.padding(vertical = 3.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("${index + 1}. ${coin.symbol.removeSuffix("USDT")}", color = White, fontSize = 12.sp, maxLines = 1, modifier = Modifier.weight(1f))
                            Column(horizontalAlignment = Alignment.End) {
                                Text("$${formatMarketPrice(coin.price)}", color = White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                                Text("${"%.1f".format(java.util.Locale.US, coin.change)}%", color = Red, fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                            }
                        }
                    }
                }
            }
            if (gainers.isEmpty() || losers.isEmpty()) Text("Piyasa verisi yüklenince günlük sıralama burada görünecek.", color = Muted, fontSize = 10.sp)
        }
    }
}

private data class MacroWalletRow(val label: String, val price: Double?, val change: Double?, val bid: Double?, val ask: Double?)

@Composable
private fun MacroMiniWallet(title: String, rows: List<MacroWalletRow>, modifier: Modifier = Modifier) {
    Surface(color = Panel, shape = RoundedCornerShape(10.dp), modifier = modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 9.dp, vertical = 9.dp)) {
            Text(title, color = Yellow, fontSize = 16.sp, fontWeight = FontWeight.Black, modifier = Modifier.fillMaxWidth().padding(bottom = 5.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center, maxLines = 1, softWrap = false)
            rows.forEach { row ->
                val priceFormat: (Double) -> String = { value ->
                    java.text.DecimalFormat("#,##0.0", java.text.DecimalFormatSymbols(java.util.Locale("tr", "TR"))).format(value)
                }
                Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(row.label, color = White, fontSize = 15.sp, fontWeight = FontWeight.Black, modifier = Modifier.weight(1f), maxLines = 1)
                        Text("ALIŞ", color = Muted, fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Start, maxLines = 1)
                        Text("SATIŞ", color = Muted, fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.End, maxLines = 1)
                    }
                    Row(Modifier.fillMaxWidth().padding(top = 5.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
                        Column(Modifier.weight(1f)) {
                            Text("GÜNCEL", color = Muted, fontSize = 8.sp, fontWeight = FontWeight.Bold)
                            Text(row.price?.let { "₺${priceFormat(it)}" } ?: "—", color = if (row.price != null) Yellow else Muted, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                            Text(if (row.label == "BAKIR") "TL / kg" else if (row.label == "ALTIN" || row.label == "GÜMÜŞ") "TL / gr" else "TL", color = Muted, fontSize = 8.sp)
                        }
                        Column(Modifier.weight(1f)) {
                            Text("ALIŞ", color = Muted, fontSize = 8.sp, fontWeight = FontWeight.Bold)
                            Text(row.bid?.let { "₺${priceFormat(it)}" } ?: "—", color = Color(0xFFBFC7CC), fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                        }
                        Column(Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                            Text("SATIŞ", color = Muted, fontSize = 8.sp, fontWeight = FontWeight.Bold)
                            Text(row.ask?.let { "₺${priceFormat(it)}" } ?: "—", color = Color(0xFFBFC7CC), fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false, textAlign = androidx.compose.ui.text.style.TextAlign.End)
                        }
                    }
                    Text(row.change?.let { "Değişim ${if (it >= 0) "+" else ""}${"%.1f".format(java.util.Locale.US, it)}%" } ?: "Değişim —", color = row.change?.let { if (it >= 0) Green else Red } ?: Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 3.dp))
                }
                if (row != rows.last()) Divider(color = Color(0xFF303030), modifier = Modifier.padding(top = 6.dp))
            }
        }
    }
}

private fun exportPaperPrefs(prefs: android.content.SharedPreferences): String {
    val root = org.json.JSONObject().put("format", "KriptoTradeProBackup").put("version", 1)
    val values = org.json.JSONObject()
    prefs.all.forEach { (key, value) ->
        val type = when(value) { is Boolean -> "boolean"; is Int -> "int"; is Long -> "long"; is Float -> "float"; is String -> "string"; is Set<*> -> "stringSet"; else -> "string" }
        val stored: Any = if (value is Set<*>) JSONArray(value.filterIsInstance<String>()) else value ?: ""
        values.put(key, org.json.JSONObject().put("type", type).put("value", stored))
    }
    root.put("preferences", values)
    return root.toString(2)
}

private fun importPaperPrefs(prefs: android.content.SharedPreferences, source: String) {
    val root = org.json.JSONObject(source)
    require(root.optString("format") == "KriptoTradeProBackup") { "Bu dosya Kripto Trade Pro yedeği değil." }
    val values = root.getJSONObject("preferences")
    val editor = prefs.edit().clear()
    val keys = values.keys()
    while (keys.hasNext()) {
        val key = keys.next(); val item = values.getJSONObject(key)
        when(item.optString("type")) {
            "boolean" -> editor.putBoolean(key, item.optBoolean("value"))
            "int" -> editor.putInt(key, item.optInt("value"))
            "long" -> editor.putLong(key, item.optLong("value"))
            "float" -> editor.putFloat(key, item.optDouble("value").toFloat())
            "stringSet" -> { val arr = item.optJSONArray("value") ?: JSONArray(); editor.putStringSet(key, (0 until arr.length()).map { arr.getString(it) }.toSet()) }
            else -> editor.putString(key, item.optString("value"))
        }
    }
    check(editor.commit()) { "Yedek kaydedilemedi." }
}

private fun buyCoin(symbol: String, amount: Double, coins: List<Coin>, positions: List<Position>, cash: Double, prefs: android.content.SharedPreferences, update: (List<Position>, Double) -> Unit): String {
    val c = coins.firstOrNull { it.symbol == symbol } ?: return "Coin fiyatı henüz alınamadı."
    val maxPositions = prefs.getInt("bot_max_positions", 5).coerceIn(1, 50)
    if (positions.size >= maxPositions) return "Açık pozisyon sınırına ulaşıldı: $maxPositions."
    if (positions.any { it.symbol == symbol }) return "Bu coinde zaten açık pozisyon var."
    if (amount < 1.0) return "Minimum sanal alım 1 USDT."
    if (amount > cash) return "Yetersiz bakiye. Kullanılabilir: ${fmt.format(cash)} USDT"
    val now = System.currentTimeMillis()
    val qty = amount / c.price
    val next = positions + Position(symbol, c.price, qty, now, invested = amount)
    val nextCash = cash - amount
    val history = JSONArray(prefs.getString("bg_history", "[]") ?: "[]")
    history.put(org.json.JSONObject().put("type", "BUY").put("symbol", symbol).put("price", c.price).put("qty", qty).put("amount", amount).put("timestamp", now).put("source", "MANUAL"))
    prefs.edit().putFloat("bg_cash", nextCash.toFloat()).putString("bg_positions", encodePositions(next)).putString("bg_history", history.toString()).apply()
    update(next, nextCash)
    return ""
}

private fun sellCoin(symbol: String, coins: List<Coin>, positions: List<Position>, cash: Double, prefs: android.content.SharedPreferences, update: (List<Position>, Double) -> Unit) {
    val p = positions.firstOrNull { it.symbol == symbol } ?: return
    val current = coins.firstOrNull { it.symbol == symbol }?.price ?: p.entry
    val gross = current * p.qty
    val proceeds = gross * (1.0 - 0.001)
    val pnl = proceeds - p.invested
    val nextCash = cash + proceeds
    val nextPositions = positions.filterNot { it.symbol == symbol }
    val history = JSONArray(prefs.getString("bg_history", "[]") ?: "[]")
    history.put(org.json.JSONObject().put("type", "SELL").put("symbol", symbol).put("price", current).put("qty", p.qty).put("amount", proceeds).put("pnl", pnl).put("percent", (pnl / p.invested.coerceAtLeast(0.000001)) * 100.0).put("timestamp", System.currentTimeMillis()).put("closedAt", System.currentTimeMillis()).put("source", "MANUAL"))
    val closedCount = (0 until history.length()).count { i -> history.optJSONObject(i)?.optString("type", "SELL") != "BUY" }
    prefs.edit().putFloat("bg_cash", nextCash.toFloat()).putString("bg_positions", encodePositions(nextPositions)).putString("bg_history", history.toString()).putInt("bg_closed_count", closedCount).apply()
    update(nextPositions, nextCash)
}

@Composable private fun Metric(label: String, value: String, color: Color, modifier: Modifier = Modifier) {
    Surface(modifier, color = Panel, shape = RoundedCornerShape(12.dp)) {
        Column(Modifier.padding(12.dp)) {
            Text(label, color = Muted, fontSize = 9.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            Text(value, color = color, fontSize = 19.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
        }
    }
}

@Composable private fun PositionCard(p: Position, current: Double, onOpen: () -> Unit, onSell: () -> Unit, modifier: Modifier = Modifier) {
    val pnl = (current - p.entry) * p.qty; val pct = (current / p.entry - 1.0) * 100.0
    Surface(modifier = modifier.clickable(onClick = onOpen), color = Panel, shape = RoundedCornerShape(9.dp)) {
        Column(Modifier.padding(7.dp), horizontalAlignment = Alignment.Start) {
            Text(p.symbol.removeSuffix("USDT"), color = White, fontWeight = FontWeight.Bold, fontSize = 11.sp, maxLines = 1)
            Text("$${fmt.format(current)}", color = White, fontSize = 9.sp, maxLines = 1)
            Text("${if (pnl >= 0) "+" else ""}$${fmt.format(pnl)}", color = if (pnl >= 0) Green else Red, fontWeight = FontWeight.Bold, fontSize = 9.sp, maxLines = 1)
            Text("${if (pct >= 0) "+" else ""}${"%.1f".format(pct)}%", color = if (pct >= 0) Green else Red, fontSize = 8.sp)
            TextButton(onClick = onSell, contentPadding = PaddingValues(0.dp), modifier = Modifier.height(26.dp)) { Text("SAT", color = Yellow, fontSize = 9.sp, fontWeight = FontWeight.Bold) }
        }
    }
}

@Composable private fun CoinRow(c: Coin, owned: Boolean, onOpen: () -> Unit, onBuy: () -> Unit, onSell: () -> Unit) {
    Surface(color = Panel, shape = RoundedCornerShape(10.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).clickable(onClick = onOpen)) {
                Text(c.symbol, color = White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                Text("Hacim $${fmt.format(c.volume)} • Puan ${c.score}/100", color = Muted, fontSize = 9.sp)
            }
            Column(horizontalAlignment = Alignment.End, modifier = Modifier.clickable(onClick = onOpen)) {
                Text("$${fmt.format(c.price)}", color = White, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                Text("${if (c.change >= 0) "+" else ""}${"%.1f".format(c.change)}%", color = if (c.change >= 0) Green else Red, fontSize = 11.sp)
            }
            Spacer(Modifier.width(5.dp))
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                TextButton(onClick = onBuy, contentPadding = PaddingValues(horizontal = 4.dp), modifier = Modifier.height(30.dp)) { Text("AL", color = Green, fontSize = 11.sp, fontWeight = FontWeight.Bold) }
                TextButton(onClick = { if (owned) onSell() else onOpen() }, contentPadding = PaddingValues(horizontal = 4.dp), modifier = Modifier.height(26.dp)) { Text("SAT", color = if (owned) Red else Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold) }
            }
        }
    }
}

private fun secureParibuPrefs(context: android.content.Context): android.content.SharedPreferences {
    val masterKey = androidx.security.crypto.MasterKey.Builder(context)
        .setKeyScheme(androidx.security.crypto.MasterKey.KeyScheme.AES256_GCM).build()
    return androidx.security.crypto.EncryptedSharedPreferences.create(
        context, "paribu_secure_credentials", masterKey,
        androidx.security.crypto.EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        androidx.security.crypto.EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
    )
}

@Composable
private fun ParibuTradeCenterScreen(
    initialSide: String,
    apiKey: String,
    apiSecret: String,
    prefs: android.content.SharedPreferences,
    onBack: () -> Unit,
    onRefresh: suspend () -> ParibuDashboardData
) {
    var data by remember { mutableStateOf<ParibuDashboardData?>(null) }
    var tickers by remember { mutableStateOf<List<ParibuApi.MarketTicker>>(emptyList()) }
    var selected by remember { mutableStateOf("ALIM-SATIM") }
    var requestedSide by remember { mutableStateOf(initialSide) }
    var busy by remember { mutableStateOf(false) }
    var orderBusy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("") }
    var search by remember { mutableStateOf("") }
    var selectedMarket by remember { mutableStateOf<ParibuApi.MarketTicker?>(null) }
    var orderPrice by remember { mutableStateOf("") }
    var orderAmount by remember { mutableStateOf("") }
    var confirmOrder by remember { mutableStateOf(false) }
    var orderToCancel by remember { mutableStateOf<ParibuApi.ActivityRow?>(null) }
    var cancellingOrderId by remember { mutableStateOf("") }
    var lastRefresh by remember { mutableLongStateOf(0L) }
    val scope = rememberCoroutineScope()
    suspend fun load() {
        busy = true; error = ""
        try {
            tickers = withContext(Dispatchers.IO) { ParibuApi.getMarketTickers() }
                .filter { it.symbol.endsWith("_TL") || it.symbol.endsWith("TL") }
                .filter { it.last > 0.0 }
                .distinctBy { it.symbol }
                .sortedBy { it.symbol }
            if (apiKey.isNotBlank() && apiSecret.isNotBlank()) {
                runCatching { onRefresh() }.onSuccess { data = it }.onFailure { error = it.message ?: "Hesap verileri alınamadı." }
            } else {
                data = null
                error = "Coin listesi açık. Gerçek emir için Ayarlar bölümüne Trade yetkili Paribu API anahtarını kaydet."
            }
            lastRefresh = System.currentTimeMillis()
            if (tickers.isEmpty()) error = "Paribu TL işlem çiftleri alınamadı. Piyasa verisi yanıtını kontrol et."
        } catch (e: Exception) { error = e.message ?: "Paribu verileri alınamadı." }
        finally { busy = false }
    }
    fun chooseMarket(market: ParibuApi.MarketTicker, side: String) {
        selectedMarket = market; requestedSide = side
        orderPrice = market.last.toString(); orderAmount = ""
        status = ""; error = ""
    }
    fun submitOrder() {
        val market = selectedMarket ?: return
        val price = orderPrice.replace(',', '.').toDoubleOrNull()
        val amount = orderAmount.replace(',', '.').toDoubleOrNull()
        if (price == null || amount == null || price <= 0.0 || amount <= 0.0) { error = "Fiyat ve miktarı kontrol et."; return }
        val totalTry = price * amount
        if (!totalTry.isFinite() || totalTry <= 0.0) { error = "Toplam emir tutarı geçersiz veya hesaplanamayacak kadar büyük."; return }
        val perTrade = prefs.getFloat("real_trade_limit_tl", 10000f).toDouble().coerceAtMost(10000.0)
        val dailyLimit = prefs.getFloat("real_daily_limit_tl", 100000f).toDouble().coerceAtMost(100000.0)
        val today = java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.US).format(java.util.Date())
        val savedDay = prefs.getString("paribu_real_daily_day", "").orEmpty()
        val usedToday = if (savedDay == today) prefs.getFloat("paribu_real_daily_used", 0f).toDouble() else 0.0
        if (totalTry > perTrade + 0.000001) { error = "İşlem tutarı ₺${fmt.format(perTrade)} işlem başı limitini aşamaz."; return }
        if (usedToday + totalTry > dailyLimit + 0.000001) { error = "Günlük ₺${fmt.format(dailyLimit)} limitinin kalan kısmı yetersiz."; return }
        if (apiKey.isBlank() || apiSecret.isBlank()) { error = "Önce Ayarlar > Paribu API bölümünden API bilgilerini kaydet."; return }
        val baseAsset = market.symbol.substringBefore('_').uppercase()
        fun amountOf(value: String?): Double? = value?.replace(",", ".")?.toDoubleOrNull()
        if (requestedSide == "AL") {
            val tlBalance = data?.assets?.firstOrNull { it.symbol.equals("TL", true) || it.symbol.equals("TRY", true) }
            val availableTl = amountOf(tlBalance?.available)
            if (availableTl != null && totalTry > availableTl + 0.000001) { error = "Kullanılabilir TL bakiyen yetersiz."; return }
        } else {
            val coinBalance = data?.assets?.firstOrNull { it.symbol.equals(baseAsset, true) }
            val availableCoin = amountOf(coinBalance?.available)
            if (availableCoin != null && amount > availableCoin + 0.0000000001) { error = "Satış miktarı kullanılabilir $baseAsset bakiyeni aşıyor."; return }
        }
        confirmOrder = true
    }
    LaunchedEffect(Unit) { load() }
    if (orderToCancel != null) {
        val target = orderToCancel!!
        AlertDialog(
            onDismissRequest = { if (cancellingOrderId.isBlank()) orderToCancel = null },
            title = { Text("AÇIK EMRİ İPTAL ET", color = Red) },
            text = { Text("${target.market} ${target.side} emrini Paribu hesabından iptal etmek istiyor musun?\n\nEmir kısmen gerçekleştiyse yalnızca bekleyen kalan miktar iptal edilir.", color = White) },
            confirmButton = {
                Button(onClick = {
                    if (cancellingOrderId.isBlank()) scope.launch {
                        cancellingOrderId = target.id
                        error = ""; status = ""
                        var cancelAccepted = false
                        try {
                            withContext(Dispatchers.IO) { ParibuApi.cancelOrder(apiKey, apiSecret, target.id) }
                            cancelAccepted = true
                            // Do not report cancellation as complete until a fresh exchange query confirms
                            // that the order is no longer in the open-orders response.
                            val fresh = withContext(Dispatchers.IO) { onRefresh() }
                            data = fresh
                            val stillOpen = fresh.openOrders.any { it.id == target.id }
                            status = if (stillOpen) {
                                "Paribu iptal isteğini kabul etti ancak emir hâlâ açık görünüyor. Durumu tekrar yenile; gerçekleşmiş olabilir."
                            } else {
                                "${target.market} emri Paribu'nun güncel açık emir listesinde artık görünmüyor."
                            }
                            orderToCancel = null
                            lastRefresh = System.currentTimeMillis()
                        } catch (e: Exception) {
                            error = if (cancelAccepted) {
                                "Paribu iptal isteğini kabul etti ancak son durum doğrulanamadı. Açık Emirler'i yenileyerek kontrol et. Ayrıntı: ${e.message ?: "Yenileme hatası"}"
                            } else e.message ?: "Emir iptal edilemedi."
                        }
                        finally { cancellingOrderId = "" }
                    }
                }, enabled = cancellingOrderId.isBlank(), colors = ButtonDefaults.buttonColors(containerColor = Red, contentColor = Color.White)) {
                    Text(if (cancellingOrderId == target.id) "İPTAL EDİLİYOR…" else "EVET, İPTAL ET")
                }
            },
            dismissButton = { TextButton(onClick = { if (cancellingOrderId.isBlank()) orderToCancel = null }, enabled = cancellingOrderId.isBlank()) { Text("VAZGEÇ", color = White) } },
            containerColor = Panel
        )
    }
    if (confirmOrder) {
        val market = selectedMarket
        val price = orderPrice.replace(',', '.').toDoubleOrNull() ?: 0.0
        val amount = orderAmount.replace(',', '.').toDoubleOrNull() ?: 0.0
        AlertDialog(
            onDismissRequest = { if (!orderBusy) confirmOrder = false },
            title = { Text(if (requestedSide == "AL") "GERÇEK ALIŞ EMRİ" else "GERÇEK SATIŞ EMRİ", color = if (requestedSide == "AL") ParibuBrandGreen else Red) },
            text = { Text("${market?.symbol ?: ""}\nMiktar: $amount\nLimit fiyat: ₺${fmt.format(price)}\nToplam: ₺${fmt.format(price * amount)}\n\nBu emir gerçek Paribu hesabına gönderilecek. Onaylıyor musun?", color = White) },
            confirmButton = { Button(onClick = {
                if (!orderBusy && market != null) scope.launch {
                    orderBusy = true; error = ""; status = ""
                    try {
                        // Reserve daily allowance before the network call; if the connection drops after
                        // Paribu accepted the order, the local risk counter cannot accidentally reset.
                        val today = java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.US).format(java.util.Date())
                        val old = if (prefs.getString("paribu_real_daily_day", "") == today) prefs.getFloat("paribu_real_daily_used", 0f) else 0f
                        val reserved = prefs.edit().putString("paribu_real_daily_day", today)
                            .putFloat("paribu_real_daily_used", old + (price * amount).toFloat()).commit()
                        if (!reserved) throw ParibuOrderNotSubmittedException("Günlük işlem limiti güvenli şekilde kaydedilemedi. Emir gönderilmedi.")
                        val result = withContext(Dispatchers.IO) { ParibuApi.placeLimitOrder(apiKey, apiSecret, market.symbol, if (requestedSide == "AL") "buy" else "sell", price, amount) }
                        status = result.message
                        confirmOrder = false; selectedMarket = null; selected = "AÇIK EMİRLER"
                        load()
                    } catch (e: Exception) {
                        if (e is ParibuOrderNotSubmittedException) {
                            error = e.message ?: "Emir gönderilmedi."
                        } else if (e is ParibuOrderRejectedException) {
                            // A definite exchange rejection means no order was accepted; release the reservation.
                            val todayKey = java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.US).format(java.util.Date())
                            val currentUsed = if (prefs.getString("paribu_real_daily_day", "") == todayKey) prefs.getFloat("paribu_real_daily_used", 0f) else 0f
                            prefs.edit().putFloat("paribu_real_daily_used", (currentUsed - (price * amount).toFloat()).coerceAtLeast(0f)).commit()
                            error = e.message ?: "Paribu emri reddetti. Günlük limit rezervasyonu geri alındı."
                        } else {
                            // A timeout/connection loss is ambiguous: keep the reservation to prevent a duplicate
                            // order from exceeding the daily cap until the user checks Open Orders.
                            error = "Emir sonucu doğrulanamadı. Güvenlik için günlük limit ayrılmış olarak tutuldu. Açık Emirler'i yenilemeden aynı emri tekrar gönderme. Ayrıntı: ${e.message ?: "Bağlantı hatası"}"
                        }
                    }
                    finally { orderBusy = false }
                }
            }, enabled = !orderBusy, colors = ButtonDefaults.buttonColors(containerColor = if (requestedSide == "AL") ParibuBrandGreen else Red, contentColor = Color.Black)) { Text(if (orderBusy) "GÖNDERİLİYOR…" else "EMRİ GÖNDER") } },
            dismissButton = { TextButton(onClick = { if (!orderBusy) confirmOrder = false }) { Text("VAZGEÇ", color = White) } },
            containerColor = Panel
        )
    }
    Column(Modifier.fillMaxSize().background(Black).padding(horizontal = 14.dp, vertical = 10.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack, contentPadding = PaddingValues(horizontal = 2.dp)) { Text("← ANA SAYFA", color = ParibuBrandGreen) }
            Text("PARİBU İŞLEM MERKEZİ", color = ParibuBrandGreen, fontWeight = FontWeight.Black, fontSize = 16.sp)
            TextButton(onClick = { scope.launch { load() } }, enabled = !busy && !orderBusy, contentPadding = PaddingValues(horizontal = 2.dp)) { Text(if (busy) "…" else "↻", color = ParibuBrandGreen, fontSize = 20.sp) }
        }
        Text("CANLI PARİBU PİYASALARI • GERÇEK EMİR", color = Muted, fontSize = 11.sp, letterSpacing = 1.sp)
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            DashboardMetric("TL COİN ÇİFTİ", "${tickers.size}", ParibuBrandGreen, Modifier.weight(1f))
            DashboardMetric("AÇIK EMİR", "${data?.openOrders?.size ?: "—"}", Yellow, Modifier.weight(1f))
            DashboardMetric("İŞLEM KAYDI", "${data?.trades?.size ?: "—"}", White, Modifier.weight(1f))
        }
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(10.dp)).padding(4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            listOf("ALIM-SATIM", "AÇIK EMİRLER", "VARLIKLAR").forEach { tab ->
                val active = selected == tab
                Surface(color = if (active) ParibuBrandGreen else Color.Transparent, shape = RoundedCornerShape(8.dp), modifier = Modifier.weight(1f).clickable { selected = tab; selectedMarket = null }) {
                    Text(tab, color = if (active) Color.White else Muted, fontWeight = FontWeight.Bold, fontSize = 9.sp, modifier = Modifier.padding(vertical = 11.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        if (error.isNotBlank()) { Surface(color = Color(0xFF351B1B), shape = RoundedCornerShape(9.dp)) { Text(error, color = Red, fontSize = 10.sp, modifier = Modifier.padding(10.dp)) }; Spacer(Modifier.height(6.dp)) }
        if (status.isNotBlank()) { Surface(color = Color(0xFF15382D), shape = RoundedCornerShape(9.dp)) { Text(status, color = ParibuBrandGreen, fontSize = 10.sp, modifier = Modifier.padding(10.dp)) }; Spacer(Modifier.height(6.dp)) }
        Text(if (busy) "PARİBU PİYASALARI GÜNCELLENİYOR…" else if (lastRefresh > 0) "SON SENKRON: ${java.text.SimpleDateFormat("dd.MM.yyyy HH:mm:ss", java.util.Locale("tr","TR")).format(java.util.Date(lastRefresh))}" else "API BAĞLANTISI BEKLENİYOR", color = Muted, fontSize = 9.sp)
        Spacer(Modifier.height(7.dp))
        when {
            selectedMarket != null -> {
                val market = selectedMarket!!
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { selectedMarket = null }) { Text("← COİN LİSTESİ", color = ParibuBrandGreen) }
                    Text(market.symbol.replace("_", "/"), color = White, fontWeight = FontWeight.Black, fontSize = 16.sp)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { requestedSide = "AL" }, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = if (requestedSide == "AL") ParibuBrandGreen else Panel, contentColor = if (requestedSide == "AL") Color.Black else White)) { Text("AL") }
                    Button(onClick = { requestedSide = "SAT" }, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = if (requestedSide == "SAT") Red else Panel, contentColor = if (requestedSide == "SAT") Color.Black else White)) { Text("SAT") }
                }
                Text("Son fiyat: ₺${fmt.format(market.last)}", color = ParibuBrandGreen, fontWeight = FontWeight.Bold, modifier = Modifier.padding(vertical = 7.dp))
                OutlinedTextField(value = orderPrice, onValueChange = { orderPrice = it.filter { c -> c.isDigit() || c == '.' || c == ',' } }, label = { Text("Limit fiyatı (TL)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(7.dp))
                OutlinedTextField(value = orderAmount, onValueChange = { orderAmount = it.filter { c -> c.isDigit() || c == '.' || c == ',' } }, label = { Text("Miktar (${market.symbol.substringBefore('_')})") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                val estimated = (orderPrice.replace(',', '.').toDoubleOrNull() ?: 0.0) * (orderAmount.replace(',', '.').toDoubleOrNull() ?: 0.0)
                Text("Tahmini emir tutarı: ₺${fmt.format(estimated)}", color = White, fontWeight = FontWeight.Bold, modifier = Modifier.padding(vertical = 8.dp))
                val todayKey = java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.US).format(java.util.Date())
                val usedTodayTl = if (prefs.getString("paribu_real_daily_day", "") == todayKey) prefs.getFloat("paribu_real_daily_used", 0f).toDouble().coerceAtLeast(0.0) else 0.0
                val dailyCapTl = prefs.getFloat("real_daily_limit_tl", 100000f).toDouble().coerceIn(1.0, 100000.0)
                val dailyRemainingTl = (dailyCapTl - usedTodayTl).coerceAtLeast(0.0)
                Surface(color = Color(0xFF17231F), shape = RoundedCornerShape(9.dp), modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                        Column { Text("GÜNLÜK KULLANILAN", color = Muted, fontSize = 8.sp); Text("₺${fmt.format(usedTodayTl)}", color = White, fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                        Column(horizontalAlignment = Alignment.End) { Text("KALAN LİMİT", color = Muted, fontSize = 8.sp); Text("₺${fmt.format(dailyRemainingTl)}", color = if (dailyRemainingTl > 0) ParibuBrandGreen else Red, fontSize = 12.sp, fontWeight = FontWeight.Black) }
                    }
                }
                Spacer(Modifier.height(5.dp))
                Text("İşlem başı üst sınır ₺10.000 • Günlük toplam sınır ₺100.000", color = Muted, fontSize = 9.sp)
                Button(onClick = { submitOrder() }, enabled = !orderBusy, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = if (requestedSide == "AL") ParibuBrandGreen else Red, contentColor = Color.Black)) { Text(if (requestedSide == "AL") "ALIŞ EMRİNİ GÖZDEN GEÇİR" else "SATIŞ EMRİNİ GÖZDEN GEÇİR", fontWeight = FontWeight.Black) }
            }
            selected == "ALIM-SATIM" -> {
                Text("PARİBU TL PİYASALARINDAKİ TÜM COİNLER", color = ParibuBrandGreen, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                OutlinedTextField(value = search, onValueChange = { search = it }, label = { Text("Coin ara (BTC, ETH, SOL…)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(6.dp))
                LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(tickers.filter { it.symbol.contains(search.trim(), ignoreCase = true) || it.symbol.substringBefore('_').contains(search.trim(), ignoreCase = true) }, key = { it.symbol }) { market ->
                        val baseAsset = market.symbol.substringBefore('_').uppercase()
                        val heldAsset = data?.assets?.firstOrNull { it.symbol.equals(baseAsset, ignoreCase = true) }
                        val heldAmount = heldAsset?.total?.replace(",", ".")?.toDoubleOrNull()
                            ?: if (heldAsset != null) {
                                val available = heldAsset.available.replace(",", ".").toDoubleOrNull() ?: 0.0
                                val locked = heldAsset.locked.replace(",", ".").toDoubleOrNull() ?: 0.0
                                available + locked
                            } else 0.0
                        // Only color the trade actions when the refreshed Paribu account data
                        // confirms a positive balance for this market's base asset.
                        val isOwned = data != null && heldAmount > 0.0
                        val inactiveButton = Color(0xFF45484D)
                        Surface(color = Panel, shape = RoundedCornerShape(9.dp), modifier = Modifier.fillMaxWidth()) {
                            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                Column(Modifier.weight(1f)) {
                                    Text(baseAsset, color = White, fontWeight = FontWeight.Bold, fontSize = 12.sp, maxLines = 1)
                                }
                                Column(horizontalAlignment = Alignment.End, modifier = Modifier.widthIn(min = 82.dp)) {
                                    Text("GÜNCEL FİYAT", color = Muted, fontSize = 7.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                                    Text("₺${fmt.format(market.last)}", color = ParibuBrandGreen, fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, softWrap = false)
                                }
                                Button(onClick = { chooseMarket(market, "AL") }, modifier = Modifier.width(42.dp).height(28.dp), contentPadding = PaddingValues(0.dp), colors = ButtonDefaults.buttonColors(containerColor = if (isOwned) ParibuBrandGreen else inactiveButton, contentColor = if (isOwned) Color.Black else White)) { Text("AL", fontWeight = FontWeight.Black, fontSize = 10.sp) }
                                Button(onClick = { chooseMarket(market, "SAT") }, modifier = Modifier.width(44.dp).height(28.dp), contentPadding = PaddingValues(0.dp), colors = ButtonDefaults.buttonColors(containerColor = if (isOwned) Red else inactiveButton, contentColor = if (isOwned) Color.Black else White)) { Text("SAT", fontWeight = FontWeight.Black, fontSize = 10.sp) }
                            }
                        }
                    }
                }
            }
            selected == "AÇIK EMİRLER" -> {
                Text("BEKLEYEN ALIŞ / SATIŞ EMİRLERİ", color = ParibuBrandGreen, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                if (data?.openOrders.isNullOrEmpty()) EmptyTradeState(if (busy) "Emirler yükleniyor…" else "Açık emir bulunamadı veya API yanıtı boş.")
                else LazyColumn(verticalArrangement = Arrangement.spacedBy(7.dp)) { items(data!!.openOrders, key = { it.id }) { row -> TradeActivityCard(row, true, onCancel = { orderToCancel = row }) } }
            }
            else -> {
                Text("PARİBU HESAP BAKİYELERİ", color = ParibuBrandGreen, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                if (data?.assets.isNullOrEmpty()) EmptyTradeState(if (busy) "Bakiyeler yükleniyor…" else "Varlık bakiyesi bulunamadı.")
                else LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) { items(data!!.assets) { asset ->
                    Surface(color = Panel, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                        Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column { Text(asset.symbol, color = White, fontWeight = FontWeight.Bold, fontSize = 14.sp); Text("Kullanılabilir ${asset.available}  •  Kilitli ${asset.locked}", color = Muted, fontSize = 9.sp) }
                            Column(horizontalAlignment = Alignment.End) { Text(asset.total, color = ParibuBrandGreen, fontWeight = FontWeight.Bold, fontSize = 13.sp); Text("Toplam miktar", color = Muted, fontSize = 8.sp) }
                        }
                    }
                } }
            }
        }
    }
}

@Composable private fun DashboardMetric(label: String, value: String, color: Color, modifier: Modifier = Modifier) {
    Surface(color = Panel, shape = RoundedCornerShape(10.dp), modifier = modifier) { Column(Modifier.padding(10.dp)) { Text(label, color = Muted, fontSize = 8.sp, fontWeight = FontWeight.Bold); Spacer(Modifier.height(5.dp)); Text(value, color = color, fontWeight = FontWeight.Black, fontSize = 19.sp) } }
}

@Composable private fun EmptyTradeState(message: String) {
    Surface(color = Panel, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) { Text(message, color = Muted, fontSize = 11.sp, modifier = Modifier.padding(16.dp)) }
}

@Composable private fun TradeActivityCard(row: ParibuApi.ActivityRow, openOrder: Boolean, onCancel: (() -> Unit)? = null) {
    val side = row.side.uppercase()
    val buy = side.contains("BUY") || side.contains("AL")
    Surface(color = Panel, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(11.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface(color = if (buy) Color(0xFF15382D) else Color(0xFF3A2020), shape = RoundedCornerShape(6.dp)) { Text(if (buy) "ALIŞ" else if (side.contains("SELL") || side.contains("SAT")) "SATIŞ" else side.ifBlank { "İŞLEM" }, color = if (buy) ParibuBrandGreen else Red, fontWeight = FontWeight.Bold, fontSize = 9.sp, modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)) }
                    Spacer(Modifier.width(8.dp)); Text(row.market.ifBlank { "PARİBU" }, color = White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                }
                Text(row.status.ifBlank { if (openOrder) "BEKLİYOR" else "GERÇEKLEŞTİ" }, color = if (openOrder) Yellow else ParibuBrandGreen, fontSize = 9.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                MiniTradeValue("MİKTAR", row.amount)
                MiniTradeValue("FİYAT", row.price)
                MiniTradeValue("TOPLAM", row.total)
            }
            Spacer(Modifier.height(6.dp))
            Text("${row.time}  •  Emir/işlem: ${row.id}", color = Muted, fontSize = 8.sp)
            if (openOrder && onCancel != null) {
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = onCancel,
                    enabled = row.id.isNotBlank() && row.id != "—" && row.id != "null",
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = Red, contentColor = Color.White)
                ) { Text("EMRİ İPTAL ET", fontWeight = FontWeight.Bold) }
            }
        }
    }
}

@Composable private fun MiniTradeValue(label: String, value: String) { Column { Text(label, color = Muted, fontSize = 8.sp); Text(value, color = White, fontSize = 10.sp, fontWeight = FontWeight.SemiBold) } }

@Composable
private fun SettingsScreen(
    prefs: android.content.SharedPreferences,
    onBack: () -> Unit,
    onReset: () -> Unit,
    initialCapital: Double,
    usdTry: Double?,
    onSaveInitialCapital: (Double) -> Unit,
    onStopBot: () -> Unit,
    onBackup: () -> Unit,
    onRestore: () -> Unit,
    onUpdate: () -> Unit
) {
    var paribuKey by remember { mutableStateOf("") }
    var paribuSecret by remember { mutableStateOf("") }
    var showSecret by remember { mutableStateOf(false) }
    var credentialsSaved by remember { mutableStateOf(false) }
    var section by remember { mutableStateOf("Genel") }
    var connectionBusy by remember { mutableStateOf(false) }
    var connectionMessage by remember { mutableStateOf("") }
    var connectionOk by remember { mutableStateOf(false) }
    var syncedAssets by remember { mutableStateOf<List<ParibuApi.AssetBalance>>(emptyList()) }
    var lastBalanceSync by remember { mutableStateOf("") }
    var capitalInput by remember(initialCapital) { mutableStateOf(initialCapital.toString()) }
    var capitalMessage by remember { mutableStateOf("") }
    var maxPositionsInput by remember { mutableStateOf(prefs.getInt("bot_max_positions", 5).toString()) }
    var cryptoPoolInput by remember { mutableStateOf(prefs.getFloat("crypto_bot_capital", (initialCapital * .50).toFloat()).toString()) }
    var fxPoolInput by remember { mutableStateOf(prefs.getFloat("fx_bot_capital", (initialCapital * .25).toFloat()).toString()) }
    var metalsPoolInput by remember { mutableStateOf(prefs.getFloat("metals_bot_capital", (initialCapital * .25).toFloat()).toString()) }
    var stopInput by remember { mutableStateOf(prefs.getFloat("bot_stop_pct", 2f).toString()) }
    var takeProfitInput by remember { mutableStateOf(prefs.getFloat("bot_take_profit_pct", 5f).toString()) }
    var activationInput by remember { mutableStateOf(prefs.getFloat("bot_trailing_activate_pct", 3f).toString()) }
    var trailingInput by remember { mutableStateOf(prefs.getFloat("bot_trailing_distance_pct", 1.5f).toString()) }
    var minScoreInput by remember { mutableStateOf(prefs.getInt("bot_min_score", 72).toString()) }
    var minVolumeInput by remember { mutableStateOf(prefs.getFloat("bot_min_volume", 2_000_000f).toString()) }
    var tradeLimitInput by remember { mutableStateOf(prefs.getFloat("bot_trade_limit", 9999f).toString()) }
    var realTradeLimitInput by remember { mutableStateOf(prefs.getFloat("real_trade_limit_tl", 10000f).toString()) }
    var realDailyLimitInput by remember { mutableStateOf(prefs.getFloat("real_daily_limit_tl", 100000f).toString()) }
    var autoStart by remember { mutableStateOf(prefs.getBoolean("bot_autostart", true)) }
    var botSettingsMessage by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val context = androidx.compose.ui.platform.LocalContext.current

    fun securePrefs(): android.content.SharedPreferences {
        val masterKey = androidx.security.crypto.MasterKey.Builder(context)
            .setKeyScheme(androidx.security.crypto.MasterKey.KeyScheme.AES256_GCM).build()
        return androidx.security.crypto.EncryptedSharedPreferences.create(
            context, "paribu_secure_credentials", masterKey,
            androidx.security.crypto.EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            androidx.security.crypto.EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }

    Column(Modifier.fillMaxSize().background(Black).padding(16.dp).verticalScroll(rememberScrollState())) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
            TextButton(onClick = onBack) { Text("← ANA SAYFA", color = Yellow) }
            Text("AYAR MERKEZİ", color = Yellow, fontWeight = FontWeight.Black, fontSize = 22.sp)
        }
        Text("HESAP • GÜVENLİK • UYGULAMA YÖNETİMİ", color = Muted, fontSize = 9.sp, letterSpacing = 1.sp)
        Spacer(Modifier.height(14.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
        ) {
            // Keep General first and let every tab keep a readable width on narrow screens.
            listOf("Genel", "Paribu bağlantısı", "Haberler", "Yedekleme", "Güncelleme").forEach { item ->
                val selected = section == item
                Surface(
                    color = if (selected) (if (item == "Paribu bağlantısı") ParibuBrandGreen else Yellow) else Panel,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.clickable { section = item }
                ) {
                    Text(item, color = if (selected) (if (item == "Paribu bağlantısı") Color.White else Black) else White, fontSize = 15.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 17.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        maxLines = 1)
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        when (section) {
            "Paribu bağlantısı" -> {
                Surface(color = Panel, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("PARİBU HESAP SENKRONİZASYONU", color = ParibuBrandGreen, fontWeight = FontWeight.Black, fontSize = 13.sp, modifier = Modifier.weight(1f))
                            Text("API", color = ParibuBrandGreen, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                        }
                        Spacer(Modifier.height(7.dp))
                        Text("Paribu API anahtarlarını girerek hesap bakiyeni ve varlıklarını uygulamada görüntülemeye hazırlan.", color = Muted, fontSize = 11.sp)
                        Spacer(Modifier.height(12.dp))
                        Text("API KEY", color = White, fontWeight = FontWeight.Bold, fontSize = 10.sp)
                        OutlinedTextField(value = paribuKey, onValueChange = { paribuKey = it }, modifier = Modifier.fillMaxWidth(),
                            placeholder = { Text("Paribu API Key") }, singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = ParibuBrandGreen, unfocusedBorderColor = Color.DarkGray, focusedTextColor = White, unfocusedTextColor = White))
                        Spacer(Modifier.height(9.dp))
                        Text("SECRET KEY", color = White, fontWeight = FontWeight.Bold, fontSize = 10.sp)
                        OutlinedTextField(value = paribuSecret, onValueChange = { paribuSecret = it }, modifier = Modifier.fillMaxWidth(),
                            placeholder = { Text("Paribu Secret Key") }, singleLine = true, visualTransformation =
                                if (showSecret) androidx.compose.ui.text.input.VisualTransformation.None else androidx.compose.ui.text.input.PasswordVisualTransformation(),
                            trailingIcon = { TextButton(onClick = { showSecret = !showSecret }) { Text(if (showSecret) "GİZLE" else "GÖSTER", color = ParibuBrandGreen, fontSize = 9.sp) } },
                            colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = ParibuBrandGreen, unfocusedBorderColor = Color.DarkGray, focusedTextColor = White, unfocusedTextColor = White))
                        Spacer(Modifier.height(10.dp))
                        Button(onClick = {
                            try {
                                require(paribuKey.isNotBlank() && paribuSecret.isNotBlank()) { "API Key ve Secret alanlarını doldur." }
                                securePrefs().edit().putString("api_key", paribuKey.trim()).putString("api_secret", paribuSecret.trim()).apply()
                                credentialsSaved = true
                                connectionMessage = "API bilgileri şifreli kaydedildi. Bağlantıyı ayrıca test et."
                                connectionOk = false
                            } catch (e: Exception) { credentialsSaved = false; connectionMessage = e.message ?: "Kayıt başarısız"; connectionOk = false }
                        }, modifier = Modifier.fillMaxWidth().height(54.dp), colors = ButtonDefaults.buttonColors(containerColor = ParibuBrandGreen, contentColor = Color.White)) {
                            Text("API BİLGİLERİNİ ŞİFRELİ KAYDET", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        }
                        if (credentialsSaved) Text("API bilgileri Android Keystore destekli şifreli alana kaydedildi.", color = ParibuBrandGreen, fontSize = 10.sp)
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = {
                                scope.launch {
                                    connectionBusy = true
                                    connectionMessage = "Paribu hesabı doğrulanıyor…"
                                    connectionOk = false
                                    try {
                                        val stored = securePrefs()
                                        val key = paribuKey.trim().ifBlank { stored.getString("api_key", "").orEmpty() }
                                        val secret = paribuSecret.trim().ifBlank { stored.getString("api_secret", "").orEmpty() }
                                        val result = withContext(Dispatchers.IO) { ParibuApi.testConnection(key, secret) }
                                        connectionMessage = "Bağlantı başarılı • ${result.summary} HTTP ${result.httpCode}"
                                        connectionOk = true
                                    } catch (e: Exception) {
                                        connectionMessage = e.message ?: "Bağlantı kurulamadı. API izinlerini ve anahtar bilgilerini kontrol et."
                                        connectionOk = false
                                    } finally { connectionBusy = false }
                                }
                            },
                            enabled = !connectionBusy,
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = ParibuBrandGreen)
                        ) { Text(if (connectionBusy) "BAĞLANTI TEST EDİLİYOR…" else "PARİBU BAĞLANTISINI TEST ET") }
                        if (connectionMessage.isNotBlank()) Text(connectionMessage, color = if (connectionOk) ParibuBrandGreen else Red, fontSize = 10.sp)
                        Spacer(Modifier.height(8.dp))
                        Button(
                            onClick = {
                                scope.launch {
                                    connectionBusy = true
                                    connectionMessage = "Paribu bakiyeleri alınıyor…"
                                    connectionOk = false
                                    try {
                                        val stored = securePrefs()
                                        val key = paribuKey.trim().ifBlank { stored.getString("api_key", "").orEmpty() }
                                        val secret = paribuSecret.trim().ifBlank { stored.getString("api_secret", "").orEmpty() }
                                        val result = withContext(Dispatchers.IO) { ParibuApi.testConnection(key, secret) }
                                        syncedAssets = result.assets
                                        lastBalanceSync = java.text.SimpleDateFormat("dd.MM.yyyy HH:mm:ss", java.util.Locale("tr", "TR")).format(java.util.Date())
                                        connectionMessage = "Hesap senkronizasyonu tamamlandı • ${result.summary}"
                                        connectionOk = true
                                    } catch (e: Exception) {
                                        connectionMessage = e.message ?: "Bakiye senkronizasyonu başarısız."
                                        connectionOk = false
                                    } finally { connectionBusy = false }
                                }
                            },
                            enabled = !connectionBusy,
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(containerColor = ParibuBrandGreen, contentColor = Color.White)
                        ) { Text(if (connectionBusy) "SENKRONİZE EDİLİYOR…" else "PARİBU BAKİYELERİNİ SENKRONİZE ET", fontWeight = FontWeight.Bold) }
                        if (syncedAssets.isNotEmpty()) {
                            Spacer(Modifier.height(10.dp))
                            Text("PARİBU VARLIKLARI", color = Yellow, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                            Text("Son güncelleme: $lastBalanceSync", color = Muted, fontSize = 9.sp)
                            syncedAssets.forEach { asset ->
                                Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Text(asset.symbol, color = White, fontWeight = FontWeight.Bold, fontSize = 12.sp, modifier = Modifier.weight(1f))
                                    Column(horizontalAlignment = Alignment.End) {
                                        Text("Toplam: ${asset.total}", color = ParibuBrandGreen, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                        Text("Kullanılabilir: ${asset.available}  •  Kilitli: ${asset.locked}", color = Muted, fontSize = 9.sp)
                                    }
                                }
                                Divider(color = Color.DarkGray)
                            }
                        } else if (lastBalanceSync.isNotBlank()) {
                            Text("Paribu yanıtı alındı ancak bakiye alanları otomatik eşleştirilemedi. Yanıt biçimi için teknik eşleştirme gerekiyor.", color = Yellow, fontSize = 10.sp)
                        }
                        Spacer(Modifier.height(8.dp))
                        Text("Güvenlik: Okuma ve emir oluşturma/iptal izinleri yeterlidir. Para çekme, depozit adresi oluşturma ve transfer beyanı izinlerini kapalı tut. Secret anahtarını sohbetten kimseyle paylaşma.", color = Yellow, fontSize = 10.sp)
                        Spacer(Modifier.height(8.dp))
                        Text("Bu bölüm yalnızca Paribu API bağlantısını ve bakiye okumasını test eder. Akıllı botun otomatik alım-satımı yalnızca sanal portföyde çalışır; gerçek emir göndermez.", color = Muted, fontSize = 10.sp)
                    }
                }
                Spacer(Modifier.height(12.dp))
                Text("API anahtarı: Okuma + Trade (emir oluşturma/iptal). Para çekme ve transfer izinleri kapalı olmalı.", color = Muted, fontSize = 10.sp)
            }
            "Genel" -> {
                settingsCard("UYGULAMA PROFİLİ", "Kripto Trade Pro • Akıllı Bot ve Sanal Portföy", "Sanal işlemler Binance USDT piyasa verileriyle simüle edilir. Gerçek Paribu emirleri gönderilmez.")
                Spacer(Modifier.height(10.dp))
                Surface(color = Panel, shape = RoundedCornerShape(13.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp)) {
                        Text("SANAL PORTFÖY SERMAYESİ", color = Yellow, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                        Text("Sermayeyi yalnızca dolar (USD) olarak gir. Güncel kurla TL karşılığı otomatik olarak yanında görünür. TL alanı giriş yapmaz ve dolar tutarını değiştirmez.", color = Muted, fontSize = 12.sp)
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(value = capitalInput, onValueChange = { capitalInput = it.filter { ch -> ch.isDigit() || ch == '.' || ch == ',' } }, label = { Text("Toplam $") }, singleLine = true, modifier = Modifier.weight(1.1f), textStyle = androidx.compose.ui.text.TextStyle(fontSize = 13.sp, fontWeight = FontWeight.SemiBold), colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Yellow, unfocusedBorderColor = Color.DarkGray, focusedTextColor = White, unfocusedTextColor = White, focusedLabelColor = Yellow, unfocusedLabelColor = Muted))
                            OutlinedTextField(value = cryptoPoolInput, onValueChange = { cryptoPoolInput = it.filter { c -> c.isDigit() || c == '.' } }, label = { Text("Kripto $") }, singleLine = true, modifier = Modifier.weight(1f), textStyle = androidx.compose.ui.text.TextStyle(fontSize = 12.sp), colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Yellow, unfocusedBorderColor = Color.DarkGray, focusedTextColor = White, unfocusedTextColor = White))
                            OutlinedTextField(value = fxPoolInput, onValueChange = { fxPoolInput = it.filter { c -> c.isDigit() || c == '.' } }, label = { Text("Döviz $") }, singleLine = true, modifier = Modifier.weight(1f), textStyle = androidx.compose.ui.text.TextStyle(fontSize = 12.sp), colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Yellow, unfocusedBorderColor = Color.DarkGray, focusedTextColor = White, unfocusedTextColor = White))
                            OutlinedTextField(value = metalsPoolInput, onValueChange = { metalsPoolInput = it.filter { c -> c.isDigit() || c == '.' } }, label = { Text("Maden $") }, singleLine = true, modifier = Modifier.weight(1f), textStyle = androidx.compose.ui.text.TextStyle(fontSize = 12.sp), colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Yellow, unfocusedBorderColor = Color.DarkGray, focusedTextColor = White, unfocusedTextColor = White))
                        }
                        val entered = capitalInput.replace(',', '.').toDoubleOrNull() ?: 0.0
                        val rate = usdTry ?: 0.0
                        Text("TL karşılığı: ${if (rate > 0) "₺${fmt.format(entered * rate)}" else "Kur bekleniyor"}", color = Green, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                        Text(if (rate > 0) "Online gösterge kur: 1 USD = ${fmt.format(rate)} TL" else "Kur alınamadı. İnternet bağlantısını kontrol et.", color = Muted, fontSize = 11.sp)
                        Button(onClick = {
                            if (entered >= 10.0 && entered <= 100000000.0) {
                                onSaveInitialCapital(entered)
                                capitalMessage = "Sanal sermaye ${fmt.format(entered)} USD olarak kaydedildi. TL karşılığı yalnızca bilgilendirme amaçlıdır."
                            } else capitalMessage = "10 USD ile 100.000.000 USD arasında geçerli bir tutar gir."
                        }, modifier = Modifier.fillMaxWidth().height(54.dp), colors = ButtonDefaults.buttonColors(containerColor = Yellow, contentColor = Black)) { Text("SERMAYEYİ KAYDET", fontWeight = FontWeight.Bold, fontSize = 16.sp) }
                        if (capitalMessage.isNotBlank()) Text(capitalMessage, color = if (capitalMessage.startsWith("Sanal")) Green else Red, fontSize = 10.sp)
                        Text("Kaydedince açık pozisyonların maliyeti korunur; kullanılabilir nakit yeni sermayeye göre yeniden hesaplanır.", color = Muted, fontSize = 9.sp)
                    }
                }
                Spacer(Modifier.height(10.dp))
                Surface(color = Panel, shape = RoundedCornerShape(13.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp)) {
                        Text("AKILLI SANAL BOT AYARLARI", color = Yellow, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                        Text("Botların kullanabileceği USD sermayesini ayrı ayrı belirle. Her bot kendi bütçesini aşamaz.", color = Muted, fontSize = 12.sp)
                        Text("Üç bot bütçesinin toplamı, toplam sanal sermayeyi aşamaz.", color = Muted, fontSize = 10.sp)
                        BotSettingField("Maksimum açık pozisyon sayısı (1–50)", maxPositionsInput) { maxPositionsInput = it.filter(Char::isDigit) }
                        BotSettingField("Zarar kes (%)", stopInput) { stopInput = it.filter { c -> c.isDigit() || c == '.' } }
                        BotSettingField("Kâr al hedefi (%)", takeProfitInput) { takeProfitInput = it.filter { c -> c.isDigit() || c == '.' } }
                        BotSettingField("Takip eden stop başlama kârı (%)", activationInput) { activationInput = it.filter { c -> c.isDigit() || c == '.' } }
                        BotSettingField("Zirveden geri çekilme (%)", trailingInput) { trailingInput = it.filter { c -> c.isDigit() || c == '.' } }
                        BotSettingField("Minimum sinyal puanı (50-95)", minScoreInput) { minScoreInput = it.filter(Char::isDigit) }
                        BotSettingField("Minimum 24 saatlik hacim (USDT)", minVolumeInput) { minVolumeInput = it.filter { c -> c.isDigit() || c == '.' } }
                        Spacer(Modifier.height(6.dp))
                        Text("YENİ SANAL BOT KONTROLLERİ", color = Yellow, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        BotSettingField("İşlem başı üst limit (USDT)", tradeLimitInput) { tradeLimitInput = it.filter { c -> c.isDigit() || c == '.' } }
                        Text("Limit boş veya 0 ise bot yeni sanal alım yapmaz. Her işlem ayrıca sanal öz sermayenin %2'siyle sınırlandırılır.", color = Muted, fontSize = 9.sp)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Uygulama açılınca botu başlat", color = White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                Text("Yalnızca sanal bot servisi başlar; gerçek emir gönderilmez.", color = Muted, fontSize = 9.sp)
                            }
                            Switch(checked = autoStart, onCheckedChange = { autoStart = it })
                        }
                        Text("Açık pozisyon sınırı senin belirlediğin değer • Üç ayrı USD bot bütçesi • 24 saat + 7 gün + 30 gün taraması • Simülasyon komisyonu: işlem başına %0,10", color = Muted, fontSize = 9.sp)
                        Button(onClick = {
                            val maxPos = maxPositionsInput.toIntOrNull(); val cryptoPool = cryptoPoolInput.toFloatOrNull(); val fxPool = fxPoolInput.toFloatOrNull(); val metalsPool = metalsPoolInput.toFloatOrNull(); val totalPool = capitalInput.replace(',', '.').toFloatOrNull(); val stop = stopInput.toFloatOrNull(); val takeProfit = takeProfitInput.toFloatOrNull(); val activation = activationInput.toFloatOrNull(); val trailing = trailingInput.toFloatOrNull(); val score = minScoreInput.toIntOrNull(); val volume = minVolumeInput.toFloatOrNull(); val tradeLimit = if (tradeLimitInput.isBlank()) 0f else tradeLimitInput.toFloatOrNull()
                            if (maxPos == null || maxPos !in 1..50 || cryptoPool == null || fxPool == null || metalsPool == null || totalPool == null || cryptoPool < 0 || fxPool < 0 || metalsPool < 0 || cryptoPool + fxPool + metalsPool > totalPool || stop == null || stop !in 0.5f..20f || takeProfit == null || takeProfit !in 0.5f..100f || activation == null || activation !in 0.5f..50f || trailing == null || trailing !in 0.2f..20f || score == null || score !in 50..95 || volume == null || volume < 0f || tradeLimit == null || tradeLimit < 0f) botSettingsMessage = "Alanları kontrol et. İşlem limiti 0 veya daha büyük olmalı; diğer risk sınırları geçerli aralıkta olmalı."
                            else {
                                prefs.edit().remove("bot_allocation_pct").putInt("bot_max_positions", maxPos).putFloat("crypto_bot_capital", cryptoPool).putFloat("fx_bot_capital", fxPool).putFloat("metals_bot_capital", metalsPool).putFloat("bot_stop_pct", stop).putFloat("bot_take_profit_pct", takeProfit).putFloat("bot_trailing_activate_pct", activation).putFloat("bot_trailing_distance_pct", trailing).putInt("bot_min_score", score).putFloat("bot_min_volume", volume).putFloat("bot_trade_limit", tradeLimit).putBoolean("bot_autostart", autoStart).putBoolean("bot_config_approved", true).apply()
                                if (autoStart) {
                                    val botIntent = Intent(context, MarketMonitorService::class.java)
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(botIntent) else context.startService(botIntent)
                                } else context.stopService(Intent(context, MarketMonitorService::class.java))
                                botSettingsMessage = if (tradeLimit == 0f) "Ayarlar kaydedildi. İşlem limiti girilene kadar yeni sanal alım yapılmayacak." else "Bot ayarları, işlem limiti ve otomatik başlatma tercihi kaydedildi."
                            }
                        }, modifier = Modifier.fillMaxWidth().height(54.dp), colors = ButtonDefaults.buttonColors(containerColor = Yellow, contentColor = Black)) { Text("BOT AYARLARINI KAYDET VE ONAYLA", fontWeight = FontWeight.Bold, fontSize = 15.sp) }
                        if (botSettingsMessage.isNotBlank()) Text(botSettingsMessage, color = if (botSettingsMessage.startsWith("Bot ayarları")) Green else Red, fontSize = 10.sp)
                    }
                }
                Spacer(Modifier.height(10.dp))
                Surface(color = Panel, shape = RoundedCornerShape(13.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp)) {
                        Text("GERÇEK PARİBU OTOMATİK İŞLEM AYARLARI", color = Yellow, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                        Text("Başlangıç limitleri kaydedilir. Sunucu tarafı Paribu Trade bağlantısı ve güvenlik testleri tamamlanmadan gerçek emir gönderimi kapalı kalır.", color = Muted, fontSize = 11.sp)
                        Spacer(Modifier.height(8.dp))
                        BotSettingField("İşlem başına maksimum TL", realTradeLimitInput) { realTradeLimitInput = it.filter { c -> c.isDigit() || c == '.' || c == ',' } }
                        BotSettingField("Günlük toplam işlem limiti TL", realDailyLimitInput) { realDailyLimitInput = it.filter { c -> c.isDigit() || c == '.' || c == ',' } }
                        Text("Risk profili: DENGELİ", color = Green, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        Text("Otomatik gerçek alım-satım tercihi: Sunucu entegrasyonu doğrulanana kadar KAPALI", color = Muted, fontSize = 10.sp)
                        Button(onClick = {
                            val perTrade = realTradeLimitInput.replace(',', '.').toFloatOrNull()
                            val daily = realDailyLimitInput.replace(',', '.').toFloatOrNull()
                            if (perTrade == null || perTrade < 10f || daily == null || daily < perTrade) {
                                botSettingsMessage = "Gerçek işlem limitlerini kontrol et. Günlük limit işlem başı limitten düşük olamaz."
                            } else {
                                prefs.edit().putFloat("real_trade_limit_tl", perTrade).putFloat("real_daily_limit_tl", daily)
                                    .putString("real_risk_profile", "BALANCED").putBoolean("real_auto_trade_enabled", false).apply()
                                botSettingsMessage = "Gerçek Paribu başlangıç limitleri kaydedildi: işlem başı ₺${fmt.format(perTrade)}, günlük ₺${fmt.format(daily)} • Dengeli risk. Gerçek emirler henüz kapalı."
                            }
                        }, modifier = Modifier.fillMaxWidth().height(50.dp), colors = ButtonDefaults.buttonColors(containerColor = Yellow, contentColor = Black)) {
                            Text("GERÇEK İŞLEM LİMİTLERİNİ KAYDET", fontWeight = FontWeight.Bold)
                        }
                        if (botSettingsMessage.isNotBlank()) Text(botSettingsMessage, color = if (botSettingsMessage.startsWith("Gerçek Paribu")) Green else Red, fontSize = 10.sp)
                    }
                }
                Spacer(Modifier.height(10.dp))
                settingsCard("BOT VE PORTFÖY", "Arka plan botu", "Botu durdurmak mevcut sanal bakiyeyi ve işlem geçmişini silmez.")
                OutlinedButton(onClick = onStopBot, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.outlinedButtonColors(contentColor = Yellow)) { Text("BOTU DURDUR") }
                OutlinedButton(onClick = onReset, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.outlinedButtonColors(contentColor = Red)) { Text("SANAL PORTFÖYÜ SIFIRLA") }
            }
            "Haberler" -> {
                Text("PİYASA HABERLERİ", color = Yellow, fontWeight = FontWeight.Black, fontSize = 15.sp)
                Text("Haber sayfası uygulamanın içinde açılır.", color = Muted, fontSize = 10.sp)
                Spacer(Modifier.height(8.dp))
                AndroidView(factory = { ctx -> WebView(ctx).apply { settings.javaScriptEnabled = true; settings.domStorageEnabled = true; webViewClient = WebViewClient(); loadUrl("https://www.paribu.com/gm") } }, modifier = Modifier.fillMaxWidth().height(560.dp), update = { })
            }
            "Yedekleme" -> {
                settingsCard("VERİ GÜVENLİĞİ", "Yedek oluştur ve geri yükle", "Sanal bakiye, açık pozisyonlar, işlem geçmişi ve uygulama ayarlarını JSON dosyası olarak sakla.")
                Button(onClick = onBackup, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Green, contentColor = Black)) { Text("YEDEK OLUŞTUR", fontWeight = FontWeight.Bold) }
                OutlinedButton(onClick = onRestore, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.outlinedButtonColors(contentColor = Yellow)) { Text("YEDEKTEN GERİ YÜKLE") }
                Spacer(Modifier.height(8.dp))
                Text("Not: API Secret bilgileri güvenlik nedeniyle JSON yedeğine dahil edilmez.", color = Yellow, fontSize = 10.sp)
            }
            else -> {
                settingsCard("UYGULAMA GÜNCELLEME", "Uygulamayı silmeden güncelle", "Yeni APK dosyasını seçip yükle. Aynı uygulama imzası ve daha yüksek sürüm numarası kullanıldığında sanal bakiye, açık pozisyonlar ve kayıtlar korunarak güncellenir. İlk kez kalıcı imzaya geçerken bir defalık yeniden kurulum gerekebilir.")
                OutlinedButton(onClick = onUpdate, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.outlinedButtonColors(contentColor = Yellow)) { Text("GÜNCELLEME APK'SINI SEÇ VE KUR") }
            }
        }
        Spacer(Modifier.height(20.dp))
        Text("KRİPTO TRADE PRO  •  GÜVENLİK ÖNCELİKLİ", color = Muted, fontSize = 9.sp, modifier = Modifier.align(Alignment.CenterHorizontally))
    }
}

@Composable
private fun BotSettingField(label: String, value: String, onValue: (String) -> Unit) {
    OutlinedTextField(value = value, onValueChange = onValue, label = { Text(label) }, singleLine = true,
        modifier = Modifier.fillMaxWidth(), textStyle = androidx.compose.ui.text.TextStyle(fontSize = 18.sp), colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = Yellow, unfocusedBorderColor = Color.DarkGray,
            focusedTextColor = White, unfocusedTextColor = White,
            focusedLabelColor = Yellow, unfocusedLabelColor = Muted))
}

@Composable
private fun BotCenterScreen(
    running: Boolean,
    coinCount: Int,
    lastScan: Long,
    error: String,
    paperCash: Double,
    openPositions: Int,
    closedTrades: Int,
    watchlistRaw: String,
    onBack: () -> Unit,
    onMacroBots: () -> Unit,
    onMetalsBots: () -> Unit,
    onScanOnly: () -> Unit,
    onToggle: () -> Unit,
    onEmergencyStop: () -> Unit
) {
    val watched = remember(watchlistRaw) { runCatching { val a = JSONArray(watchlistRaw); (0 until a.length()).map { a.getString(it) } }.getOrDefault(emptyList()) }
    Column(Modifier.fillMaxSize().background(Black).verticalScroll(rememberScrollState()).padding(16.dp)) {
        TextButton(onClick = onBack) { Text("← ANA EKRAN", color = Yellow) }
        Text("🤖 AKILLI BOT MERKEZİ", color = Yellow, fontWeight = FontWeight.Black, fontSize = 22.sp)
        Text("KRİPTO TRADE PRO • ORTAK RİSK MOTORU", color = Muted, fontSize = 11.sp)
        Spacer(Modifier.height(14.dp))
        Surface(color = Panel, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Text(if (running) "BOT ÇALIŞIYOR" else "BOT DURDURULDU", color = if (running) Green else Red, fontWeight = FontWeight.Black, fontSize = 18.sp)
                Text("Sanal bot otomatik alım-satım yapar. Gerçek Paribu emirleri gönderilmez. Ayarlar bölümündeki onaylı risk sınırlarını kullanır.", color = Muted, fontSize = 11.sp)
                Spacer(Modifier.height(12.dp))
                Button(onClick = onScanOnly, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Yellow, contentColor = Black)) {
                    Text("SADECE TARA • ALIM YAPMA", fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.height(7.dp))
                Button(onClick = onToggle, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = if (running) Red else Green, contentColor = Black)) {
                    Text(if (running) "OTOMATİK SANAL ALIM-SATIMI DURDUR" else "TARA VE UYGUNSA SANAL ALIM YAP", fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.height(7.dp))
                Button(onClick = onEmergencyStop, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFB3261E), contentColor = Color.White)) {
                    Text("ACİL DURDUR • TÜM BOTLAR", fontWeight = FontWeight.Black)
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            OutlinedButton(onClick = onMacroBots, modifier = Modifier.weight(1f)) { Text("DÖVİZ BOTU", fontSize = 10.sp) }
            OutlinedButton(onClick = onMetalsBots, modifier = Modifier.weight(1f)) { Text("MADEN BOTU", fontSize = 10.sp) }
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BotMetric("TARANAN COİN", coinCount.toString(), Modifier.weight(1f))
            BotMetric("AÇIK SANAL", openPositions.toString(), Modifier.weight(1f))
            BotMetric("KAPANAN", closedTrades.toString(), Modifier.weight(1f))
        }
        Spacer(Modifier.height(8.dp))
        BotMetric("SANAL NAKİT", "$${formatCompact(paperCash)}", Modifier.fillMaxWidth())
        Spacer(Modifier.height(8.dp))
        BotMetric("SON TARAMA", if (lastScan > 0) java.text.SimpleDateFormat("dd.MM.yyyy HH:mm:ss", java.util.Locale.getDefault()).format(java.util.Date(lastScan)) else "Henüz tarama yok", Modifier.fillMaxWidth())
        Spacer(Modifier.height(10.dp))
        Text("BOTUN İZLEDİĞİ ADAYLAR", color = Yellow, fontWeight = FontWeight.Bold, fontSize = 12.sp)
        Text(if (watched.isEmpty()) "Henüz uygun aday bulunmadı. Bot ayarlarını onaylayıp botu çalıştır." else watched.joinToString("  •  ") { it.removeSuffix("USDT") }, color = White, fontSize = 12.sp)
        if (error.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Text("Son hata: $error", color = Red, fontSize = 10.sp)
        }
        Spacer(Modifier.height(14.dp))
        Text("OTOMATİK İŞLEM KURALLARI", color = Yellow, fontWeight = FontWeight.Bold, fontSize = 12.sp)
        listOf("Sinyal puanı ve hacim koşulunu geçen coinler arasından seçim", "Coin başına ayarlanan sermaye yüzdesiyle sanal alış", "Alıştan sonra -%2 varsayılan zarar kes", "+%3 kârda takip eden stop; zirveden -%1,5 gerilemede satış", "Her alış ve satış sanal işlem geçmişine kaydedilir", "Gerçek Paribu emirleri bu motorda kapalıdır").forEach { line -> Text("• $line", color = White, fontSize = 11.sp, modifier = Modifier.padding(top = 7.dp)) }
        Spacer(Modifier.height(12.dp))
        Text("Sanal bot, onayladığın ayarlar ve mevcut piyasa verileriyle çalışır. Android pil/arka plan kısıtlamaları kesintisiz çalışmayı etkileyebilir.", color = Yellow, fontSize = 10.sp)
    }
}

@Composable
private fun BotMetric(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(color = Panel, shape = RoundedCornerShape(12.dp), modifier = modifier) {
        Column(Modifier.padding(12.dp)) {
            Text(label, color = Muted, fontSize = 9.sp, fontWeight = FontWeight.Bold)
            Text(value, color = White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun settingsCard(title: String, subtitle: String, detail: String) {
    Surface(color = Panel, shape = RoundedCornerShape(13.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp)) {
            Text(title, color = Yellow, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            Spacer(Modifier.height(5.dp))
            Text(subtitle, color = White, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
            Spacer(Modifier.height(5.dp))
            Text(detail, color = Muted, fontSize = 12.sp)
        }
    }
}

@Composable private fun CoinDetailScreen(symbol: String, coin: Coin?, owned: Position?, onBack: () -> Unit, onBuy: () -> Unit, onSell: () -> Unit) {
    var interval by remember { mutableStateOf("1h") }
    var candles by remember(symbol, interval) { mutableStateOf<List<Candle>>(emptyList()) }
    var chartError by remember(symbol, interval) { mutableStateOf("") }
    var loading by remember(symbol, interval) { mutableStateOf(true) }
    var selectedIndicators by remember(symbol) { mutableStateOf(setOf("EMA 20", "Bollinger")) }
    var showLiveTradeInfo by remember { mutableStateOf(false) }
    LaunchedEffect(symbol, interval) {
        loading = true; chartError = ""
        try { candles = withContext(Dispatchers.IO) { fetchKlines(symbol, interval) } }
        catch (e: Exception) { chartError = "Grafik verisi alınamadı: ${e.message ?: "bağlantı hatası"}" }
        finally { loading = false }
    }
    val last = candles.lastOrNull()
    val sma20 = candles.takeLast(20).map { it.close }.takeIf { it.isNotEmpty() }?.average() ?: 0.0
    val rsi = calculateRsi(candles.map { it.close })
    Column(Modifier.fillMaxSize().background(Black).padding(14.dp).verticalScroll(rememberScrollState())) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(onClick = onBack) { Text("← COİN LİSTESİ", color = Yellow) }
            Text("PİYASA ANALİZİ", color = Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold)
        }
        Text(symbol, color = Yellow, fontSize = 23.sp, fontWeight = FontWeight.Black)
        Text("$${fmt.format(coin?.price ?: last?.close ?: 0.0)}", color = White, fontSize = 25.sp, fontWeight = FontWeight.Bold)
        Text("24s değişim: ${coin?.change?.let { "${if (it >= 0) "+" else ""}${"%.1f".format(it)}%" } ?: "—"}   •   Hacim: $${fmt.format(coin?.volume ?: 0.0)}", color = Muted, fontSize = 10.sp)
        Spacer(Modifier.height(10.dp))
        val intervals = listOf("15m" to "15 dk", "1h" to "1 saat", "4h" to "4 saat", "1d" to "1 gün", "1w" to "1 hafta", "1M" to "1 ay", "3M" to "3 ay", "6M" to "6 ay", "1Y" to "1 yıl")
        intervals.chunked(5).forEach { rowIntervals ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                rowIntervals.forEach { (tf, label) ->
                    val selected = interval == tf
                    Surface(modifier = Modifier.weight(1f).clickable { interval = tf }, color = if (selected) Yellow else Panel, shape = RoundedCornerShape(7.dp)) { Text(label, color = if (selected) Black else White, modifier = Modifier.padding(vertical = 9.dp).fillMaxWidth(), textAlign = androidx.compose.ui.text.style.TextAlign.Center, fontWeight = FontWeight.Bold, fontSize = 9.sp) }
                }
                repeat(5-rowIntervals.size) { Spacer(Modifier.weight(1f)) }
            }
            Spacer(Modifier.height(5.dp))
        }
        Spacer(Modifier.height(8.dp))
        Text("FİYAT GRAFİĞİ • MUM + HACİM", color = White, fontWeight = FontWeight.Bold, fontSize = 12.sp)
        Surface(color = Panel, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth().height(260.dp)) {
            when { loading -> Box(contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Yellow) }; candles.isNotEmpty() -> CandleChart(candles, selectedIndicators); else -> Box(contentAlignment = Alignment.Center) { Text(chartError.ifBlank { "Grafik verisi bulunamadı" }, color = Muted, fontSize = 11.sp) } }
        }
        Text("Grafiği iki parmakla büyütüp küçült; tek parmakla sağa-sola kaydır.", color = Muted, fontSize = 10.sp, modifier = Modifier.padding(top = 4.dp, bottom = 7.dp))
        Text("GRAFİK GÖSTERGELERİ • SEÇİLENLER GRAFİĞE EKLENİR", color = Yellow, fontWeight = FontWeight.Bold, fontSize = 11.sp)
        val indicatorOptions = listOf("MA 9", "MA 20", "MA 50", "MA 200", "SMA 20", "SMA 50", "SMA 200", "EMA 9", "EMA 20", "EMA 50", "EMA 200", "Bollinger", "VWAP")
        Column {
            indicatorOptions.chunked(3).forEach { rowOptions ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    rowOptions.forEach { option ->
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                            Checkbox(checked = option in selectedIndicators, onCheckedChange = { checked ->
                                selectedIndicators = if (checked) selectedIndicators + option else selectedIndicators - option
                            }, colors = CheckboxDefaults.colors(checkedColor = Yellow, uncheckedColor = Muted))
                            Text(option, color = White, fontSize = 10.sp)
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        Text("TEKNİK GÖSTERGELER", color = Yellow, fontWeight = FontWeight.Bold, fontSize = 12.sp)
        val closes = candles.map { it.close }
        fun smaValue(period: Int): Double = closes.takeLast(period).takeIf { it.size == period }?.average() ?: 0.0
        fun emaValue(period: Int): Double {
            if (closes.size < period) return 0.0
            val k = 2.0 / (period + 1.0)
            return closes.drop(1).fold(closes.first()) { acc, value -> value * k + acc * (1.0-k) }
        }
        val ma9=smaValue(9); val ma20=smaValue(20); val ma50=smaValue(50)
        val sma50=smaValue(50); val sma200=smaValue(200)
        val ema200=emaValue(200)
        val macdValue = if(closes.size>=26) emaValue(12)-emaValue(26) else 0.0
        val vwap = if (candles.isNotEmpty()) { val vol=candles.sumOf { it.volume }; if (vol>0) candles.sumOf { ((it.high+it.low+it.close)/3.0)*it.volume }/vol else 0.0 } else 0.0
        val bbSlice=closes.takeLast(20); val bbMid=if(bbSlice.size==20) bbSlice.average() else 0.0
        val bbSd=if(bbSlice.size==20) kotlin.math.sqrt(bbSlice.map{(it-bbMid)*(it-bbMid)}.average()) else 0.0
        val bbUpper=if(bbMid>0) bbMid+2*bbSd else 0.0; val bbLower=if(bbMid>0) bbMid-2*bbSd else 0.0
        val trendValues = listOf(ma9,ma20,ma50,sma200,ema200,vwap).filter { it>0 }
        val trendScore = trendValues.count { (last?.close ?: 0.0)>it }
        val volumeAverage = candles.takeLast(20).map { it.volume }.takeIf { it.isNotEmpty() }?.average() ?: 0.0
        val volumeConfirmed = last != null && volumeAverage > 0 && last.volume > volumeAverage
        val signalScore = ((if(trendValues.isNotEmpty()) trendScore.toDouble()/trendValues.size*40 else 0.0) + (if(rsi in 45.0..65.0) 20 else if(rsi in 30.0..70.0) 12 else 0) + (if(bbMid>0 && last!=null && last.close>bbMid) 15 else 5) + (if((coin?.change ?: 0.0) > 0) 10 else 0) + (if(macdValue>0) 10 else 0) + (if(volumeConfirmed) 5 else 0)).toInt().coerceIn(0,100)
        val recommendation = when { signalScore>=72 && rsi<70 -> "AL SİNYALİ"; signalScore>=48 -> "BEKLE"; else -> "ALMA" }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("MA9" to ma9,"MA20" to ma20,"MA50" to ma50,"SMA20" to sma20,"SMA50" to sma50,"MA/SMA200" to sma200,"EMA200" to ema200,"VWAP" to vwap,"MACD" to macdValue,"Bollinger üst" to bbUpper,"Bollinger orta" to bbMid,"Bollinger alt" to bbLower).chunked(3).forEach { group ->
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { group.forEach { (label,value) -> Metric(label, if(value>0) fmt.format(value) else "Veri yok", if(last!=null && value>0 && last.close>=value) Green else White, Modifier.weight(1f)) }; repeat(3-group.size){ Spacer(Modifier.weight(1f)) } }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                Metric("RSI 14", if(rsi>=0) "${"%.1f".format(rsi)}" else "—", if(rsi in 0.0..30.0) Green else if(rsi>=70.0) Red else White, Modifier.weight(1f))
                Metric("ANALİZ PUANI", "$signalScore/100", if(signalScore>=72) Green else if(signalScore>=48) Yellow else Red, Modifier.weight(1f))
            }
            Surface(color=Panel, shape=RoundedCornerShape(10.dp), modifier=Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    Text("GÖSTERGELERİN ORTAK SONUCU: $recommendation", color=if(recommendation=="AL SİNYALİ") Green else if(recommendation=="BEKLE") Yellow else Red, fontWeight=FontWeight.Black, fontSize=14.sp)
                    Text("Trend uyumu: $trendScore/${trendValues.size} • RSI, MACD, Bollinger, VWAP, hacim ve 24 saatlik değişim birlikte değerlendirildi. Bu puan kâr garantisi veya başarı olasılığı değildir.", color=Muted, fontSize=10.sp)
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text("SON MUM VERİLERİ", color = Yellow, fontWeight = FontWeight.Bold, fontSize = 13.sp)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OhlcValue("AÇILIŞ", last?.open, Modifier.weight(1f), White)
            OhlcValue("YÜKSEK", last?.high, Modifier.weight(1f), Green)
            OhlcValue("DÜŞÜK", last?.low, Modifier.weight(1f), Red)
            OhlcValue("KAPANIŞ", last?.close, Modifier.weight(1f), Yellow)
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onBuy, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = Green, contentColor = Black)) { Text("BU COİNİ SANAL SATIN AL", fontWeight = FontWeight.Bold) }
            Button(onClick = onSell, modifier = Modifier.weight(1f), enabled = owned != null, colors = ButtonDefaults.buttonColors(containerColor = Red, contentColor = Black, disabledContainerColor = Panel)) { Text(if (owned != null) "SANAL SAT" else "POZİSYON YOK", fontWeight = FontWeight.Bold) }
        }
        OutlinedButton(onClick = { showLiveTradeInfo = true }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.outlinedButtonColors(contentColor = Yellow)) { Text("PARİBU'DAN GERÇEK ALIM") }
        if(showLiveTradeInfo) AlertDialog(onDismissRequest={showLiveTradeInfo=false}, title={Text("Paribu gerçek alım")}, text={Text("Gerçek emir göndermeyi güvenli biçimde açmadan önce Paribu'nun güncel emir oluşturma uç noktası, imza biçimi, piyasa emir miktar birimi ve minimum tutarları doğrulanmalı. Bu sürümde gerçek emir gönderimi etkin değil; paran kullanılmaz.")}, confirmButton={TextButton(onClick={showLiveTradeInfo=false}){Text("ANLADIM", color=Yellow)}})
        Text("Gösterge değerleri Binance mum verilerinden hesaplanır; yatırım tavsiyesi değildir.", color = Muted, fontSize = 9.sp, modifier = Modifier.padding(top = 6.dp))
    }
}

@Composable private fun OpportunityScreen(onBack: () -> Unit, onOpenCoin: (String) -> Unit) {
    val periods = listOf("Günlük", "Haftalık", "Aylık", "6 Aylık", "1 Yıllık")
    var period by remember { mutableStateOf("Günlük") }
    var style by remember { mutableStateOf("Tümü") }
    var results by remember { mutableStateOf<List<Opportunity>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var refreshKey by remember { mutableIntStateOf(0) }
    LaunchedEffect(period, refreshKey) {
        loading = true; error = ""
        try { results = withContext(Dispatchers.IO) { fetchOpportunities(period) } }
        catch (e: Exception) { error = "Fırsat taraması yapılamadı: ${e.message ?: "veri alınamadı"}"; results = emptyList() }
        finally { loading = false }
    }
    val filtered = results.filter { item -> when (style) {
        "Kısa vadeli" -> item.risk != "Yüksek" && item.rsi in 35.0..72.0
        "Uzun vadeli" -> item.score >= 45 && item.periodChange > -25.0
        else -> true
    } }
    Column(Modifier.fillMaxSize().background(Black).padding(14.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("← ANA SAYFA", color = Yellow) }
            Text("FIRSAT MERKEZİ", color = Yellow, fontWeight = FontWeight.Black, fontSize = 17.sp)
        }
        Text("Hacmi yüksek 18 Binance USDT paritesi taranır • Otomatik alım yapmaz", color = Muted, fontSize = 10.sp)
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("ZAMAN ARALIĞI", color = White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            OutlinedButton(onClick = { refreshKey++ }, enabled = !loading, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp), colors = ButtonDefaults.outlinedButtonColors(contentColor = Yellow)) { Text(if (loading) "YÜKLENİYOR…" else "↻ GÜNCELLE", fontSize = 10.sp, fontWeight = FontWeight.Bold) }
        }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            periods.chunked(3).forEach { row -> Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEach { p -> Surface(Modifier.weight(1f).clickable { period = p }, color = if (period == p) Yellow else Panel, shape = RoundedCornerShape(8.dp)) {
                    Text(p, color = if (period == p) Black else White, modifier = Modifier.padding(vertical = 10.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                } }
                repeat(3-row.size) { Spacer(Modifier.weight(1f)) }
            } }
        }
        Spacer(Modifier.height(10.dp))
        Text("YATIRIM SÜRESİ", color = White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("Tümü", "Kısa vadeli", "Uzun vadeli").forEach { v ->
                Surface(Modifier.weight(1f).clickable { style = v }, color = if (style == v) Color(0xFF3B3420) else Panel, shape = RoundedCornerShape(8.dp)) {
                    Text(v, color = if (style == v) Yellow else White, modifier = Modifier.padding(vertical = 9.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Text("ARAŞTIRMA SONUÇLARI", color = Yellow, fontWeight = FontWeight.Bold, fontSize = 13.sp)
        Text("Puan; seçilen dönem getirisi, trend, RSI ve işlem hacminden hesaplanır. Garanti getiri veya kesin al sinyali değildir.", color = Muted, fontSize = 9.sp)
        when {
            loading -> Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Yellow); Text("Coinler taranıyor…", color = Muted, modifier = Modifier.padding(top = 58.dp), fontSize = 11.sp) }
            error.isNotBlank() -> Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) { Text(error, color = Red, fontSize = 11.sp) }
            filtered.isEmpty() -> Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) { Text("Bu dönem için yeterli piyasa verisi bulunamadı.", color = Muted, fontSize = 11.sp) }
            else -> LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(7.dp), contentPadding = PaddingValues(vertical = 8.dp)) {
                items(filtered) { item ->
                    Surface(color = Panel, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth().clickable { onOpenCoin(item.coin.symbol) }) {
                        Column(Modifier.padding(11.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(item.coin.symbol, color = White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                    Text("${period} değişimi: ${if (item.periodChange >= 0) "+" else ""}${"%.1f".format(item.periodChange)}%", color = if (item.periodChange >= 0) Green else Red, fontSize = 10.sp)
                                }
                                Column(horizontalAlignment = Alignment.End) {
                                    Text("${item.score}/100", color = Yellow, fontWeight = FontWeight.Black, fontSize = 17.sp)
                                    Text("${item.risk} risk", color = when(item.risk) { "Düşük" -> Green; "Yüksek" -> Red; else -> Yellow }, fontSize = 9.sp)
                                }
                            }
                            Spacer(Modifier.height(5.dp))
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Fiyat: $${fmt.format(item.coin.price)}", color = White, fontSize = 10.sp)
                                Text("RSI: ${if (item.rsi >= 0) "%.1f".format(item.rsi) else "—"}", color = Muted, fontSize = 10.sp)
                                Text("24s: ${"%.1f".format(item.coin.change)}%", color = if (item.coin.change >= 0) Green else Red, fontSize = 10.sp)
                            }
                            Text("Detaylı grafiği açmak için dokun →", color = Yellow, fontSize = 9.sp, modifier = Modifier.padding(top = 5.dp))
                        }
                    }
                }
            }
        }
        Text("Bu ekran yalnızca araştırma desteğidir. Kripto varlıklar yüksek risklidir; yatırım tavsiyesi değildir.", color = Muted, fontSize = 9.sp)
    }
}

private suspend fun fetchOpportunities(period: String): List<Opportunity> = coroutineScope {
    val all = fetchCoins().sortedByDescending { it.volume }.take(18)
    val (periodInterval, periodLimit, momentumScale) = when(period) {
        "Günlük" -> Triple("1d", 2, 5.0)
        "Haftalık" -> Triple("1d", 8, 12.0)
        "Aylık" -> Triple("1M", 31, 25.0)
        "6 Aylık" -> Triple("6M", 180, 60.0)
        else -> Triple("1Y", 365, 100.0)
    }
    all.map { coin -> async(Dispatchers.IO) {
            try {
                val periodCandles = fetchKlines(coin.symbol, periodInterval, periodLimit)
                val dailyCandles = fetchKlines(coin.symbol, "1d", 20)
                if (periodCandles.size < 2) return@async null
                val first = periodCandles.first().close
                val last = periodCandles.last().close
                val change = if (first > 0) (last / first - 1.0) * 100.0 else 0.0
                val rsi = calculateRsi(dailyCandles.map { it.close })
                val closes = dailyCandles.map { it.close }
                val avg = closes.takeLast(20).average()
                val trendPoints = if ((dailyCandles.lastOrNull()?.close ?: last) >= avg) 20 else 5
                val momentumPoints = ((change + momentumScale) / (momentumScale * 2.0) * 35.0).toInt().coerceIn(0, 35)
                val rsiPoints = when { rsi in 45.0..65.0 -> 25; rsi in 35.0..70.0 -> 17; rsi in 0.0..80.0 -> 8; else -> 5 }
                val volumePoints = (kotlin.math.ln(coin.volume.coerceAtLeast(1.0)) / kotlin.math.ln(1_000_000_000.0) * 20.0).toInt().coerceIn(0, 20)
                val score = (momentumPoints + trendPoints + rsiPoints + volumePoints).coerceIn(0, 100)
                val risk = if (kotlin.math.abs(coin.change) >= 10 || rsi >= 75 || rsi in 0.0..25.0) "Yüksek" else if (kotlin.math.abs(coin.change) >= 5 || rsi >= 68 || rsi in 0.0..35.0) "Orta" else "Düşük"
                Opportunity(coin, change, rsi, score, risk)
            } catch (_: Exception) { null }
    } }.awaitAll().filterNotNull().sortedByDescending { it.score }
}

@Composable private fun MacroTile(label: String, value: String, change: Double?, modifier: Modifier = Modifier) {
    Surface(modifier, color = Panel, shape = RoundedCornerShape(10.dp)) {
        Column(Modifier.padding(horizontal = 6.dp, vertical = 5.dp)) {
            Text(label, color = Muted, fontSize = 8.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(value, color = White, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                Spacer(Modifier.width(3.dp))
                if (change == null) {
                    Text("↔", color = Muted, fontSize = 9.sp)
                } else {
                    Text(if (change >= 0) "▲" else "▼", color = if (change >= 0) Green else Red, fontSize = 9.sp)
                    Text("${"%.1f".format(change)}%", color = if (change >= 0) Green else Red, fontSize = 8.sp)
                }
            }
        }
    }
}

private fun formatWhole(value: Double): String = String.format(java.util.Locale.US, "%.1f", value)

private fun formatCompact(value: Double): String {
    val magnitude = kotlin.math.abs(value)
    val sign = if (value < 0) "-" else ""
    return when {
        magnitude >= 1_000_000_000 -> "$sign${"%.1f".format(magnitude / 1_000_000_000)} Mr"
        magnitude >= 1_000_000 -> "$sign${"%.1f".format(magnitude / 1_000_000)} Mn"
        magnitude >= 1_000 -> "$sign${"%.1f".format(magnitude / 1_000)} B"
        else -> fmt.format(value)
    }
}

internal fun fetchMacroData(): MacroData {
    var usdTry: Double? = null; var eurTry: Double? = null
    var usdChange: Double? = null; var eurChange: Double? = null
    var goldGram: Double? = null; var goldChange: Double? = null
    var silverGram: Double? = null; var silverChange: Double? = null
    var copperKg: Double? = null; var copperChange: Double? = null
    var bistVolume: Double? = null; var bistChange: Double? = null
    var usdBid: Double? = null; var usdAsk: Double? = null
    var eurBid: Double? = null; var eurAsk: Double? = null
    var goldBid: Double? = null; var goldAsk: Double? = null
    var silverBid: Double? = null; var silverAsk: Double? = null
    var copperBid: Double? = null; var copperAsk: Double? = null

    // Primary source: TurkishLiraRates. One response contains free-market FX,
    // gold and silver buy/sell prices. Do not let one failed request blank all cards.
    try {
        val conn = (URL("https://turkishlirarates.com/data/v1/rates.json").openConnection() as java.net.HttpURLConnection).apply {
            connectTimeout = 12000; readTimeout = 12000
            setRequestProperty("User-Agent", "KriptoTradePro/2.9.33 Android")
            setRequestProperty("Accept", "application/json")
        }
        val root = try { org.json.JSONObject(conn.inputStream.bufferedReader().use { it.readText() }) } finally { conn.disconnect() }
        val market = root.optJSONObject("market")
        val currencies = market?.optJSONArray("currencies")
        val metals = market?.optJSONArray("gold_silver")
        fun rowsFind(rows: org.json.JSONArray?, code: String): org.json.JSONObject? {
            if (rows == null) return null
            for (i in 0 until rows.length()) {
                val item = rows.optJSONObject(i) ?: continue
                if (item.optString("code").equals(code, true)) return item
            }
            return null
        }
        fun num(item: org.json.JSONObject?, vararg keys: String): Double? {
            if (item == null) return null
            for (key in keys) {
                val v = item.opt(key)
                val n = when (v) {
                    is Number -> v.toDouble()
                    is String -> v.replace(".", "").replace(',', '.').toDoubleOrNull() ?: v.toDoubleOrNull()
                    else -> null
                }
                if (n != null && n > 0.0 && n.isFinite()) return n
            }
            return null
        }
        fun change(item: org.json.JSONObject?): Double? {
            if (item == null) return null
            for (key in arrayOf("change_24h", "change", "percent_change")) {
                val raw = item.opt(key)
                val value = when (raw) {
                    is Number -> raw.toDouble()
                    is String -> raw.replace("%", "").replace(',', '.').toDoubleOrNull()
                    else -> null
                }
                if (value != null && value.isFinite()) return value
            }
            return null
        }
        val usd = rowsFind(currencies, "USD")
        val eur = rowsFind(currencies, "EUR")
        usdBid = num(usd, "buy", "forex_buy", "buying"); usdAsk = num(usd, "sell", "forex_sell", "selling")
        eurBid = num(eur, "buy", "forex_buy", "buying"); eurAsk = num(eur, "sell", "forex_sell", "selling")
        usdTry = listOfNotNull(usdBid, usdAsk).takeIf { it.isNotEmpty() }?.average() ?: num(usd, "rate", "price")
        eurTry = listOfNotNull(eurBid, eurAsk).takeIf { it.isNotEmpty() }?.average() ?: num(eur, "rate", "price")
        usdChange = change(usd); eurChange = change(eur)
        val gold = rowsFind(metals, "XAU_GRAM") ?: rowsFind(metals, "GRAM_ALTIN")
        val silver = rowsFind(metals, "XAG_GRAM") ?: rowsFind(metals, "GRAM_GUMUS")
        goldBid = num(gold, "buy"); goldAsk = num(gold, "sell")
        silverBid = num(silver, "buy"); silverAsk = num(silver, "sell")
        goldGram = listOfNotNull(goldBid, goldAsk).takeIf { it.isNotEmpty() }?.average() ?: num(gold, "price")
        silverGram = listOfNotNull(silverBid, silverAsk).takeIf { it.isNotEmpty() }?.average() ?: num(silver, "price")
        goldChange = change(gold); silverChange = change(silver)
    } catch (_: Exception) {
        // Secondary source fallback is independent from the primary source.
        try {
            val feed = URL("https://finans.truncgil.com/v4/today.json").openConnection().apply {
                connectTimeout = 10000; readTimeout = 10000
            }.getInputStream().bufferedReader().use { it.readText() }
            val json = org.json.JSONObject(feed)
            fun findRate(vararg names: String): org.json.JSONObject? {
                for (name in names) json.optJSONObject(name)?.let { return it }
                return null
            }
            fun rate(item: org.json.JSONObject?, vararg keys: String): Double? {
                if (item == null) return null
                for (key in keys) {
                    val raw = item.opt(key)
                    val value = when (raw) {
                        is Number -> raw.toDouble()
                        is String -> raw.replace(".", "").replace(',', '.').toDoubleOrNull() ?: raw.toDoubleOrNull()
                        else -> null
                    }
                    if (value != null && value > 0 && value.isFinite()) return value
                }
                return null
            }
            val usd = findRate("USD", "US DOLLAR"); val eur = findRate("EUR", "EURO")
            usdBid = rate(usd, "Buying", "buying", "Alış", "Alis", "ForexBuying")
            usdAsk = rate(usd, "Selling", "selling", "Satış", "Satis", "ForexSelling")
            eurBid = rate(eur, "Buying", "buying", "Alış", "Alis", "ForexBuying")
            eurAsk = rate(eur, "Selling", "selling", "Satış", "Satis", "ForexSelling")
            usdTry = listOfNotNull(usdBid, usdAsk).takeIf { it.isNotEmpty() }?.average()
            eurTry = listOfNotNull(eurBid, eurAsk).takeIf { it.isNotEmpty() }?.average()
            val gold = findRate("gram-altin", "GRAM ALTIN", "GRA")
            val silver = findRate("gumus", "GUMUS", "SILVER")
            goldBid = rate(gold, "Buying", "buying", "Alış", "Alis"); goldAsk = rate(gold, "Selling", "selling", "Satış", "Satis")
            silverBid = rate(silver, "Buying", "buying", "Alış", "Alis"); silverAsk = rate(silver, "Selling", "selling", "Satış", "Satis")
            goldGram = listOfNotNull(goldBid, goldAsk).takeIf { it.isNotEmpty() }?.average()
            silverGram = listOfNotNull(silverBid, silverAsk).takeIf { it.isNotEmpty() }?.average()
        } catch (_: Exception) {}
    }

    // If a field is still missing, independently try the previous quote source.
    if (usdTry == null) runCatching { usdTry = yahooQuote("USDTRY=X").first }
    if (eurTry == null) runCatching { eurTry = yahooQuote("EURTRY=X").first }
    if (usdChange == null) runCatching { usdChange = yahooQuote("USDTRY=X").second }
    if (eurChange == null) runCatching { eurChange = yahooQuote("EURTRY=X").second }
    if (usdBid == null || usdAsk == null) runCatching { val p = yahooBidAsk("USDTRY=X"); usdBid = usdBid ?: p.first; usdAsk = usdAsk ?: p.second }
    if (eurBid == null || eurAsk == null) runCatching { val p = yahooBidAsk("EURTRY=X"); eurBid = eurBid ?: p.first; eurAsk = eurAsk ?: p.second }

    val usdRate = usdTry
    if (goldGram == null) runCatching {
        val q = yahooQuoteAny("GC=F", "XAUUSD=X")
        if (usdRate != null && q.first != null) goldGram = q.first!! * usdRate / 31.1034768
        goldChange = goldChange ?: q.second
    }
    if (silverGram == null) runCatching {
        val q = yahooQuoteAny("SI=F", "XAGUSD=X")
        if (usdRate != null && q.first != null) silverGram = q.first!! * usdRate / 31.1034768
        silverChange = silverChange ?: q.second
    }
    runCatching {
        val q = yahooQuoteAny("HG=F")
        if (usdRate != null && q.first != null) copperKg = q.first!! * usdRate / 0.45359237
        copperChange = q.second
        val ba = yahooBidAsk("HG=F")
        if (usdRate != null) { copperBid = ba.first?.times(usdRate)?.div(0.45359237); copperAsk = ba.second?.times(usdRate)?.div(0.45359237) }
    }
    if (goldBid == null || goldAsk == null) runCatching {
        val ba = yahooBidAsk("GC=F")
        if (usdRate != null) { goldBid = goldBid ?: ba.first?.times(usdRate)?.div(31.1034768); goldAsk = goldAsk ?: ba.second?.times(usdRate)?.div(31.1034768) }
    }
    if (silverBid == null || silverAsk == null) runCatching {
        val ba = yahooBidAsk("SI=F")
        if (usdRate != null) { silverBid = silverBid ?: ba.first?.times(usdRate)?.div(31.1034768); silverAsk = silverAsk ?: ba.second?.times(usdRate)?.div(31.1034768) }
    }
    runCatching {
        val candidates = listOf("%5EXU100", "XU100.IS").mapNotNull { sym -> runCatching { yahooQuote(sym) }.getOrNull() }
        val bist = candidates.firstOrNull { (it.third ?: 0.0) > 0.0 } ?: candidates.firstOrNull()
        if (bist != null) { bistChange = bist.second; bistVolume = bist.third }
    }
    return MacroData(usdTry, usdChange, eurTry, eurChange, goldGram, goldChange, silverGram, silverChange, copperKg, copperChange, bistVolume, bistChange,
        usdBid, usdAsk, eurBid, eurAsk, goldBid, goldAsk, silverBid, silverAsk, copperBid, copperAsk)
}

// Yahoo quote endpoint supplies actual bid/ask where the instrument feed supports it.
// If the provider omits either side, the UI shows an em dash rather than inventing a spread.
private fun yahooBidAsk(symbol: String): Pair<Double?, Double?> {
    val url = URL("https://query1.finance.yahoo.com/v7/finance/quote?symbols=$symbol")
    val conn = (url.openConnection() as java.net.HttpURLConnection).apply {
        connectTimeout = 8000; readTimeout = 8000; setRequestProperty("User-Agent", "Mozilla/5.0")
    }
    return try {
        val root = org.json.JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
        val result = root.getJSONObject("quoteResponse").getJSONArray("result")
        if (result.length() == 0) null to null else {
            val item = result.getJSONObject(0)
            item.optDouble("bid").takeIf { it > 0 } to item.optDouble("ask").takeIf { it > 0 }
        }
    } finally { conn.disconnect() }
}

internal fun yahooQuote(symbol: String): Triple<Double?, Double?, Double?> {
    // Yahoo's chart service may intermittently fail on one edge host. Retry query1/query2,
    // and use the latest valid candle close when regularMarketPrice is absent.
    var lastError: Exception? = null
    for (host in listOf("query1.finance.yahoo.com", "query2.finance.yahoo.com")) {
        var conn: java.net.HttpURLConnection? = null
        try {
            val encodedSymbol = java.net.URLEncoder.encode(symbol, "UTF-8")
            val url = URL("https://$host/v8/finance/chart/$encodedSymbol?range=10d&interval=1d")
            conn = (url.openConnection() as java.net.HttpURLConnection).apply {
                connectTimeout = 10000
                readTimeout = 10000
                setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/120.0 Mobile Safari/537.36")
                setRequestProperty("Accept", "application/json,text/plain,*/*")
                setRequestProperty("Accept-Language", "en-US,en;q=0.9")
            }
            val root = org.json.JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
            val result = root.getJSONObject("chart").getJSONArray("result").getJSONObject(0)
            val meta = result.getJSONObject("meta")
            val quote = result.getJSONObject("indicators").getJSONArray("quote").optJSONObject(0)
            val closes = quote?.optJSONArray("close")
            val lastClose = closes?.let { values ->
                (values.length() - 1 downTo 0).firstNotNullOfOrNull { index ->
                    if (values.isNull(index)) null else values.optDouble(index).takeIf { it > 0.0 }
                }
            }
            val price = meta.optDouble("regularMarketPrice").takeIf { it > 0 } ?: lastClose
            val previous = meta.optDouble("chartPreviousClose").takeIf { it > 0 }
                ?: meta.optDouble("previousClose").takeIf { it > 0 }
            val change = if (price != null && previous != null) (price / previous - 1.0) * 100.0 else null
            val volumes = quote?.optJSONArray("volume")
            // Son mum seans dışındayken 0/null olabilir. En son pozitif günlük hacmi geriye doğru bul.
            val historicalVolume = volumes?.let { values ->
                (values.length() - 1 downTo 0).firstNotNullOfOrNull { index ->
                    if (values.isNull(index)) null else values.optDouble(index).takeIf { it > 0.0 }
                }
            }
            val metaVolume = meta.optDouble("regularMarketVolume").takeIf { it > 0.0 }
            return Triple(price, change, historicalVolume ?: metaVolume)
        } catch (e: Exception) {
            lastError = e
        } finally {
            conn?.disconnect()
        }
    }
    throw lastError ?: IllegalStateException("Yahoo Finance verisi alınamadı: $symbol")
}

private fun yahooQuoteAny(vararg symbols: String): Triple<Double?, Double?, Double?> {
    var lastError: Exception? = null
    for (symbol in symbols) {
        try {
            val quote = yahooQuote(symbol)
            if (quote.first != null) return quote
        } catch (e: Exception) {
            lastError = e
        }
    }
    throw lastError ?: IllegalStateException("Kıymetli maden fiyatı alınamadı")
}

@Composable private fun OhlcValue(label: String, value: Double?, modifier: Modifier, valueColor: Color) {
    Surface(modifier = modifier, color = Panel, shape = RoundedCornerShape(8.dp)) {
        Column(Modifier.padding(horizontal = 7.dp, vertical = 10.dp)) {
            Text(label, color = Muted, fontSize = 9.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            Text(value?.let { fmt.format(it) } ?: "—", color = valueColor, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
        }
    }
}

@Composable private fun CandleChart(data: List<Candle>, indicators: Set<String>) {
    var zoom by remember { mutableFloatStateOf(1f) }
    var panFraction by remember { mutableFloatStateOf(0f) }
    Canvas(Modifier.fillMaxSize().padding(8.dp).pointerInput(Unit) {
        detectTransformGestures { _, pan, zoomChange, _ ->
            val nextZoom = (zoom * zoomChange).coerceIn(1f, 6f)
            zoom = nextZoom
            if (nextZoom <= 1.001f) panFraction = 0f
            else panFraction = (panFraction - pan.x / (size.width.coerceAtLeast(1).toFloat() * 2f)).coerceIn(0f, 1f)
        }
    }) {
        if (data.isEmpty()) return@Canvas
        val count = (data.size / zoom).toInt().coerceIn(min(12, data.size), data.size)
        val maxStart = (data.size - count).coerceAtLeast(0)
        val start = (panFraction * maxStart).toInt().coerceIn(0, maxStart)
        val visible = data.subList(start, start + count)
        val axisWidth = 66f
        val plotWidth = (size.width - axisWidth).coerceAtLeast(1f)
        val topBottom = size.height * 0.72f
        val minP = visible.minOf { it.low }; val maxP = visible.maxOf { it.high }
        val range = (maxP - minP).takeIf { it > 0 } ?: maxP.coerceAtLeast(1.0) * 0.001
        val maxV = visible.maxOf { it.volume }.takeIf { it > 0 } ?: 1.0
        val step = plotWidth / visible.size
        val bodyW = max(2f, step * 0.58f)
        fun y(price: Double) = topBottom - ((price - minP) / range).toFloat() * (topBottom - 12f)

        // Sayısal fiyat ekseni ve yatay kılavuz çizgileri
        val labelPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.LTGRAY
            textSize = 25f
            textAlign = android.graphics.Paint.Align.RIGHT
        }
        for (i in 0..4) {
            val fraction = i / 4f
            val py = 8f + fraction * (topBottom - 8f)
            val price = maxP - fraction * range
            drawLine(Color(0xFF383838), Offset(0f, py), Offset(plotWidth, py), strokeWidth = 0.7f)
            drawContext.canvas.nativeCanvas.drawText(fmt.format(price), size.width - 2f, py + 8f, labelPaint)
        }
        for (i in visible.indices) {
            val c = visible[i]; val x = step * i + step / 2f
            val color = if (c.close >= c.open) Green else Red
            drawLine(color, Offset(x, y(c.high)), Offset(x, y(c.low)), strokeWidth = 1.5f)
            val y1 = y(max(c.open, c.close)); val y2 = y(min(c.open, c.close))
            drawRect(color, Offset(x - bodyW / 2f, y1), androidx.compose.ui.geometry.Size(bodyW, max(2f, y2 - y1)))
            val vh = (c.volume / maxV).toFloat() * (size.height - topBottom - 5f)
            drawRect(color.copy(alpha = 0.45f), Offset(x - bodyW / 2f, size.height - vh), androidx.compose.ui.geometry.Size(bodyW, vh))
        }
        fun ema(period: Int): List<Double> {
            val k = 2.0 / (period + 1.0); val out = mutableListOf<Double>()
            visible.forEachIndexed { i, candle -> out.add(if (i == 0) candle.close else candle.close * k + out.last() * (1.0 - k)) }
            return out
        }
        fun drawLineSeries(values: List<Double>, stroke: Color) {
            for (i in 1 until values.size) {
                val x1 = step * (i - 1) + step / 2f; val x2 = step * i + step / 2f
                drawLine(stroke, Offset(x1, y(values[i - 1])), Offset(x2, y(values[i])), strokeWidth = 1.8f)
            }
        }
        if ("EMA 9" in indicators) drawLineSeries(ema(9), Color(0xFF42A5F5))
        if ("EMA 20" in indicators) drawLineSeries(ema(20), Yellow)
        if ("EMA 50" in indicators) drawLineSeries(ema(50), Color(0xFFAB7CFF))
        fun sma(period: Int): List<Double> = visible.indices.map { i -> visible.subList(max(0, i - period + 1), i + 1).map { it.close }.average() }
        if ("MA 9" in indicators) drawLineSeries(sma(9), Color(0xFF4FC3F7))
        if ("MA 20" in indicators) drawLineSeries(sma(20), Color(0xFFFFEE58))
        if ("MA 50" in indicators) drawLineSeries(sma(50), Color(0xFFBA68C8))
        if ("MA 200" in indicators) drawLineSeries(sma(200), Color(0xFFEF9A9A))
        if ("EMA 200" in indicators) drawLineSeries(ema(200), Color(0xFFFF8A65))
        if ("SMA 20" in indicators) drawLineSeries(sma(20), Color(0xFF80CBC4))
        if ("SMA 50" in indicators) drawLineSeries(sma(50), Color(0xFFFFD180))
        if ("SMA 200" in indicators) drawLineSeries(sma(200), Color(0xFFEF9A9A))
        if ("VWAP" in indicators) {
            var pv = 0.0; var vol = 0.0; val vals = mutableListOf<Double>()
            visible.forEach { c -> val typical = (c.high + c.low + c.close) / 3.0; pv += typical * c.volume; vol += c.volume; vals.add(if (vol > 0) pv / vol else typical) }
            drawLineSeries(vals, Color(0xFF00BCD4))
        }
        if ("Bollinger" in indicators && visible.size >= 20) {
            val upper = mutableListOf<Double>(); val lower = mutableListOf<Double>()
            visible.indices.forEach { i ->
                val slice = visible.subList(max(0, i - 19), i + 1).map { it.close }
                val avg = slice.average(); val sd = kotlin.math.sqrt(slice.map { (it - avg) * (it - avg) }.average())
                upper.add(avg + 2 * sd); lower.add(avg - 2 * sd)
            }
            drawLineSeries(upper, Color(0xFFCE93D8)); drawLineSeries(lower, Color(0xFFCE93D8))
        }
    }
}

private fun calculateRsi(closes: List<Double>): Double {
    if (closes.size < 15) return -1.0
    val changes = closes.zipWithNext { a, b -> b - a }.takeLast(14)
    val gain = changes.filter { it > 0 }.sum() / 14.0
    val loss = -changes.filter { it < 0 }.sum() / 14.0
    if (loss == 0.0) return 100.0
    val rs = gain / loss
    return 100.0 - (100.0 / (1.0 + rs))
}

private fun fetchKlines(symbol: String, interval: String, limit: Int = 100): List<Candle> {
    val (apiInterval, apiLimit) = when(interval) {
        "1M" -> "1d" to 30
        "3M" -> "1d" to 90
        "6M" -> "1d" to 180
        "1Y" -> "1d" to 365
        else -> interval to limit
    }
    val url = URL("https://data-api.binance.vision/api/v3/klines?symbol=$symbol&interval=$apiInterval&limit=$apiLimit")
    val conn = (url.openConnection() as java.net.HttpURLConnection).apply { connectTimeout = 12000; readTimeout = 12000; requestMethod = "GET" }
    val text = conn.inputStream.bufferedReader().use { it.readText() }; conn.disconnect()
    val arr = JSONArray(text); val out = mutableListOf<Candle>()
    for (i in 0 until arr.length()) { val row = arr.getJSONArray(i); out.add(Candle(row.getString(1).toDouble(), row.getString(2).toDouble(), row.getString(3).toDouble(), row.getString(4).toDouble(), row.getString(5).toDouble())) }
    return out
}

private data class MultiPeriodChange(val weekly: Double?, val monthly: Double?, val fetchedAt: Long)
private val multiPeriodCache = java.util.concurrent.ConcurrentHashMap<String, MultiPeriodChange>()

private fun fetchMultiPeriodChange(symbol: String): MultiPeriodChange {
    val now = System.currentTimeMillis()
    multiPeriodCache[symbol]?.takeIf { now - it.fetchedAt < 5 * 60 * 1000L }?.let { return it }
    return try {
        val url = URL("https://data-api.binance.vision/api/v3/klines?symbol=$symbol&interval=1d&limit=31")
        val conn = (url.openConnection() as java.net.HttpURLConnection).apply { connectTimeout = 7000; readTimeout = 7000; requestMethod = "GET" }
        val arr = JSONArray(conn.inputStream.bufferedReader().use { it.readText() }); conn.disconnect()
        val closes = (0 until arr.length()).mapNotNull { i -> arr.optJSONArray(i)?.optString(4)?.toDoubleOrNull() }
        val current = closes.lastOrNull()
        val weekly = if (closes.size >= 8 && current != null) (current / closes[closes.size - 8] - 1.0) * 100.0 else null
        val monthly = if (closes.size >= 31 && current != null) (current / closes.first() - 1.0) * 100.0 else null
        MultiPeriodChange(weekly, monthly, now).also { multiPeriodCache[symbol] = it }
    } catch (_: Exception) {
        MultiPeriodChange(null, null, now).also { multiPeriodCache[symbol] = it }
    }
}

internal fun fetchCoins(): List<Coin> {
    val url = URL("https://data-api.binance.vision/api/v3/ticker/24hr")
    val conn = (url.openConnection() as java.net.HttpURLConnection).apply { connectTimeout = 12000; readTimeout = 12000; requestMethod = "GET" }
    val text = conn.inputStream.bufferedReader().use { it.readText() }; conn.disconnect()
    val arr = JSONArray(text); val raw = mutableListOf<Coin>()
    for (i in 0 until arr.length()) {
        val o = arr.getJSONObject(i); val symbol = o.optString("symbol")
        if (!symbol.endsWith("USDT") || symbol.contains("UPUSDT") || symbol.contains("DOWNUSDT") || symbol.contains("BULLUSDT") || symbol.contains("BEARUSDT")) continue
        val price = o.optString("lastPrice").toDoubleOrNull() ?: continue
        val change = o.optString("priceChangePercent").toDoubleOrNull() ?: 0.0
        val volume = o.optString("quoteVolume").toDoubleOrNull() ?: 0.0
        if (price <= 0) continue
        val momentum = ((change + 5.0) / 15.0 * 45.0).toInt().coerceIn(0, 45)
        val liquidity = (min(1.0, volume / 20_000_000.0) * 30.0).toInt()
        val stability = if (kotlin.math.abs(change) < 12) 10 else 3
        raw.add(Coin(symbol, price, change, volume, (momentum + liquidity + stability).coerceIn(0, 85)))
    }
    // Weekly/monthly candles are refreshed at most every five minutes to avoid excessive API traffic.
    val periodCandidates = raw.asSequence().filter { it.volume > 0 }.sortedByDescending { it.volume }.take(30).toList()
    val periods = periodCandidates.associate { it.symbol to fetchMultiPeriodChange(it.symbol) }
    return raw.map { coin ->
        val period = periods[coin.symbol] ?: multiPeriodCache[coin.symbol]
        val weekly = period?.weekly
        val monthly = period?.monthly
        val trendBonus = if (weekly != null && monthly != null) {
            (if (weekly > 0) 5 else -5) + (if (monthly > 0) 5 else -5)
        } else 0
        coin.copy(score = (coin.score + trendBonus).coerceIn(0, 100), weeklyChange = weekly, monthlyChange = monthly)
    }.sortedByDescending { it.score }
}


@Composable
private fun TtpsScreen(
    coins: List<Coin>,
    macro: MacroData,
    totalCapital: Double,
    prefs: android.content.SharedPreferences,
    onBack: () -> Unit
) {
    // Baseline is 50/25/25; the rotation engine may move capital within explicit risk bands.
    var cryptoPct by remember { mutableDoubleStateOf(prefs.getFloat("ttps_crypto_pct", 50f).toDouble()) }
    var fxPct by remember { mutableDoubleStateOf(prefs.getFloat("ttps_fx_pct", 25f).toDouble()) }
    var metalsPct by remember { mutableDoubleStateOf(prefs.getFloat("ttps_metals_pct", 25f).toDouble()) }
    val cryptoChange = coins.filter { it.volume > 0 }.sortedByDescending { it.volume }.take(20).map { it.change }.average().takeIf { it.isFinite() }
    val fxChange = listOfNotNull(macro.usdChange, macro.eurChange).average().takeIf { it.isFinite() }
    val metalChange = listOfNotNull(macro.goldChange, macro.silverChange, macro.copperChange).average().takeIf { it.isFinite() }
    val markets = listOf(Triple("COIN", cryptoChange, cryptoPct), Triple("DÖVİZ", fxChange, fxPct), Triple("KIYMETLİ MADEN", metalChange, metalsPct))
    val best = markets.filter { it.second != null }.maxByOrNull { it.second!! }
    val worst = markets.filter { it.second != null }.minByOrNull { it.second!! }
    val routes = listOf("COIN → DÖVİZ", "COIN → MADEN", "DÖVİZ → COIN", "DÖVİZ → MADEN", "MADEN → COIN", "MADEN → DÖVİZ")
    Column(Modifier.fillMaxSize().background(Black).verticalScroll(rememberScrollState()).padding(16.dp)) {
        TextButton(onClick = onBack) { Text("← ANA SAYFA", color = Yellow) }
        Text("TTPS", color = Yellow, fontWeight = FontWeight.Black, fontSize = 30.sp)
        Text("TOLCAY TETİKEL PİRAMİT SİSTEMİ", color = White, fontWeight = FontWeight.Bold, fontSize = 12.sp)
        Text("ÜÇGEN FIRSAT • COIN ↔ DÖVİZ ↔ KIYMETLİ MADEN", color = Muted, fontSize = 10.sp)
        var ttpsRunning by remember { mutableStateOf(prefs.getBoolean("ttps_active", false)) }
        var ttpsStatus by remember { mutableStateOf(prefs.getString("ttps_status", "Henüz tarama yapılmadı") ?: "Henüz tarama yapılmadı") }
        var ttpsLastScan by remember { mutableLongStateOf(prefs.getLong("ttps_last_scan", 0L)) }
        val ttpsContext = androidx.compose.ui.platform.LocalContext.current
        LaunchedEffect(Unit) {
            while (true) {
                ttpsRunning = prefs.getBoolean("ttps_active", false)
                ttpsStatus = prefs.getString("ttps_status", "Henüz tarama yapılmadı") ?: "Henüz tarama yapılmadı"
                ttpsLastScan = prefs.getLong("ttps_last_scan", 0L)
                cryptoPct = prefs.getFloat("ttps_crypto_pct", 50f).toDouble()
                fxPct = prefs.getFloat("ttps_fx_pct", 25f).toDouble()
                metalsPct = prefs.getFloat("ttps_metals_pct", 25f).toDouble()
                delay(3000)
            }
        }
        Spacer(Modifier.height(12.dp))
        Button(onClick = {
            prefs.edit().putBoolean("ttps_active", true).apply()
            ttpsRunning = true
            val intent = Intent(ttpsContext, TtpsMonitorService::class.java).apply { action = TtpsMonitorService.ACTION_START }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) ttpsContext.startForegroundService(intent) else ttpsContext.startService(intent)
        }, modifier = Modifier.fillMaxWidth().height(76.dp), colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF174A35), contentColor = White), shape = RoundedCornerShape(14.dp)) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) { Text("TTPS'Yİ ÇALIŞTIR", fontSize = 18.sp, fontWeight = FontWeight.Black); Text("Arka planda sürekli tarama", fontSize = 12.sp) }
        }
        Spacer(Modifier.height(7.dp))
        Button(onClick = {
            prefs.edit().putBoolean("ttps_active", false).apply()
            ttpsRunning = false
            ttpsContext.startService(Intent(ttpsContext, TtpsMonitorService::class.java).apply { action = TtpsMonitorService.ACTION_STOP })
        }, modifier = Modifier.fillMaxWidth().height(76.dp), colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF6B2929), contentColor = White), shape = RoundedCornerShape(14.dp)) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) { Text("TTPS'Yİ DURDUR", fontSize = 18.sp, fontWeight = FontWeight.Black); Text("Durdurulana kadar çalışma", fontSize = 12.sp) }
        }
        Surface(color = Panel, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
            Column(Modifier.padding(10.dp)) {
                Text(if (ttpsRunning) "ÇALIŞMA DURUMU: AKTİF" else "ÇALIŞMA DURUMU: DURDU", color = if (ttpsRunning) Green else Red, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                Text("Son tarama: ${if (ttpsLastScan > 0) java.text.SimpleDateFormat("dd.MM.yyyy HH:mm", java.util.Locale("tr", "TR")).format(java.util.Date(ttpsLastScan)) else "—"}", color = Muted, fontSize = 10.sp)
                Text(ttpsStatus, color = White, fontSize = 10.sp)
            }
        }
        Spacer(Modifier.height(14.dp))
        Surface(color = Panel, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp)) {
                Text("TOPLAM SANAL SERMAYE", color = Muted, fontSize = 10.sp)
                Text("$${"%,.1f".format(java.util.Locale.US, totalCapital)}", color = White, fontSize = 27.sp, fontWeight = FontWeight.Black)
                Text("Başlangıç hedefi: %50 Coin • %25 Döviz • %25 Maden. Sermaye, rotasyon kurallarıyla bu dağılımdan kontrollü sapabilir.", color = Yellow, fontSize = 10.sp)
            }
        }
        Spacer(Modifier.height(12.dp))
        Text("ÜÇ PİYASANIN ANLIK DURUMU", color = Yellow, fontWeight = FontWeight.Bold, fontSize = 13.sp)
        markets.forEach { (name, change, pct) ->
            val allocated = totalCapital * pct / 100.0
            Surface(color = Color(0xFF151515), shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(name, color = White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        Text("Sanal pay: %${"%.1f".format(pct)} • $${"%,.1f".format(java.util.Locale.US, allocated)}", color = Muted, fontSize = 10.sp)
                    }
                    Text(if (change == null) "Veri bekleniyor" else "${if (change >= 0) "+" else ""}${"%.1f".format(java.util.Locale.US, change)}%", color = if ((change ?: 0.0) >= 0) Green else Red, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Surface(color = Color(0xFF211B0D), shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp)) {
                Text("PİYASALAR ARASI FIRSAT GÖSTERGESİ", color = Yellow, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                if (best != null && worst != null) {
                    Text("Günlük değişimde önde: ${best.first}", color = Green, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    Text("Günlük değişimde geride: ${worst.first}", color = Red, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    Text("Bu sıralama tek başına işlem sinyali değildir; trend, dönüş teyidi, risk ve masraflar da puanlanır.", color = White, fontSize = 10.sp)
                } else Text("Piyasa verileri geldikçe karşılaştırma gösterilecek.", color = Muted, fontSize = 11.sp)
            }
        }
        Spacer(Modifier.height(12.dp))
        Text("SERMAYE ROTASYON PLANI", color = Yellow, fontWeight = FontWeight.Bold, fontSize = 14.sp)
        Text("Hedef: Kârı güçlü piyasadan uygun koşulda çıkıp, riskine göre daha iyi fırsat sunan piyasaya kontrollü geçmek.", color = White, fontSize = 11.sp)
        Surface(color = Panel, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
            Column(Modifier.padding(13.dp)) {
                Text("1 • HEDEF DAĞILIM VE SINIRLAR", color = Yellow, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                Text("Başlangıç: Coin %50 • Döviz %25 • Maden %25", color = White, fontSize = 11.sp, modifier = Modifier.padding(top = 6.dp))
                Text("İzin verilen bantlar: Coin %20–60 • Döviz %10–40 • Maden %10–40", color = White, fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp))
                Text("Her rotasyonda toplam sermayenin en fazla %10'u aktarılır. Tek piyasaya yığılma engellenir.", color = Muted, fontSize = 10.sp, modifier = Modifier.padding(top = 4.dp))
            }
        }
        Surface(color = Panel, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
            Column(Modifier.padding(13.dp)) {
                Text("2 • FIRSAT PUANI (0–100)", color = Yellow, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                Text("Bu sürümde fırsat puanı, her piyasanın günlük değişiminden türetilen şeffaf momentum göstergesidir. RSI, spread ve tüm maliyetlerin ortak, doğrulanmış puanlaması henüz uygulanmadı.", color = White, fontSize = 11.sp, lineHeight = 17.sp, modifier = Modifier.padding(top = 6.dp))
                Text("Rotasyon için aday piyasanın mevcut piyasayı en az 15 momentum puanı geçmesi gerekir.", color = Muted, fontSize = 10.sp, modifier = Modifier.padding(top = 6.dp))
            }
        }
        Surface(color = Panel, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
            Column(Modifier.padding(13.dp)) {
                Text("3 • GİRİŞ / ÇIKIŞ KURALLARI", color = Yellow, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                Text("• En fazla %10 sanal pay aktarılır.\n• Rotasyonlar arasında en az 60 dakika beklenir.\n• Günde en fazla 2 rotasyon yapılır.\n• Bu sürümde gerçek varlık alım/satımı değil, yalnızca sanal pay defteri güncellenir.", color = White, fontSize = 11.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 6.dp))
            }
        }
        Surface(color = Panel, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
            Column(Modifier.padding(13.dp)) {
                Text("4 • ALTI ROTASYON YÖNÜ", color = Yellow, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                routes.forEach { route ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("↔", color = Yellow, fontSize = 15.sp)
                        Text(route, color = White, fontWeight = FontWeight.SemiBold, fontSize = 11.sp, modifier = Modifier.padding(start = 8.dp))
                        Spacer(Modifier.weight(1f))
                        Text("Kural tanımlı", color = Green, fontSize = 9.sp)
                    }
                    if (route != routes.last()) HorizontalDivider(color = Color.DarkGray)
                }
            }
        }
        Surface(color = Color(0xFF211B0D), shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth().padding(top = 10.dp)) {
            Column(Modifier.padding(13.dp)) {
                Text("5 • TEST VE GÜVENLİK", color = Yellow, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                Text("Her sanal rotasyon; kaynak piyasa, hedef piyasa, sanal pay yüzdesi, tutar, zaman ve gerekçeyle işlem günlüğüne yazılır. Gerçek Paribu emri veya gerçek para transferi yapılmaz.", color = White, fontSize = 11.sp, lineHeight = 17.sp, modifier = Modifier.padding(top = 6.dp))
            }
        }
        Text("TTPS ayrı bir Android ön plan servisi olarak çalışır. Yalnızca kendi sanal rotasyon defterini günceller; Kripto, Döviz ve Maden botlarının bakiyelerine dokunmaz ve gerçek emir göndermez. Android pil/arka plan kısıtlamaları, zorla durdurma veya bağlantı kesintisi çalışmayı durdurabilir.", color = Muted, fontSize = 10.sp, lineHeight = 15.sp, modifier = Modifier.padding(top = 12.dp, bottom = 18.dp))
    }
}
