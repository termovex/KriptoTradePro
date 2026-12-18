package com.kriptotradepro

import android.os.Bundle
import android.Manifest
import android.content.Intent
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.net.URL
import java.text.DecimalFormat
import kotlin.math.max
import kotlin.math.min

private val Black = Color(0xFF050505)
private val Panel = Color(0xFF151515)
private val Yellow = Color(0xFFFFD400)
private val White = Color(0xFFF5F5F5)
private val Muted = Color(0xFF9A9A9A)
private val Green = Color(0xFF38D996)
private val Red = Color(0xFFFF6868)
private val fmt = DecimalFormat("#,##0.########")

data class Coin(val symbol: String, val price: Double, val change: Double, val volume: Double, val score: Int)
data class Position(val symbol: String, val entry: Double, val qty: Double, val openedAt: Long)
data class ClosedTrade(val symbol: String, val pnl: Double, val percent: Double, val closedAt: Long)
data class Candle(val open: Double, val high: Double, val low: Double, val close: Double, val volume: Double)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("paper", MODE_PRIVATE)
        setContent {
            var coins by remember { mutableStateOf<List<Coin>>(emptyList()) }
            var positions by remember { mutableStateOf(decodePositions(prefs.getString("bg_positions", "[]") ?: "[]")) }
            var cash by remember { mutableDoubleStateOf(prefs.getFloat("bg_cash", 10000f).toDouble()) }
            var running by remember { mutableStateOf(prefs.getBoolean("bot_active", false)) }
            var loading by remember { mutableStateOf(false) }
            var message by remember { mutableStateOf("Piyasa verisi bekleniyor…") }
            var search by remember { mutableStateOf("") }
            var selectedCoin by remember { mutableStateOf<String?>(null) }
            var settingsOpen by remember { mutableStateOf(false) }
            var showResetConfirm by remember { mutableStateOf(false) }

            suspend fun refresh() {
                loading = true
                try {
                    coins = withContext(Dispatchers.IO) { fetchCoins() }
                    positions = decodePositions(prefs.getString("bg_positions", "[]") ?: "[]")
                    cash = prefs.getFloat("bg_cash", 10000f).toDouble()
                    message = "${coins.size} USDT coin ve altcoin listelendi"
                } catch (e: Exception) { message = "Bağlantı hatası: ${e.message ?: "veri alınamadı"}" }
                finally { loading = false }
            }
            LaunchedEffect(Unit) { while (true) { refresh(); delay(30_000) } }

            val marketValue = positions.sumOf { p -> p.qty * (coins.firstOrNull { it.symbol == p.symbol }?.price ?: p.entry) }
            val equity = cash + marketValue
            val totalPnl = equity - 10000.0
            val visibleCoins = coins.filter { it.symbol.contains(search.trim().uppercase()) }
            val positionRows = positions.take(12).chunked(4)

            MaterialTheme(colorScheme = darkColorScheme(background = Black, surface = Panel, primary = Yellow, onBackground = White, onSurface = White)) {
                when {
                    settingsOpen -> SettingsScreen(
                        onBack = { settingsOpen = false },
                        onReset = { showResetConfirm = true },
                        onStopBot = {
                            stopService(Intent(this@MainActivity, MarketMonitorService::class.java))
                            running = false
                            prefs.edit().putBoolean("bot_active", false).apply()
                        }
                    )
                    selectedCoin != null -> CoinDetailScreen(
                        symbol = selectedCoin!!,
                        coin = coins.firstOrNull { it.symbol == selectedCoin },
                        owned = positions.firstOrNull { it.symbol == selectedCoin },
                        onBack = { selectedCoin = null },
                        onBuy = { buyCoin(selectedCoin!!, coins, positions, cash, equity, prefs) { newPositions, newCash -> positions = newPositions; cash = newCash } },
                        onSell = { sellCoin(selectedCoin!!, coins, positions, cash, prefs) { newPositions, newCash -> positions = newPositions; cash = newCash } }
                    )
                    else -> Column(Modifier.fillMaxSize().background(Black).padding(horizontal = 14.dp, vertical = 12.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column {
                                Text("KRİPTO TRADE PRO", color = Yellow, fontWeight = FontWeight.Black, fontSize = 20.sp)
                                Text("PAPER TRADING • SANAL PORTFÖY", color = Muted, fontSize = 10.sp, letterSpacing = 1.sp)
                            }
                            TextButton(onClick = { settingsOpen = true }) { Text("⚙ AYARLAR", color = Yellow, fontWeight = FontWeight.Bold, fontSize = 12.sp) }
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                            Metric("SANAL TOPLAM", "$${fmt.format(equity)}", White, Modifier.weight(1f))
                            Metric("TOPLAM K/Z", "${if (totalPnl >= 0) "+" else ""}$${fmt.format(totalPnl)}", if (totalPnl >= 0) Green else Red, Modifier.weight(1f))
                        }
                        Spacer(Modifier.height(7.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                            Metric("KULLANILABİLİR", "$${fmt.format(cash)}", Yellow, Modifier.weight(1f))
                            Metric("ALINAN COİN", "${positions.size} / 12", White, Modifier.weight(1f))
                        }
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

                        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(7.dp), contentPadding = PaddingValues(top = 9.dp, bottom = 10.dp)) {
                            item {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Text("ALINAN COİNLER", color = Yellow, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                    Text("${positions.size} / 12", color = Muted, fontSize = 10.sp)
                                }
                                Text("Sanal olarak aldığın coinleri buradan takip edip satabilirsin.", color = Muted, fontSize = 9.sp)
                            }
                            if (positions.isEmpty()) item { Surface(color = Panel, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) { Text("Henüz alınan coin yok. Coin listesinden AL seçebilirsin.", color = Muted, fontSize = 11.sp, modifier = Modifier.padding(14.dp)) } }
                            items(positionRows) { rowPositions ->
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    rowPositions.forEach { p ->
                                        val current = coins.firstOrNull { it.symbol == p.symbol }?.price ?: p.entry
                                        PositionCard(p, current, onOpen = { selectedCoin = p.symbol }, onSell = { sellCoin(p.symbol, coins, positions, cash, prefs) { np, nc -> positions = np; cash = nc } }, modifier = Modifier.weight(1f))
                                    }
                                    repeat(4 - rowPositions.size) { Spacer(Modifier.weight(1f)) }
                                }
                            }
                            item {
                                Divider(color = Color(0xFF333333), modifier = Modifier.padding(vertical = 5.dp))
                                Text("COİN / ALTCOİN LİSTESİ", color = Yellow, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                Text("Bir coine dokunarak detaylı grafik ve teknik analiz ekranını aç.", color = Muted, fontSize = 9.sp, modifier = Modifier.padding(top = 2.dp, bottom = 6.dp))
                                OutlinedTextField(value = search, onValueChange = { search = it }, modifier = Modifier.fillMaxWidth(), placeholder = { Text("Coin ara: BTC, ETH, SOL…", color = Muted) }, singleLine = true, colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Yellow, unfocusedBorderColor = Color.DarkGray, focusedTextColor = White, unfocusedTextColor = White, cursorColor = Yellow))
                            }
                            items(visibleCoins) { c ->
                                val owned = positions.any { it.symbol == c.symbol }
                                CoinRow(c, owned, onOpen = { selectedCoin = c.symbol }, onBuy = { buyCoin(c.symbol, coins, positions, cash, equity, prefs) { np, nc -> positions = np; cash = nc } }, onSell = { sellCoin(c.symbol, coins, positions, cash, prefs) { np, nc -> positions = np; cash = nc } })
                            }
                            item {
                                Divider(color = Color(0xFF333333), modifier = Modifier.padding(top = 5.dp))
                                Row(Modifier.fillMaxWidth().padding(top = 7.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("Açık: ${positions.size}  •  Kapanan: ${prefs.getInt("bg_closed_count", 0)}", color = Muted, fontSize = 10.sp)
                                    Text("GERÇEK EMİR GÖNDERİLMEZ", color = Yellow, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
                if (showResetConfirm) AlertDialog(
                    onDismissRequest = { showResetConfirm = false },
                    title = { Text("Tüm işlemler sıfırlansın mı?") },
                    text = { Text("Sanal bakiye 10.000 USDT yapılacak; açık pozisyonlar ve işlem geçmişi silinecek. Diğer ayarlar korunur.") },
                    confirmButton = { TextButton(onClick = {
                        stopService(Intent(this@MainActivity, MarketMonitorService::class.java)); running = false
                        prefs.edit().putFloat("bg_cash", 10000f).putString("bg_positions", "[]").putString("bg_history", "[]").putBoolean("bot_active", false).putInt("bg_closed_count", 0).remove("bg_last_scan").apply()
                        positions = emptyList(); cash = 10000.0; showResetConfirm = false
                    }) { Text("SIFIRLA", color = Red) } },
                    dismissButton = { TextButton(onClick = { showResetConfirm = false }) { Text("VAZGEÇ") } }
                )
            }
        }
    }
}

private fun buyCoin(symbol: String, coins: List<Coin>, positions: List<Position>, cash: Double, equity: Double, prefs: android.content.SharedPreferences, update: (List<Position>, Double) -> Unit) {
    val c = coins.firstOrNull { it.symbol == symbol } ?: return
    if (positions.size >= 12 || cash < 10 || positions.any { it.symbol == symbol }) return
    val stake = min(cash, equity * 0.02)
    if (stake < 10.0) return
    val next = positions + Position(symbol, c.price, stake / c.price, System.currentTimeMillis())
    val nextCash = cash - stake
    prefs.edit().putFloat("bg_cash", nextCash.toFloat()).putString("bg_positions", encodePositions(next)).apply()
    update(next, nextCash)
}

private fun sellCoin(symbol: String, coins: List<Coin>, positions: List<Position>, cash: Double, prefs: android.content.SharedPreferences, update: (List<Position>, Double) -> Unit) {
    val p = positions.firstOrNull { it.symbol == symbol } ?: return
    val current = coins.firstOrNull { it.symbol == symbol }?.price ?: p.entry
    val pnl = (current - p.entry) * p.qty
    val nextCash = cash + current * p.qty
    val nextPositions = positions.filterNot { it.symbol == symbol }
    val history = JSONArray(prefs.getString("bg_history", "[]") ?: "[]")
    history.put(org.json.JSONObject().put("symbol", symbol).put("pnl", pnl).put("percent", (current / p.entry - 1.0) * 100.0).put("closedAt", System.currentTimeMillis()))
    prefs.edit().putFloat("bg_cash", nextCash.toFloat()).putString("bg_positions", encodePositions(nextPositions)).putString("bg_history", history.toString()).putInt("bg_closed_count", history.length()).apply()
    update(nextPositions, nextCash)
}

@Composable private fun Metric(label: String, value: String, color: Color, modifier: Modifier = Modifier) {
    Surface(modifier, color = Panel, shape = RoundedCornerShape(12.dp)) { Column(Modifier.padding(12.dp)) { Text(label, color = Muted, fontSize = 9.sp, fontWeight = FontWeight.Bold); Text(value, color = color, fontSize = 19.sp, fontWeight = FontWeight.Bold) } }
}

@Composable private fun PositionCard(p: Position, current: Double, onOpen: () -> Unit, onSell: () -> Unit, modifier: Modifier = Modifier) {
    val pnl = (current - p.entry) * p.qty; val pct = (current / p.entry - 1.0) * 100.0
    Surface(modifier = modifier.clickable(onClick = onOpen), color = Panel, shape = RoundedCornerShape(9.dp)) {
        Column(Modifier.padding(7.dp), horizontalAlignment = Alignment.Start) {
            Text(p.symbol.removeSuffix("USDT"), color = White, fontWeight = FontWeight.Bold, fontSize = 11.sp, maxLines = 1)
            Text("$${fmt.format(current)}", color = White, fontSize = 9.sp, maxLines = 1)
            Text("${if (pnl >= 0) "+" else ""}$${fmt.format(pnl)}", color = if (pnl >= 0) Green else Red, fontWeight = FontWeight.Bold, fontSize = 9.sp, maxLines = 1)
            Text("${if (pct >= 0) "+" else ""}${"%.2f".format(pct)}%", color = if (pct >= 0) Green else Red, fontSize = 8.sp)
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
                Text("${if (c.change >= 0) "+" else ""}${"%.2f".format(c.change)}%", color = if (c.change >= 0) Green else Red, fontSize = 11.sp)
            }
            Spacer(Modifier.width(5.dp))
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                TextButton(onClick = onBuy, contentPadding = PaddingValues(horizontal = 4.dp), modifier = Modifier.height(30.dp)) { Text("AL", color = Green, fontSize = 11.sp, fontWeight = FontWeight.Bold) }
                TextButton(onClick = { if (owned) onSell() else onOpen() }, contentPadding = PaddingValues(horizontal = 4.dp), modifier = Modifier.height(26.dp)) { Text("SAT", color = if (owned) Red else Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold) }
            }
        }
    }
}

@Composable private fun SettingsScreen(onBack: () -> Unit, onReset: () -> Unit, onStopBot: () -> Unit) {
    Column(Modifier.fillMaxSize().background(Black).padding(18.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) { TextButton(onClick = onBack) { Text("← GERİ", color = Yellow) }; Text("AYARLAR", color = Yellow, fontWeight = FontWeight.Bold, fontSize = 20.sp) }
        Spacer(Modifier.height(18.dp))
        Text("UYGULAMA AYARLARI", color = White, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Text("• Sanal başlangıç bakiyesi: 10.000 USDT\n• Maksimum açık pozisyon: 12\n• Piyasa yenileme aralığı: 30 saniye\n• İşlemler simülasyondur; gerçek emir gönderilmez.", color = Muted)
        Spacer(Modifier.height(20.dp))
        OutlinedButton(onClick = onStopBot, modifier = Modifier.fillMaxWidth()) { Text("ARKA PLAN BOTUNU DURDUR", color = Yellow) }
        Spacer(Modifier.height(10.dp))
        Button(onClick = onReset, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF572626))) { Text("TÜM İŞLEMLERİ SIFIRLA", color = White, fontWeight = FontWeight.Bold) }
    }
}

@Composable private fun CoinDetailScreen(symbol: String, coin: Coin?, owned: Position?, onBack: () -> Unit, onBuy: () -> Unit, onSell: () -> Unit) {
    var interval by remember { mutableStateOf("1h") }
    var candles by remember(symbol, interval) { mutableStateOf<List<Candle>>(emptyList()) }
    var chartError by remember(symbol, interval) { mutableStateOf("") }
    var loading by remember(symbol, interval) { mutableStateOf(true) }
    LaunchedEffect(symbol, interval) {
        loading = true; chartError = ""
        try { candles = withContext(Dispatchers.IO) { fetchKlines(symbol, interval) } }
        catch (e: Exception) { chartError = "Grafik verisi alınamadı: ${e.message ?: "bağlantı hatası"}" }
        finally { loading = false }
    }
    val last = candles.lastOrNull()
    val sma20 = candles.takeLast(20).map { it.close }.takeIf { it.isNotEmpty() }?.average() ?: 0.0
    val rsi = calculateRsi(candles.map { it.close })
    Column(Modifier.fillMaxSize().background(Black).padding(14.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(onClick = onBack) { Text("← COİN LİSTESİ", color = Yellow) }
            Text("PİYASA ANALİZİ", color = Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold)
        }
        Text(symbol, color = Yellow, fontSize = 23.sp, fontWeight = FontWeight.Black)
        Text("$${fmt.format(coin?.price ?: last?.close ?: 0.0)}", color = White, fontSize = 25.sp, fontWeight = FontWeight.Bold)
        Text("24s değişim: ${coin?.change?.let { "${if (it >= 0) "+" else ""}${"%.2f".format(it)}%" } ?: "—"}   •   Hacim: $${fmt.format(coin?.volume ?: 0.0)}", color = Muted, fontSize = 10.sp)
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("15m", "1h", "4h", "1d", "1w").forEach { tf ->
                val selected = interval == tf
                Surface(modifier = Modifier.weight(1f).clickable { interval = tf }, color = if (selected) Yellow else Panel, shape = RoundedCornerShape(7.dp)) { Text(tf, color = if (selected) Black else White, modifier = Modifier.padding(vertical = 9.dp).fillMaxWidth(), textAlign = androidx.compose.ui.text.style.TextAlign.Center, fontWeight = FontWeight.Bold, fontSize = 11.sp) }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text("FİYAT GRAFİĞİ • MUM + HACİM", color = White, fontWeight = FontWeight.Bold, fontSize = 12.sp)
        Surface(color = Panel, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth().height(230.dp)) {
            when { loading -> Box(contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Yellow) }; candles.isNotEmpty() -> CandleChart(candles); else -> Box(contentAlignment = Alignment.Center) { Text(chartError.ifBlank { "Grafik verisi bulunamadı" }, color = Muted, fontSize = 11.sp) } }
        }
        Spacer(Modifier.height(10.dp))
        Text("TEKNİK GÖSTERGELER", color = Yellow, fontWeight = FontWeight.Bold, fontSize = 12.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            Metric("SMA 20", if (sma20 > 0) "$${fmt.format(sma20)}" else "—", White, Modifier.weight(1f))
            Metric("RSI 14", if (rsi >= 0) "${"%.1f".format(rsi)}" else "—", if (rsi in 0.0..30.0) Green else if (rsi >= 70.0) Red else White, Modifier.weight(1f))
        }
        Spacer(Modifier.height(8.dp))
        Text("SON MUM VERİLERİ", color = Yellow, fontWeight = FontWeight.Bold, fontSize = 12.sp)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            MiniValue("Açılış", last?.open); MiniValue("Yüksek", last?.high); MiniValue("Düşük", last?.low); MiniValue("Kapanış", last?.close)
        }
        Spacer(Modifier.weight(1f))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onBuy, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = Green, contentColor = Black)) { Text("SANAL AL", fontWeight = FontWeight.Bold) }
            Button(onClick = onSell, modifier = Modifier.weight(1f), enabled = owned != null, colors = ButtonDefaults.buttonColors(containerColor = Red, contentColor = Black, disabledContainerColor = Panel)) { Text(if (owned != null) "SANAL SAT" else "POZİSYON YOK", fontWeight = FontWeight.Bold) }
        }
        Text("Gösterge değerleri Binance mum verilerinden hesaplanır; yatırım tavsiyesi değildir.", color = Muted, fontSize = 9.sp, modifier = Modifier.padding(top = 6.dp))
    }
}

