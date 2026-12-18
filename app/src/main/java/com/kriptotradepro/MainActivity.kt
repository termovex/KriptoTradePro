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

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("paper", MODE_PRIVATE)
        setContent {
            var coins by remember { mutableStateOf<List<Coin>>(emptyList()) }
            var positions by remember { mutableStateOf(decodePositions(prefs.getString("bg_positions", "[]") ?: "[]")) }
            var history by remember { mutableStateOf(decodeHistory(prefs.getString("bg_history", "[]") ?: "[]")) }
            var cash by remember { mutableDoubleStateOf(prefs.getFloat("bg_cash", 10000f).toDouble()) }
            var running by remember { mutableStateOf(prefs.getBoolean("bot_active", false)) }
            var loading by remember { mutableStateOf(false) }
            var message by remember { mutableStateOf("Piyasa verisi bekleniyor…") }
            var tab by remember { mutableStateOf("Günlük") }
            var page by remember { mutableStateOf("PİYASA") }
            var lastUpdate by remember { mutableStateOf("Henüz güncellenmedi") }
            var search by remember { mutableStateOf("") }
            var showResetDialog by remember { mutableStateOf(false) }

            fun savePortfolio() {
                prefs.edit().putFloat("bg_cash", cash.toFloat())
                    .putString("bg_positions", encodePositions(positions))
                    .putString("bg_history", encodeHistory(history))
                    .putInt("bg_open_count", positions.size)
                    .putInt("bg_closed_count", history.size).apply()
            }

            suspend fun refresh() {
                loading = true
                try {
                    val fresh = withContext(Dispatchers.IO) { fetchCoins() }
                    coins = fresh
                    positions = decodePositions(prefs.getString("bg_positions", "[]") ?: "[]")
                    history = decodeHistory(prefs.getString("bg_history", "[]") ?: "[]")
                    cash = prefs.getFloat("bg_cash", 10000f).toDouble()
                    lastUpdate = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.getDefault()).format(java.util.Date())
                    message = "${fresh.size} USDT paritesi görüntülendi • Son güncelleme $lastUpdate"
                } catch (e: Exception) {
                    message = "Bağlantı hatası: ${e.message ?: "veri alınamadı"}"
                } finally { loading = false }
            }

            fun buy(c: Coin) {
                if (positions.any { it.symbol == c.symbol }) { message = "${c.symbol} zaten açık pozisyonda."; return }
                if (positions.size >= 5) { message = "En fazla 5 açık sanal pozisyon açabilirsiniz."; return }
                if (cash < 10.0 || c.price <= 0.0) { message = "Alım için yeterli sanal bakiye yok."; return }
                val equityNow = cash + positions.sumOf { it.qty * (coins.firstOrNull { coin -> coin.symbol == it.symbol }?.price ?: it.entry) }
                val stake = min(cash, max(10.0, equityNow * 0.02))
                positions = positions + Position(c.symbol, c.price, stake / c.price, System.currentTimeMillis())
                cash -= stake
                savePortfolio()
                message = "SANAL ALIM: ${c.symbol} • ${fmt.format(stake)} USDT"
            }

            fun sell(p: Position) {
                val price = coins.firstOrNull { it.symbol == p.symbol }?.price
                if (price == null || price <= 0.0) { message = "${p.symbol} için güncel fiyat alınamadı; satış yapılamadı."; return }
                val pnl = (price - p.entry) * p.qty
                val percent = (price / p.entry - 1.0) * 100.0
                cash += price * p.qty
                history = listOf(ClosedTrade(p.symbol, pnl, percent, System.currentTimeMillis())) + history
                positions = positions.filterNot { it.symbol == p.symbol }
                savePortfolio()
                message = "SANAL SATIŞ: ${p.symbol} • ${if (pnl >= 0) "+" else ""}${fmt.format(pnl)} USDT K/Z"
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
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = page == "PİYASA", onClick = { page = "PİYASA" }, label = { Text("PİYASA") })
                        FilterChip(selected = page == "PORTFÖY", onClick = { page = "PORTFÖY" }, label = { Text("PORTFÖY") })
                        FilterChip(selected = page == "AYARLAR", onClick = { page = "AYARLAR" }, label = { Text("AYARLAR") })
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Metric("SANAL TOPLAM", "$${fmt.format(equity)}", White, Modifier.weight(1f))
                        Metric("TOPLAM K/Z", "${if (totalPnl >= 0) "+" else ""}$${fmt.format(totalPnl)}", if (totalPnl >= 0) Green else Red, Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Metric("KULLANILABİLİR", "$${fmt.format(cash)}", Yellow, Modifier.weight(1f))
                        Metric("AÇIK İŞLEM", positions.size.toString() + " / 5", White, Modifier.weight(1f))
                    }
                    Text(message, color = Muted, fontSize = 10.sp, modifier = Modifier.padding(vertical = 8.dp))

                    when (page) {
                        "AYARLAR" -> {
                            Text("AYARLAR", color = Yellow, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                            Spacer(Modifier.height(8.dp))
                            Text("Bot çalışma durumu: ${if (running) "Aktif" else "Duraklatıldı"}", color = White)
                            Text("Sanal başlangıç bakiyesi: 10.000 USDT", color = Muted, fontSize = 12.sp)
                            Text("Otomatik sanal satış: kâr +%3 / zarar -%2", color = Muted, fontSize = 12.sp)
                            Text("Bu uygulama mevcut sürümde gerçek Binance emri göndermez.", color = Yellow, fontSize = 11.sp)
                            Spacer(Modifier.height(18.dp))
                            Button(onClick = { showResetDialog = true }, colors = ButtonDefaults.buttonColors(containerColor = Red, contentColor = Black), modifier = Modifier.fillMaxWidth()) {
                                Text("TÜM İŞLEMLERİ SIFIRLA", fontWeight = FontWeight.Bold)
                            }
                            Text("Açık pozisyonlar, işlem geçmişi ve sanal bakiye silinir; bakiye 10.000 USDT'ye döner. Bot durdurulur.", color = Muted, fontSize = 11.sp, modifier = Modifier.padding(top = 8.dp))
                        }
                        "PORTFÖY" -> {
                            Text("AÇIK POZİSYONLAR", color = Yellow, fontWeight = FontWeight.Bold)
                            if (positions.isEmpty()) Text("Açık sanal pozisyon bulunmuyor.", color = Muted, modifier = Modifier.padding(vertical = 12.dp))
                            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                                items(positions, key = { it.symbol }) { p ->
                                    val current = coins.firstOrNull { it.symbol == p.symbol }?.price ?: p.entry
                                    val pnl = (current - p.entry) * p.qty
                                    PositionRow(p, current, pnl) { sell(p) }
                                }
                            }
                            Text("SON KAPANAN İŞLEMLER", color = Yellow, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp))
                            LazyColumn(Modifier.weight(0.7f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                items(history.take(30)) { h ->
                                    Text("${h.symbol}  •  ${if (h.pnl >= 0) "+" else ""}${fmt.format(h.pnl)} USDT (${"%.2f".format(h.percent)}%)", color = if (h.pnl >= 0) Green else Red, fontSize = 11.sp)
                                }
                            }
                        }
                        else -> {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = {
                                    val intent = Intent(this@MainActivity, MarketMonitorService::class.java)
                                    if (running) {
                                        stopService(intent); running = false
                                        prefs.edit().putBoolean("bot_active", false).apply()
                                    } else {
                                        if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 7302)
                                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(intent) else startService(intent)
                                        running = true
                                    }
                                }, colors = ButtonDefaults.buttonColors(containerColor = Yellow, contentColor = Black), modifier = Modifier.weight(1f)) {
                                    Text(if (running) "BOTU DURAKLAT" else "ARKA PLAN BOTUNU BAŞLAT", fontWeight = FontWeight.Bold)
                                }
                                OutlinedButton(onClick = { /* periodic refresh */ }) { Text(if (loading) "YÜKLENİYOR" else "30 sn", color = Yellow, fontSize = 11.sp) }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 8.dp)) {
                                listOf("Günlük", "Haftalık", "Aylık").forEach { label ->
                                    FilterChip(selected = tab == label, onClick = { tab = label }, label = { Text(label) }, colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Yellow, selectedLabelColor = Black, labelColor = White))
                                }
                            }
                            Text("${tab.uppercase()} FIRSATLAR • ÖN TARAMA", color = Yellow, fontWeight = FontWeight.Bold, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp, bottom = 6.dp))
                            OutlinedTextField(value = search, onValueChange = { search = it }, modifier = Modifier.fillMaxWidth(), placeholder = { Text("Coin ara: BTC, ETH, SOL…", color = Muted) }, singleLine = true, colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Yellow, unfocusedBorderColor = Color.DarkGray, focusedTextColor = White, unfocusedTextColor = White, cursorColor = Yellow))
                            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(7.dp), contentPadding = PaddingValues(vertical = 8.dp)) {
                                items((if (search.isBlank()) periodCoins else visible).take(100), key = { it.symbol }) { c ->
                                    CoinRow(c, positions.any { it.symbol == c.symbol }, onBuy = { buy(c) })
                                }
                            }
                        }
                    }
                    Divider(color = Color(0xFF333333))
                    Text("${positions.size} açık • ${history.size} kapanan  |  YALNIZCA SANAL İŞLEM", color = Yellow, fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp))
                }
            }

            if (showResetDialog) {
                AlertDialog(
                    onDismissRequest = { showResetDialog = false },
                    title = { Text("Tüm işlemler sıfırlansın mı?") },
                    text = { Text("Açık pozisyonlar, kapanan işlem geçmişi ve sanal bakiye silinecek. Bakiye 10.000 USDT olarak yeniden başlayacak ve arka plan botu durdurulacak. Bu işlem geri alınamaz.") },
                    confirmButton = {
                        TextButton(onClick = {
                            stopService(Intent(this@MainActivity, MarketMonitorService::class.java))
                            prefs.edit().putFloat("bg_cash", 10000f).putString("bg_positions", "[]")
                                .putString("bg_history", "[]").putBoolean("bot_active", false)
                                .putInt("bg_open_count", 0).putInt("bg_closed_count", 0)
                                .remove("bg_last_scan").apply()
                            positions = emptyList(); history = emptyList(); cash = 10000.0; running = false
                            message = "Tüm sanal işlemler sıfırlandı. Yeni bakiye: 10.000 USDT."
                            showResetDialog = false
                        }) { Text("EVET, SIFIRLA", color = Red) }
                    },
                    dismissButton = { TextButton(onClick = { showResetDialog = false }) { Text("VAZGEÇ") } }
                )
            }
        }
    }
}

