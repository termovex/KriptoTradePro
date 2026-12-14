package com.kriptotradepro

import android.os.Bundle
import android.Manifest
import android.content.Intent
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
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
private val tlFmt = DecimalFormat("#,##0.00")

data class Coin(val symbol: String, val price: Double, val change: Double, val volume: Double, val score: Int)
data class Position(val symbol: String, val entry: Double, val qty: Double, val openedAt: Long)
data class ClosedTrade(val symbol: String, val pnl: Double, val percent: Double, val closedAt: Long)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("paper", MODE_PRIVATE)
        setContent {
            var coins by remember { mutableStateOf<List<Coin>>(emptyList()) }
            var positions by remember { mutableStateOf(decodePositions(prefs.getString("bg_positions", "[]") ?: "[]")) }
            var history by remember { mutableStateOf<List<ClosedTrade>>(emptyList()) }
            var cash by remember { mutableDoubleStateOf(prefs.getFloat("bg_cash", 10000f).toDouble()) }
            var running by remember { mutableStateOf(prefs.getBoolean("bot_active", false)) }
            var loading by remember { mutableStateOf(false) }
            var message by remember { mutableStateOf("Piyasa verisi bekleniyor…") }
            var tab by remember { mutableStateOf("Günlük") }
            var lastUpdate by remember { mutableStateOf("Henüz güncellenmedi") }
            var search by remember { mutableStateOf("") }
            var section by remember { mutableStateOf("Piyasa") }

            suspend fun refresh() {
                loading = true
                try {
                    val fresh = withContext(Dispatchers.IO) { fetchCoins() }
                    coins = fresh
                    positions = decodePositions(prefs.getString("bg_positions", "[]") ?: "[]")
                    cash = prefs.getFloat("bg_cash", 10000f).toDouble()
                    lastUpdate = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.getDefault()).format(java.util.Date())
                    message = "${fresh.size} USDT paritesi görüntülendi"
                } catch (e: Exception) {
                    message = "Bağlantı hatası: ${e.message ?: "veri alınamadı"}"
                } finally { loading = false }
            }

            LaunchedEffect(Unit) {
                while (true) {
                    refresh()
                    delay(30_000)
                }
            }

            val marketValue = positions.sumOf { p -> p.qty * (coins.firstOrNull { it.symbol == p.symbol }?.price ?: p.entry) }
            val equity = cash + marketValue
            val totalPnl = equity - 10000.0
            val visible = coins.filter { it.symbol.contains(search.trim().uppercase()) }
            val periodCoins = when (tab) {
                "Haftalık" -> coins.sortedByDescending { it.score }
                "Aylık" -> coins.sortedByDescending { it.volume }
                else -> coins.sortedByDescending { it.score }
            }

            MaterialTheme(colorScheme = darkColorScheme(background = Black, surface = Panel, primary = Yellow, onBackground = White, onSurface = White)) {
                Column(Modifier.fillMaxSize().background(Black).padding(16.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column {
                            Text("KRİPTO TRADE PRO", color = Yellow, fontWeight = FontWeight.Black, fontSize = 20.sp)
                            Text("PAPER TRADING • SANAL PORTFÖY", color = Muted, fontSize = 10.sp, letterSpacing = 1.sp)
                        }
                        Surface(color = if (running) Color(0xFF173528) else Color(0xFF3A2525), shape = RoundedCornerShape(20.dp)) {
                            Text(if (running) "● BOT AKTİF" else "BOT DURAKLATILDI", color = if (running) Green else Red, modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("Piyasa", "Paribu Portföy").forEach { item ->
                            FilterChip(selected = section == item, onClick = { section = item }, label = { Text(item) },
                                colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Yellow, selectedLabelColor = Black, labelColor = White))
                        }
                    }
                    if (section == "Paribu Portföy") {
                        ParibuPortfolioScreen(this@MainActivity)
                    } else {
                    Spacer(Modifier.height(14.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Metric("SANAL TOPLAM", "$${fmt.format(equity)}", White, Modifier.weight(1f))
                        Metric("TOPLAM K/Z", "${if (totalPnl >= 0) "+" else ""}$${fmt.format(totalPnl)}", if (totalPnl >= 0) Green else Red, Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Metric("KULLANILABİLİR", "$${fmt.format(cash)}", Yellow, Modifier.weight(1f))
                        Metric("AÇIK İŞLEM", positions.size.toString() + " / 5", White, Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = {
                            val intent = Intent(this@MainActivity, MarketMonitorService::class.java)
                            if (running) {
                                stopService(intent)
                                running = false
                                prefs.edit().putBoolean("bot_active", false).apply()
                            } else {
                                if (Build.VERSION.SDK_INT >= 33) {
                                    requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 7302)
                                }
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(intent) else startService(intent)
                                running = true
                            }
                        }, colors = ButtonDefaults.buttonColors(containerColor = Yellow, contentColor = Black), modifier = Modifier.weight(1f)) {
                            Text(if (running) "BOTU DURAKLAT" else "ARKA PLAN BOTUNU BAŞLAT", fontWeight = FontWeight.Bold)
                        }
                        OutlinedButton(onClick = { /* refresh happens on next loop */ }, border = ButtonDefaults.outlinedButtonBorder) { Text("30 sn tarama", color = Yellow, fontSize = 11.sp) }
                    }
                    val bgScan = prefs.getLong("bg_last_scan", 0L)
                    val bgScanText = if (bgScan > 0L) java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.getDefault()).format(java.util.Date(bgScan)) else "henüz yok"
                    Text("$message • Ekran kapalı tarama: $bgScanText", color = Muted, fontSize = 10.sp, modifier = Modifier.padding(vertical = 8.dp))
                    Text("Arka plan servisi bildirim çubuğunda görünür. Android pil kısıtlamaları çalışmayı etkileyebilir.", color = Yellow, fontSize = 9.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("Günlük", "Haftalık", "Aylık").forEach { label ->
                            FilterChip(selected = tab == label, onClick = { tab = label }, label = { Text(label) }, colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Yellow, selectedLabelColor = Black, labelColor = White))
                        }
                    }
                    Text(when(tab) { "Haftalık" -> "HAFTALIK İZLEME • trend puanı (ön tarama)"; "Aylık" -> "AYLIK İZLEME • hacim ve momentum ön taraması"; else -> "GÜNLÜK FIRSATLAR • momentum puanına göre" }, color = Yellow, fontWeight = FontWeight.Bold, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp, bottom = 6.dp))
                    OutlinedTextField(value = search, onValueChange = { search = it }, modifier = Modifier.fillMaxWidth(), placeholder = { Text("Coin ara: BTC, ETH, SOL…", color = Muted) }, singleLine = true, colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Yellow, unfocusedBorderColor = Color.DarkGray, focusedTextColor = White, unfocusedTextColor = White, cursorColor = Yellow))
                    LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(7.dp), contentPadding = PaddingValues(vertical = 8.dp)) {
                        items((if (search.isBlank()) periodCoins else visible).take(100)) { c ->
                            CoinRow(c, positions.any { it.symbol == c.symbol }, onBuy = {
                                if (positions.size < 5 && cash >= 10 && positions.none { it.symbol == c.symbol }) {
                                    val stake = min(cash, equity * 0.02)
                                    positions = positions + Position(c.symbol, c.price, stake / c.price, System.currentTimeMillis())
                                    cash -= stake
                                    prefs.edit().putFloat("bg_cash", cash.toFloat()).putString("bg_positions", encodePositions(positions)).apply()
                                }
                            })
                        }
                    }
                    Divider(color = Color(0xFF333333))
                    Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Açık: ${positions.size}  •  Kapanan: ${prefs.getInt("bg_closed_count", 0)}", color = Muted, fontSize = 11.sp)
                        Text("GERÇEK EMİR GÖNDERİLMEZ", color = Yellow, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    }
                    }
                }
            }
        }
    }
}