@Composable private fun MiniValue(label: String, value: Double?) { Column { Text(label, color = Muted, fontSize = 9.sp); Text(value?.let { fmt.format(it) } ?: "—", color = White, fontSize = 10.sp, fontWeight = FontWeight.Bold) } }

@Composable private fun CandleChart(data: List<Candle>) {
    Canvas(Modifier.fillMaxSize().padding(8.dp)) {
        val visible = data.takeLast(70); if (visible.isEmpty()) return@Canvas
        val topBottom = size.height * 0.72f
        val minP = visible.minOf { it.low }; val maxP = visible.maxOf { it.high }; val range = (maxP - minP).takeIf { it > 0 } ?: 1.0
        val maxV = visible.maxOf { it.volume }.takeIf { it > 0 } ?: 1.0
        val step = size.width / visible.size; val bodyW = max(2f, step * 0.58f)
        for (i in visible.indices) {
            val c = visible[i]; val x = step * i + step / 2f
            fun y(price: Double) = (topBottom - ((price - minP) / range).toFloat() * (topBottom - 12f))
            val color = if (c.close >= c.open) Green else Red
            drawLine(color, Offset(x, y(c.high)), Offset(x, y(c.low)), strokeWidth = 1.4f)
            val y1 = y(max(c.open, c.close)); val y2 = y(min(c.open, c.close))
            drawRect(color, Offset(x - bodyW / 2f, y1), androidx.compose.ui.geometry.Size(bodyW, max(2f, y2 - y1)))
            val vh = (c.volume / maxV).toFloat() * (size.height - topBottom - 5f)
            drawRect(color.copy(alpha = 0.55f), Offset(x - bodyW / 2f, size.height - vh), androidx.compose.ui.geometry.Size(bodyW, vh))
        }
        for (i in 1..3) drawLine(Color(0xFF383838), Offset(0f, topBottom * i / 4f), Offset(size.width, topBottom * i / 4f), strokeWidth = 0.7f)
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

private fun fetchKlines(symbol: String, interval: String): List<Candle> {
    val url = URL("https://data-api.binance.vision/api/v3/klines?symbol=$symbol&interval=$interval&limit=100")
    val conn = (url.openConnection() as java.net.HttpURLConnection).apply { connectTimeout = 12000; readTimeout = 12000; requestMethod = "GET" }
    val text = conn.inputStream.bufferedReader().use { it.readText() }; conn.disconnect()
    val arr = JSONArray(text); val out = mutableListOf<Candle>()
    for (i in 0 until arr.length()) { val row = arr.getJSONArray(i); out.add(Candle(row.getString(1).toDouble(), row.getString(2).toDouble(), row.getString(3).toDouble(), row.getString(4).toDouble(), row.getString(5).toDouble())) }
    return out
}

internal fun fetchCoins(): List<Coin> {
    val url = URL("https://data-api.binance.vision/api/v3/ticker/24hr")
    val conn = (url.openConnection() as java.net.HttpURLConnection).apply { connectTimeout = 12000; readTimeout = 12000; requestMethod = "GET" }
    val text = conn.inputStream.bufferedReader().use { it.readText() }; conn.disconnect()
    val arr = JSONArray(text); val result = mutableListOf<Coin>()
    for (i in 0 until arr.length()) {
        val o = arr.getJSONObject(i); val symbol = o.optString("symbol")
        if (!symbol.endsWith("USDT") || symbol.contains("UPUSDT") || symbol.contains("DOWNUSDT") || symbol.contains("BULLUSDT") || symbol.contains("BEARUSDT")) continue
        val price = o.optString("lastPrice").toDoubleOrNull() ?: continue
        val change = o.optString("priceChangePercent").toDoubleOrNull() ?: 0.0
        val volume = o.optString("quoteVolume").toDoubleOrNull() ?: 0.0
        if (price <= 0) continue
        val momentum = ((change + 5.0) / 15.0 * 55.0).toInt().coerceIn(0, 55)
        val liquidity = (min(1.0, volume / 20_000_000.0) * 30.0).toInt()
        val stability = if (kotlin.math.abs(change) < 12) 15 else 5
        result.add(Coin(symbol, price, change, volume, (momentum + liquidity + stability).coerceIn(0, 100)))
    }
    return result.sortedByDescending { it.score }
}