@Composable
private fun PositionRow(p: Position, current: Double, pnl: Double, onSell: () -> Unit) {
    Surface(color = Panel, shape = RoundedCornerShape(10.dp)) {
        Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(p.symbol, color = White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                Text("Giriş: $${fmt.format(p.entry)} • Güncel: $${fmt.format(current)}", color = Muted, fontSize = 9.sp)
                Text("Miktar: ${fmt.format(p.qty)} • K/Z: ${if (pnl >= 0) "+" else ""}${fmt.format(pnl)} USDT", color = if (pnl >= 0) Green else Red, fontSize = 10.sp)
            }
            TextButton(onClick = onSell) { Text("SANAL SAT", color = Yellow, fontWeight = FontWeight.Bold) }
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


internal fun encodeHistory(history: List<ClosedTrade>): String {
    val array = JSONArray()
    history.forEach { t -> array.put(org.json.JSONObject().put("symbol", t.symbol).put("pnl", t.pnl).put("percent", t.percent).put("closedAt", t.closedAt)) }
    return array.toString()
}

internal fun decodeHistory(raw: String): List<ClosedTrade> {
    val array = JSONArray(raw)
    return (0 until array.length()).mapNotNull { i ->
        val o = array.optJSONObject(i) ?: return@mapNotNull null
        val symbol = o.optString("symbol")
        if (symbol.isBlank()) null else ClosedTrade(symbol, o.optDouble("pnl", 0.0), o.optDouble("percent", 0.0), o.optLong("closedAt"))
    }
}