@Composable
private fun Metric(label: String, value: String, color: Color, modifier: Modifier = Modifier) {
    Surface(modifier, color = Panel, shape = RoundedCornerShape(12.dp)) {
        Column(Modifier.padding(12.dp)) {
            Text(label, color = Muted, fontSize = 9.sp, fontWeight = FontWeight.Bold)
            Text(value, color = color, fontSize = 19.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun CoinRow(c: Coin, open: Boolean, onBuy: () -> Unit) {
    Surface(color = Panel, shape = RoundedCornerShape(10.dp)) {
        Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(c.symbol, color = White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                Text("Hacim $${fmt.format(c.volume)} • Puan ${c.score}/100", color = Muted, fontSize = 9.sp)
            }
            Column(horizontalAlignment = Alignment.End) {
                Text("$${fmt.format(c.price)}", color = White, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                Text("${if (c.change >= 0) "+" else ""}${"%.2f".format(c.change)}%", color = if (c.change >= 0) Green else Red, fontSize = 11.sp)
            }
            Spacer(Modifier.width(8.dp))
            if (open) Text("AÇIK", color = Yellow, fontSize = 9.sp, fontWeight = FontWeight.Bold)
            else TextButton(onClick = onBuy, contentPadding = PaddingValues(horizontal = 5.dp)) { Text("SANAL AL", color = Yellow, fontSize = 10.sp) }
        }
    }
}

internal fun fetchCoins(): List<Coin> {
    val url = URL("https://data-api.binance.vision/api/v3/ticker/24hr")
    val conn = (url.openConnection() as java.net.HttpURLConnection).apply { connectTimeout = 12000; readTimeout = 12000; requestMethod = "GET" }
    val text = conn.inputStream.bufferedReader().use { it.readText() }
    conn.disconnect()
    val arr = JSONArray(text)
    val result = mutableListOf<Coin>()
    for (i in 0 until arr.length()) {
        val o = arr.getJSONObject(i)
        val symbol = o.optString("symbol")
        if (!symbol.endsWith("USDT") || symbol.contains("UPUSDT") || symbol.contains("DOWNUSDT") || symbol.contains("BULLUSDT") || symbol.contains("BEARUSDT")) continue
        val price = o.optString("lastPrice").toDoubleOrNull() ?: continue
        val change = o.optString("priceChangePercent").toDoubleOrNull() ?: 0.0
        val volume = o.optString("quoteVolume").toDoubleOrNull() ?: 0.0
        if (price <= 0 || volume < 100_000) continue
        val momentum = ((change + 5.0) / 15.0 * 55.0).toInt().coerceIn(0, 55)
        val liquidity = (min(1.0, volume / 20_000_000.0) * 30.0).toInt()
        val stability = if (kotlin.math.abs(change) < 12) 15 else 5
        val score = (momentum + liquidity + stability).coerceIn(0, 100)
        result.add(Coin(symbol, price, change, volume, score))
    }
    return result.sortedByDescending { it.score }
}


@Composable
private fun ParibuPortfolioScreen(activity: ComponentActivity) {
    val store = remember { ParibuCredentialStore(activity) }
    val scope = rememberCoroutineScope()
    var apiKey by remember { mutableStateOf("") }
    var secret by remember { mutableStateOf("") }
    var connected by remember { mutableStateOf(store.read() != null) }
    var assets by remember { mutableStateOf<List<ParibuAsset>>(emptyList()) }
    var prices by remember { mutableStateOf<Map<String, ParibuPrice>>(emptyMap()) }
    var status by remember { mutableStateOf(if (connected) "API anahtarı cihazda şifreli saklanıyor." else "Paribu salt-okunur API anahtarını gir.") }
    var busy by remember { mutableStateOf(false) }
    var lastFetch by remember { mutableStateOf("") }

    val pricedTotal = assets.sumOf { prices[it.asset.uppercase()]?.valueTry ?: 0.0 }
    val unpricedCount = assets.count { prices[it.asset.uppercase()]?.valueTry == null }

    Column(Modifier.fillMaxSize()) {
        Text("PARİBU PORTFÖY ANALİZİ", color = Yellow, fontWeight = FontWeight.Black, fontSize = 17.sp)
        Text("YALNIZCA OKUMA • GERÇEK EMİR GÖNDERİLMEZ", color = Green, fontSize = 10.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(12.dp))
        if (!connected) {
            Text("Paribu.com üzerinden yalnızca READ-ONLY (salt okunur) izinli API anahtarı oluştur. Alım-satım ve çekim izni verme.", color = White, fontSize = 12.sp)
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(value = apiKey, onValueChange = { apiKey = it }, label = { Text("Paribu API Key") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            OutlinedTextField(value = secret, onValueChange = { secret = it }, label = { Text("Paribu Secret Key") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            Spacer(Modifier.height(8.dp))
            Button(onClick = {
                if (apiKey.isNotBlank() && secret.isNotBlank()) {
                    store.save(apiKey.trim(), secret.trim()); connected = true; status = "Anahtarlar Android Keystore ile şifrelenerek saklandı. Şimdi portföyü yenile."
                    apiKey = ""; secret = ""
                } else status = "İki alanı da doldur."
            }, colors = ButtonDefaults.buttonColors(containerColor = Yellow, contentColor = Black)) { Text("GÜVENLİ KAYDET") }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(enabled = !busy, onClick = {
                    val creds = store.read()
                    if (creds == null) { connected = false; status = "API anahtarları bulunamadı." }
                    else {
                        busy = true; status = "Paribu bakiyeleri ve piyasa fiyatları alınıyor…"
                        scope.launch {
                            try {
                                val snapshot = withContext(Dispatchers.IO) { ParibuReadOnlyApi.fetchAssets(creds.first, creds.second) }
                                assets = snapshot.assets
                                prices = try {
                                    withContext(Dispatchers.IO) { ParibuMarketPrices.fetchTryValues(snapshot.assets) }
                                } catch (priceError: Exception) {
                                    status = "Bakiyeler alındı; fiyatlar alınamadı: ${priceError.message ?: "bağlantı hatası"}"
                                    emptyMap()
                                }
                                lastFetch = java.text.SimpleDateFormat("dd.MM HH:mm:ss", java.util.Locale("tr", "TR")).format(java.util.Date(snapshot.fetchedAt))
                                if (prices.values.any { it.valueTry != null }) status = "${assets.size} varlık kontrol edildi; TL fiyatları güncellendi."
                                else if (assets.isEmpty()) status = "Paribu hesabında gösterilecek bakiye bulunamadı."
                            } catch (e: Exception) { status = "Bağlantı başarısız: ${e.message ?: "bilinmeyen hata"}" }
                            finally { busy = false }
                        }
                    }
                }, colors = ButtonDefaults.buttonColors(containerColor = Yellow, contentColor = Black)) { Text(if (busy) "YÜKLENİYOR…" else "PORTFÖYÜ YENİLE") }
                OutlinedButton(onClick = { store.clear(); assets = emptyList(); prices = emptyMap(); connected = false; status = "Paribu bağlantı bilgileri silindi." }) { Text("BAĞLANTIYI SİL", color = Yellow) }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(status, color = Muted, fontSize = 11.sp)
        if (lastFetch.isNotBlank()) Text("Son güncelleme: $lastFetch", color = Muted, fontSize = 10.sp)
        Spacer(Modifier.height(10.dp))
        if (assets.isNotEmpty()) {
            Surface(color = Panel, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp)) {
                    Text(if (unpricedCount == 0) "TOPLAM PORTFÖY DEĞERİ" else "FİYATI BULUNAN VARLIKLARIN TOPLAMI", color = Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    Text("₺${tlFmt.format(pricedTotal)}", color = Yellow, fontWeight = FontWeight.Black, fontSize = 27.sp)
                    Text("${assets.size - unpricedCount}/${assets.size} varlık fiyatlandırıldı", color = Muted, fontSize = 10.sp)
                    if (unpricedCount > 0) Text("$unpricedCount varlığın fiyatı bulunamadı; toplam değer eksik olabilir.", color = Color(0xFFFFB74D), fontSize = 10.sp)
                }
            }
            Spacer(Modifier.height(10.dp))
            Text("VARLIKLAR • TAHMİNİ GÜNCEL TL DEĞERİ", color = Yellow, fontWeight = FontWeight.Bold, fontSize = 10.sp)
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(assets) { a ->
                    val quote = prices[a.asset.uppercase()]
                    Surface(color = Panel, shape = RoundedCornerShape(10.dp)) {
                        Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(a.asset, color = White, fontWeight = FontWeight.Bold)
                                Text("Miktar: ${fmt.format(a.total)}", color = Muted, fontSize = 10.sp)
                                Text("Birim: ${quote?.priceTry?.let { "₺${tlFmt.format(it)}" } ?: "Fiyat yok"}", color = Muted, fontSize = 10.sp)
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text(quote?.valueTry?.let { "₺${tlFmt.format(it)}" } ?: "—", color = if (quote?.valueTry != null) Yellow else Muted, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                                Text("Kullanılabilir ${fmt.format(a.available)}", color = White, fontSize = 9.sp)
                                Text("Kilitli ${fmt.format(a.locked)}", color = Muted, fontSize = 9.sp)
                            }
                        }
                    }
                }
            }
        } else {
            Spacer(Modifier.height(12.dp))
            Text("Portföy verisi geldiğinde coin bakiyeleri ve TL karşılıkları burada listelenecek.", color = Muted, fontSize = 12.sp)
        }
        Spacer(Modifier.height(8.dp))
        Text("Fiyat yöntemi: Binance herkese açık piyasa verisi. TRY paritesi varsa doğrudan, yoksa USDT fiyatı × USDT/TRY ile yaklaşık değer hesaplanır. Paribu alış-satış fiyatıyla birebir aynı olmayabilir. Fiyatı bulunamayan varlıklar toplama dahil edilmez.", color = Muted, fontSize = 9.sp)
        Text("Güvenlik: Bu ekran yalnızca GET /user/assets isteği kullanır. Kodda emir oluşturma, emir iptali veya para çekme fonksiyonu yoktur.", color = Yellow, fontSize = 10.sp)
    }
}
