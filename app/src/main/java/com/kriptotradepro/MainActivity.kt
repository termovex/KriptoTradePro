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
            var cash by remember { mutableDoubleStateOf(prefs.getFloat("bg_cash", 10000f).toDouble()) }
            var running by remember { mutableStateOf(prefs.getBoolean("bot_active", false)) }
            var loading by remember { mutableStateOf(false) }
            var message by remember { mutableStateOf("Piyasa verisi bekleniyor…") }
            var search by remember { mutableStateOf("") }

            suspend fun refresh() {
                loading = true
                try {
                    coins = withContext(Dispatchers.IO) { fetchCoins() }
                    positions = decodePositions(prefs.getString("bg_positions", "[]") ?: "[]")
                    cash = prefs.getFloat("bg_cash", 10000f).toDouble()
                    message = "${coins.size} USDT coin ve altcoin listelendi"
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
            val visibleCoins = coins.filter { it.symbol.contains(search.trim().uppercase()) }
            val coinRows = visibleCoins.chunked(1)
            val positionRows = positions.take(12).chunked(4)

            MaterialTheme(colorScheme = darkColorScheme(background = Black, surface = Panel, primary = Yellow, onBackground = White, onSurface = White)) {
                Column(Modifier.fillMaxSize().background(Black).padding(horizontal = 14.dp, vertical = 12.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column {
                            Text("KRİPTO TRADE PRO", color = Yellow, fontWeight = FontWeight.Black, fontSize = 20.sp)
                            Text("PAPER TRADING • SANAL PORTFÖY", color = Muted, fontSize = 10.sp, letterSpacing = 1.sp)
                        }
                        Surface(color = if (running) Color(0xFF173528) else Color(0xFF3A2525), shape = RoundedCornerShape(20.dp)) {
                            Text(if (running) "● BOT AKTİF" else "BOT DURAKLATILDI", color = if (running) Green else Red, modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        }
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
                        if (running) {
                            stopService(intent)
                            running = false
                            prefs.edit().putBoolean("bot_active", false).apply()
                        } else {
                            if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 7302)
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(intent) else startService(intent)
                            running = true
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
                        if (positions.isEmpty()) {
                            item {
                                Surface(color = Panel, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                                    Text("Henüz alınan coin yok. Coin listesinden SANAL AL seçebilirsin.", color = Muted, fontSize = 11.sp, modifier = Modifier.padding(14.dp))
                                }
                            }
                        }
                        items(positionRows) { rowPositions ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                rowPositions.forEach { p ->
                                    val current = coins.firstOrNull { it.symbol == p.symbol }?.price ?: p.entry
                                    PositionCard(p, current, onSell = {
                                        val pnl = (current - p.entry) * p.qty
                                        cash += current * p.qty
                                        positions = positions.filterNot { it.symbol == p.symbol }
                                        val history = JSONArray(prefs.getString("bg_history", "[]") ?: "[]")
                                        history.put(org.json.JSONObject().put("symbol", p.symbol).put("pnl", pnl).put("percent", (current / p.entry - 1.0) * 100.0).put("closedAt", System.currentTimeMillis()))
                                        prefs.edit().putFloat("bg_cash", cash.toFloat()).putString("bg_positions", encodePositions(positions)).putString("bg_history", history.toString()).putInt("bg_closed_count", history.length()).apply()
                                    }, modifier = Modifier.weight(1f))
                                }
                                repeat(4 - rowPositions.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                        item {
                            Divider(color = Color(0xFF333333), modifier = Modifier.padding(vertical = 5.dp))
                            Text("COİN / ALTCOİN LİSTESİ", color = Yellow, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                            Text("Binance USDT pariteleri • fiyat ve 24 saatlik değişim", color = Muted, fontSize = 9.sp, modifier = Modifier.padding(top = 2.dp, bottom = 6.dp))
                            OutlinedTextField(value = search, onValueChange = { search = it }, modifier = Modifier.fillMaxWidth(), placeholder = { Text("Coin ara: BTC, ETH, SOL…", color = Muted) }, singleLine = true, colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Yellow, unfocusedBorderColor = Color.DarkGray, focusedTextColor = White, unfocusedTextColor = White, cursorColor = Yellow))
                        }
                        items(coinRows.flatten()) { c ->
                            val alreadyOwned = positions.any { it.symbol == c.symbol }
                            CoinRow(c, alreadyOwned, onBuy = {
                                if (positions.size < 12 && cash >= 10 && positions.none { it.symbol == c.symbol }) {
                                    val stake = min(cash, equity * 0.02)
                                    if (stake >= 10.0) {
                                        positions = positions + Position(c.symbol, c.price, stake / c.price, System.currentTimeMillis())
                                        cash -= stake
                                        prefs.edit().putFloat("bg_cash", cash.toFloat()).putString("bg_positions", encodePositions(positions)).apply()
                                    }
                                }
                            })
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
private fun PositionCard(p: Position, current: Double, onSell: () -> Unit, modifier: Modifier = Modifier) {
    val pnl = (current - p.entry) * p.qty
    val pct = (current / p.entry - 1.0) * 100.0
    Surface(modifier = modifier, color = Panel, shape = RoundedCornerShape(9.dp)) {
        Column(Modifier.padding(7.dp), horizontalAlignment = Alignment.Start) {
            Text(p.symbol.removeSuffix("USDT"), color = White, fontWeight = FontWeight.Bold, fontSize = 11.sp, maxLines = 1)
            Text("$${fmt.format(current)}", color = White, fontSize = 9.sp, maxLines = 1)
            Text("${if (pnl >= 0) "+" else ""}$${fmt.format(pnl)}", color = if (pnl >= 0) Green else Red, fontWeight = FontWeight.Bold, fontSize = 9.sp, maxLines = 1)
            Text("${if (pct >= 0) "+" else ""}${"%.2f".format(pct)}%", color = if (pct >= 0) Green else Red, fontSize = 8.sp)
            TextButton(onClick = onSell, contentPadding = PaddingValues(0.dp), modifier = Modifier.height(26.dp)) {
                Text("SAT", color = Yellow, fontSize = 9.sp, fontWeight = FontWeight.Bold)
            }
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
        if (price <= 0) continue
        val momentum = ((change + 5.0) / 15.0 * 55.0).toInt().coerceIn(0, 55)
        val liquidity = (min(1.0, volume / 20_000_000.0) * 30.0).toInt()
        val stability = if (kotlin.math.abs(change) < 12) 15 else 5
        val score = (momentum + liquidity + stability).coerceIn(0, 100)
        result.add(Coin(symbol, price, change, volume, score))
    }
    return result.sortedByDescending { it.score }
}
