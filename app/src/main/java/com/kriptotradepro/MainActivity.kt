package com.kriptotradepro

import android.os.Bundle
import android.Manifest
import android.content.Intent
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.input.PasswordVisualTransformation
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
data class Candle(val close: Double, val time: Long)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("paper", MODE_PRIVATE)
        if (!prefs.contains("bg_initial_cash")) prefs.edit().putFloat("bg_initial_cash", 10000f).apply()
        val initialCapital = prefs.getFloat("bg_initial_cash", 10000f).toDouble()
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
            var usdTry by remember { mutableStateOf<Double?>(null) }
            var eurTry by remember { mutableStateOf<Double?>(null) }
            var buyingCoin by remember { mutableStateOf<Coin?>(null) }
            var sellingPosition by remember { mutableStateOf<Position?>(null) }
            var sellAmountText by remember { mutableStateOf("") }
            var selectedCoin by remember { mutableStateOf<Coin?>(null) }
            var chartPeriod by remember { mutableStateOf("Günlük") }
            var chartCandles by remember { mutableStateOf<List<Candle>>(emptyList()) }
            var chartLoading by remember { mutableStateOf(false) }
            var chartError by remember { mutableStateOf("") }
            var buyAmountText by remember { mutableStateOf("100") }
            var tradeMessage by remember { mutableStateOf("") }
            var search by remember { mutableStateOf("") }
            var section by remember { mutableStateOf("Piyasa") }
            val uiScope = rememberCoroutineScope()

            suspend fun refresh() {
                loading = true
                try {
                    val fresh = withContext(Dispatchers.IO) { fetchCoins() }
                    coins = fresh
                    try {
                        val fx = withContext(Dispatchers.IO) { fetchExchangeRates() }
                        usdTry = fx.first
                        eurTry = fx.second
                    } catch (_: Exception) { }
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
            val totalPnl = equity - initialCapital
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
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Surface(color = if (running) Color(0xFF173528) else Color(0xFF3A2525), shape = RoundedCornerShape(20.dp)) {
                                Text(if (running) "● BOT AKTİF" else "BOT DURAKLATILDI", color = if (running) Green else Red, modifier = Modifier.padding(horizontal = 8.dp, vertical = 7.dp), fontSize = 9.sp, fontWeight = FontWeight.Bold)
                            }
                            TextButton(onClick = { finish() }, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)) {
                                Text("KAPAT", color = Yellow, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Surface(color = Panel, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 9.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                            Column {
                                Text("USD / TRY", color = Muted, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                                Text(usdTry?.let { "₺${tlFmt.format(it)}" } ?: "Yükleniyor", color = Yellow, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text("EUR / TRY", color = Muted, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                                Text(eurTry?.let { "₺${tlFmt.format(it)}" } ?: "Yükleniyor", color = White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text("KUR KAYNAĞI", color = Muted, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                                Text("Frankfurter", color = Muted, fontSize = 10.sp)
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("Piyasa", "Fırsatlar", "Portföy", "Paribu Portföy", "Ayarlar").forEach { item ->
                            FilterChip(selected = section == item, onClick = { section = item }, label = { Text(item, fontSize = 11.sp) },
                                colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Yellow, selectedLabelColor = Black, labelColor = White))
                        }
                    }
                    if (selectedCoin != null) {
                        CoinDetailScreen(
                            coin = selectedCoin!!, period = chartPeriod, candles = chartCandles,
                            loading = chartLoading, error = chartError,
                            onBack = { selectedCoin = null }, onPeriod = { period ->
                                chartPeriod = period; chartLoading = true; chartError = ""; chartCandles = emptyList()
                                val symbol = selectedCoin!!.symbol
                                uiScope.launch {
                                    try { chartCandles = withContext(Dispatchers.IO) { fetchKlines(symbol, period) } }
                                    catch (e: Exception) { chartCandles = emptyList(); chartError = "Grafik verisi alınamadı: ${e.message ?: "bağlantı hatası"}" }
                                    finally { chartLoading = false }
                                }
                            }, onRetry = {
                                chartLoading = true; chartError = ""
                                val symbol = selectedCoin!!.symbol; val period = chartPeriod
                                uiScope.launch {
                                    try { chartCandles = withContext(Dispatchers.IO) { fetchKlines(symbol, period) } }
                                    catch (e: Exception) { chartCandles = emptyList(); chartError = "Grafik verisi alınamadı: ${e.message ?: "bağlantı hatası"}" }
                                    finally { chartLoading = false }
                                }
                            }
                        )
                    } else if (section == "Fırsatlar") {
                        OpportunitiesScreen(
                            coins = coins,
                            onOpen = { c ->
                                selectedCoin = c; chartPeriod = "Günlük"; chartCandles = emptyList(); chartLoading = true; chartError = ""
                                uiScope.launch {
                                    try { chartCandles = withContext(Dispatchers.IO) { fetchKlines(c.symbol, "Günlük") } }
                                    catch (e: Exception) { chartError = "Grafik verisi alınamadı: ${e.message ?: "bağlantı hatası"}" }
                                    finally { chartLoading = false }
                                }
                            },
                            onBuy = { c -> buyingCoin = c; buyAmountText = "100"; tradeMessage = "" }
                        )
                    } else if (section == "Portföy") {
                        PortfolioScreen(
                            positions = positions, coins = coins, cash = cash, equity = equity,
                            totalPnl = totalPnl, onSell = { p -> sellingPosition = p; sellAmountText = fmt.format(p.qty).replace(",", ""); tradeMessage = "" },
                            onCoin = { symbol ->
                                val c = coins.firstOrNull { it.symbol == symbol } ?: Coin(symbol, positions.first { it.symbol == symbol }.entry, 0.0, 0.0, 0)
                                selectedCoin = c; chartPeriod = "Günlük"; chartCandles = emptyList(); chartLoading = true; chartError = ""
                                uiScope.launch {
                                    try { chartCandles = withContext(Dispatchers.IO) { fetchKlines(symbol, "Günlük") } }
                                    catch (e: Exception) { chartError = "Grafik verisi alınamadı: ${e.message ?: "bağlantı hatası"}" }
                                    finally { chartLoading = false }
                                }
                            }
                        )
                    } else if (section == "Paribu Portföy") {
                        ParibuPortfolioScreen(this@MainActivity)
                    } else if (section == "Ayarlar") {
                        SettingsScreen(this@MainActivity)
                    } else {
                    Spacer(Modifier.height(14.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Metric("SANAL TOPLAM", "$${fmt.format(equity)}", White, Modifier.weight(1f))
                        Metric("TOPLAM K/Z", "${if (totalPnl >= 0) "+" else ""}$${fmt.format(totalPnl)}", if (totalPnl >= 0) Green else Red, Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Metric("KULLANILABİLİR", "$${fmt.format(cash)}", Yellow, Modifier.weight(1f))
                        Metric("AÇIK İŞLEM", positions.size.toString() + " / 20", White, Modifier.weight(1f))
                    }
                    Text("SANAL PORTFÖY • Başlangıç sermayesi: $${fmt.format(initialCapital)} USDT", color = Muted, fontSize = 10.sp, modifier = Modifier.padding(top = 8.dp))
                    if (positions.isNotEmpty()) {
                        Surface(color = Panel, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth().padding(top = 6.dp)) {
                            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                Text("PORTFÖYÜM • AÇIK POZİSYONLAR", color = Yellow, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                positions.take(9).chunked(3).forEach { rowPositions ->
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        rowPositions.forEach { p ->
                                            val current = coins.firstOrNull { it.symbol == p.symbol }?.price ?: p.entry
                                            val pnl = (current - p.entry) * p.qty
                                            Surface(color = Color(0xFF202020), shape = RoundedCornerShape(8.dp), modifier = Modifier.weight(1f).clickable { section = "Portföy" }) {
                                                Column(Modifier.padding(8.dp)) {
                                                    Text(p.symbol.removeSuffix("USDT"), color = White, fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                                                    Text("${if (pnl >= 0) "+" else ""}$${fmt.format(pnl)}", color = if (pnl >= 0) Green else Red, fontSize = 9.sp)
                                                }
                                            }
                                        }
                                        repeat(3 - rowPositions.size) { Spacer(Modifier.weight(1f)) }
                                    }
                                }
                                if (positions.size > 9) Text("+ ${positions.size - 9} pozisyon daha • Portföy sayfasında tümü", color = Muted, fontSize = 9.sp)
                            }
                        }
                    } else {
                        Text("Sanal portföyün hazır. Coin listesinden SANAL AL ile ilk işlemini oluştur.", color = Muted, fontSize = 10.sp, modifier = Modifier.padding(top = 6.dp))
                    }
                    Spacer(Modifier.height(8.dp))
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
                        OutlinedButton(onClick = { /* otomatik yenileme 30 saniyede bir */ }, border = ButtonDefaults.outlinedButtonBorder) { Text("30 sn tarama", color = Yellow, fontSize = 11.sp) }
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
                            CoinRow(c, positions.any { it.symbol == c.symbol }, onOpen = {
                                selectedCoin = c; chartPeriod = "Günlük"; chartCandles = emptyList(); chartLoading = true; chartError = ""
                                uiScope.launch {
                                    try { chartCandles = withContext(Dispatchers.IO) { fetchKlines(c.symbol, "Günlük") } }
                                    catch (e: Exception) { chartError = "Grafik verisi alınamadı: ${e.message ?: "bağlantı hatası"}" }
                                    finally { chartLoading = false }
                                }
                            }, onBuy = {
                                buyingCoin = c
                                buyAmountText = "100"
                                tradeMessage = ""
                            })
                        }
                    }
                    Divider(color = Color(0xFF333333))
                    Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Açık: ${positions.size}  •  Kapanan: ${prefs.getInt("bg_closed_count", 0)}", color = Muted, fontSize = 11.sp)
                        Text("GERÇEK EMİR GÖNDERİLMEZ", color = Yellow, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    }
                    }
                    if (sellingPosition != null) {
                        val selected = sellingPosition!!
                        val currentPrice = coins.firstOrNull { it.symbol == selected.symbol }?.price ?: selected.entry
                        AlertDialog(
                            onDismissRequest = { sellingPosition = null },
                            title = { Text("${selected.symbol} • Sanal Satış") },
                            text = {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text("Anlık fiyat: $${fmt.format(currentPrice)} USDT", color = Muted, fontSize = 12.sp)
                                    Text("Pozisyon miktarı: ${fmt.format(selected.qty)}", color = White, fontSize = 12.sp)
                                    OutlinedTextField(value = sellAmountText, onValueChange = { sellAmountText = it.filter { ch -> ch.isDigit() || ch == '.' }.take(18) }, label = { Text("Satılacak miktar (coin)") }, singleLine = true)
                                    Text("Tamamını satmak için miktarın tamamını bırak.", color = Muted, fontSize = 10.sp)
                                    if (tradeMessage.isNotBlank()) Text(tradeMessage, color = Red, fontSize = 11.sp)
                                }
                            },
                            confirmButton = {
                                TextButton(onClick = {
                                    val qty = sellAmountText.replace(",", "").toDoubleOrNull()
                                    when {
                                        qty == null || qty <= 0.0 -> tradeMessage = "Geçerli satış miktarı gir."
                                        qty > selected.qty + 1e-12 -> tradeMessage = "Satış miktarı pozisyonundan fazla olamaz."
                                        currentPrice <= 0.0 -> tradeMessage = "Güncel fiyat alınamadı."
                                        else -> {
                                            val proceeds = qty * currentPrice
                                            val pnl = (currentPrice - selected.entry) * qty
                                            val remain = selected.qty - qty
                                            positions = if (remain <= selected.qty * 1e-10) positions.filterNot { it.symbol == selected.symbol }
                                                else positions.map { if (it.symbol == selected.symbol) it.copy(qty = remain) else it }
                                            cash += proceeds
                                            val oldHistory = decodeClosedTrades(prefs.getString("bg_closed_trades", "[]") ?: "[]")
                                            val closed = oldHistory + ClosedTrade(selected.symbol, pnl, if (selected.entry > 0) pnl / (selected.entry * qty) * 100 else 0.0, System.currentTimeMillis())
                                            prefs.edit().putFloat("bg_cash", cash.toFloat()).putString("bg_positions", encodePositions(positions)).putString("bg_closed_trades", encodeClosedTrades(closed)).putInt("bg_closed_count", prefs.getInt("bg_closed_count", 0) + 1).putString("bg_last_manual_trade", "SELL|${selected.symbol}|$qty|$currentPrice|${System.currentTimeMillis()}").apply()
                                            sellingPosition = null
                                        }
                                    }
                                }) { Text("SANAL SATIŞI ONAYLA", color = Yellow) }
                            },
                            dismissButton = { TextButton(onClick = { sellingPosition = null }) { Text("VAZGEÇ") } }
                        )
                    }
                    if (buyingCoin != null) {
                        val selected = buyingCoin!!
                        AlertDialog(
                            onDismissRequest = { buyingCoin = null },
                            title = { Text("${selected.symbol} • Sanal Alım") },
                            text = {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text("Anlık fiyat: $${fmt.format(selected.price)} USDT", color = Muted, fontSize = 12.sp)
                                    Text("Kullanılabilir bakiye: $${fmt.format(cash)} USDT", color = Yellow, fontSize = 12.sp)
                                    OutlinedTextField(value = buyAmountText, onValueChange = { buyAmountText = it.filter { ch -> ch.isDigit() || ch == '.' }.take(14) }, label = { Text("Alım tutarı (USDT)") }, singleLine = true)
                                    if (tradeMessage.isNotBlank()) Text(tradeMessage, color = Red, fontSize = 11.sp)
                                }
                            },
                            confirmButton = {
                                TextButton(onClick = {
                                    val amount = buyAmountText.toDoubleOrNull()
                                    when {
                                        amount == null || amount < 10.0 -> tradeMessage = "En az 10 USDT tutarında sanal alım yapabilirsin."
                                        amount > cash -> tradeMessage = "Yetersiz sanal bakiye."
                                        positions.size >= 20 && positions.none { it.symbol == selected.symbol } -> tradeMessage = "En fazla 20 farklı açık pozisyon olabilir."
                                        selected.price <= 0.0 -> tradeMessage = "Coin fiyatı geçersiz."
                                        else -> {
                                            val old = positions.firstOrNull { it.symbol == selected.symbol }
                                            val newQty = amount / selected.price
                                            val updated = if (old == null) positions + Position(selected.symbol, selected.price, newQty, System.currentTimeMillis())
                                                else positions.map { p -> if (p.symbol == selected.symbol) p.copy(entry = ((p.entry * p.qty) + amount) / (p.qty + newQty), qty = p.qty + newQty) else p }
                                            positions = updated
                                            cash -= amount
                                            prefs.edit().putFloat("bg_cash", cash.toFloat()).putString("bg_positions", encodePositions(positions)).apply()
                                            prefs.edit().putString("bg_last_manual_trade", "BUY|${selected.symbol}|$amount|${selected.price}|${System.currentTimeMillis()}").apply()
                                            tradeMessage = "Sanal alım kaydedildi."
                                            buyingCoin = null
                                        }
                                    }
                                }) { Text("SANAL ALIMI ONAYLA", color = Yellow) }
                            },
                            dismissButton = { TextButton(onClick = { buyingCoin = null }) { Text("VAZGEÇ") } }
                        )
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
private fun CoinRow(c: Coin, open: Boolean, onOpen: () -> Unit, onBuy: () -> Unit) {
    Surface(color = Panel, shape = RoundedCornerShape(10.dp)) {
        Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).clickable(onClick = onOpen)) {
                Text(c.symbol, color = White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                Text("Hacim $${fmt.format(c.volume)} • Puan ${c.score}/100", color = Muted, fontSize = 9.sp)
            }
            Column(horizontalAlignment = Alignment.End) {
                Text("$${fmt.format(c.price)}", color = White, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                Text("${if (c.change >= 0) "+" else ""}${"%.2f".format(c.change)}%", color = if (c.change >= 0) Green else Red, fontSize = 11.sp)
            }
            Spacer(Modifier.width(8.dp))
            TextButton(onClick = onBuy, contentPadding = PaddingValues(horizontal = 5.dp)) {
                Text(if (open) "EKLE" else "SANAL AL", color = Yellow, fontSize = 10.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

internal fun fetchExchangeRates(): Pair<Double, Double> {
    val url = URL("https://api.frankfurter.app/latest?from=USD&to=TRY,EUR")
    val conn = (url.openConnection() as java.net.HttpURLConnection).apply {
        connectTimeout = 10000
        readTimeout = 10000
        requestMethod = "GET"
    }
    try {
        val body = conn.inputStream.bufferedReader().use { it.readText() }
        val rates = org.json.JSONObject(body).getJSONObject("rates")
        val usdTry = rates.getDouble("TRY")
        val usdEur = rates.getDouble("EUR")
        if (usdTry <= 0 || usdEur <= 0) throw IllegalStateException("Kur verisi geçersiz")
        return Pair(usdTry, usdTry / usdEur)
    } finally { conn.disconnect() }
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
private fun OpportunitiesScreen(coins: List<Coin>, onOpen: (Coin) -> Unit, onBuy: (Coin) -> Unit) {
    val dailyCandidates = remember(coins) {
        val liquid = coins.filter { it.change > 0.0 && it.volume >= 2_000_000.0 }
        (if (liquid.size >= 5) liquid else coins.filter { it.change > 0.0 && it.volume >= 100_000.0 })
            .sortedWith(compareByDescending<Coin> { it.score }.thenByDescending { it.change }.thenByDescending { it.volume })
            .take(5)
    }
    val gainers = remember(coins) { coins.sortedByDescending { it.change }.take(5) }
    val losers = remember(coins) { coins.sortedBy { it.change }.take(5) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("GÜNLÜK BOT ANALİZİ", color = Yellow, fontWeight = FontWeight.Black, fontSize = 18.sp)
        Text("Piyasa verileri 30 saniyede bir yenilenir. Aşağıdaki adaylar otomatik emir değildir.", color = Muted, fontSize = 10.sp)
        Surface(color = Panel, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Text("BUGÜNÜN 5 COİN ADAYI", color = Yellow, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                Text("24 saatlik momentum, işlem hacmi ve fiyat oynaklığına dayalı ön tarama", color = Muted, fontSize = 9.sp)
                if (dailyCandidates.isEmpty()) {
                    Text("Henüz yeterli piyasa verisi yok. Yenileme sonrasında tekrar kontrol et.", color = Muted, fontSize = 11.sp)
                } else {
                    dailyCandidates.forEachIndexed { index, coin ->
                        OpportunityRow(coin = coin, rank = index + 1, scoreLabel = "Tarama ${coin.score}/100", onOpen = { onOpen(coin) }, onBuy = { onBuy(coin) })
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
            Surface(color = Panel, shape = RoundedCornerShape(12.dp), modifier = Modifier.weight(1f)) {
                Column(Modifier.padding(9.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Text("EN ÇOK YÜKSELEN", color = Green, fontWeight = FontWeight.Bold, fontSize = 10.sp)
                    gainers.forEachIndexed { i, c ->
                        Column(Modifier.fillMaxWidth().clickable { onOpen(c) }.padding(vertical = 3.dp)) {
                            Text("${i + 1}. ${c.symbol.removeSuffix("USDT")}", color = White, fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                            Text("+${"%.2f".format(c.change)}%", color = Green, fontSize = 10.sp)
                        }
                        if (i != gainers.lastIndex) Divider(color = Color(0xFF303030))
                    }
                }
            }
            Surface(color = Panel, shape = RoundedCornerShape(12.dp), modifier = Modifier.weight(1f)) {
                Column(Modifier.padding(9.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Text("EN ÇOK DÜŞEN", color = Red, fontWeight = FontWeight.Bold, fontSize = 10.sp)
                    losers.forEachIndexed { i, c ->
                        Column(Modifier.fillMaxWidth().clickable { onOpen(c) }.padding(vertical = 3.dp)) {
                            Text("${i + 1}. ${c.symbol.removeSuffix("USDT")}", color = White, fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                            Text("${"%.2f".format(c.change)}%", color = Red, fontSize = 10.sp)
                        }
                        if (i != losers.lastIndex) Divider(color = Color(0xFF303030))
                    }
                }
            }
        }
        Text("Nasıl hesaplanıyor? Tarama puanı; 24 saatlik fiyat momentumu, USDT işlem hacmi ve günlük değişimin oynaklığını birleştiren basit bir sıralamadır. Haber, RSI, MACD veya emir defteri analizi içermez; kâr garantisi değildir.", color = Muted, fontSize = 9.sp)
        Text("Listelerdeki bir coine dokunarak detay grafiğini açabilirsin. Sanal alım düğmesi yalnızca sanal portföyde işlem yapar.", color = Yellow, fontSize = 9.sp)
    }
}

@Composable
private fun OpportunityRow(coin: Coin, rank: Int, scoreLabel: String, onOpen: () -> Unit, onBuy: () -> Unit) {
    Row(Modifier.fillMaxWidth().background(Color(0xFF202020), RoundedCornerShape(9.dp)).padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("$rank", color = Yellow, fontSize = 12.sp, fontWeight = FontWeight.Black, modifier = Modifier.width(20.dp))
        Column(Modifier.weight(1f).clickable(onClick = onOpen)) {
            Text(coin.symbol.removeSuffix("USDT"), color = White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            Text("$scoreLabel • Hacim $${fmt.format(coin.volume)}", color = Muted, fontSize = 9.sp)
        }
        Column(horizontalAlignment = Alignment.End) {
            Text("$${fmt.format(coin.price)}", color = White, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
            Text("+${"%.2f".format(coin.change)}%", color = Green, fontSize = 10.sp)
        }
        Spacer(Modifier.width(5.dp))
        TextButton(onClick = onBuy, contentPadding = PaddingValues(horizontal = 5.dp)) { Text("SANAL AL", color = Yellow, fontSize = 9.sp, fontWeight = FontWeight.Bold) }
    }
}

@Composable
private fun PortfolioScreen(positions: List<Position>, coins: List<Coin>, cash: Double, equity: Double, totalPnl: Double, onSell: (Position) -> Unit, onCoin: (String) -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("SANAL PORTFÖYÜM", color = Yellow, fontWeight = FontWeight.Black, fontSize = 18.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Metric("TOPLAM DEĞER", "$${fmt.format(equity)}", White, Modifier.weight(1f))
            Metric("TOPLAM K/Z", "${if (totalPnl >= 0) "+" else ""}$${fmt.format(totalPnl)}", if (totalPnl >= 0) Green else Red, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Metric("NAKİT BAKİYE", "$${fmt.format(cash)}", Yellow, Modifier.weight(1f))
            Metric("AÇIK POZİSYON", positions.size.toString(), White, Modifier.weight(1f))
        }
        Text("AÇIK POZİSYONLAR • 3 SÜTUN", color = Yellow, fontWeight = FontWeight.Bold, fontSize = 12.sp)
        if (positions.isEmpty()) Text("Henüz açık pozisyon yok. Piyasa sayfasından SANAL AL ile başlayabilirsin.", color = Muted, fontSize = 12.sp)
        positions.chunked(3).forEach { rowPositions ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                rowPositions.forEach { p ->
                    val price = coins.firstOrNull { it.symbol == p.symbol }?.price ?: p.entry
                    val pnl = (price - p.entry) * p.qty
                    Surface(color = Panel, shape = RoundedCornerShape(10.dp), modifier = Modifier.weight(1f).clickable { onCoin(p.symbol) }) {
                        Column(Modifier.padding(9.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text(p.symbol.removeSuffix("USDT"), color = White, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                            Text("${fmt.format(p.qty)} adet", color = Muted, fontSize = 9.sp, maxLines = 1)
                            Text("${if (pnl >= 0) "+" else ""}$${fmt.format(pnl)}", color = if (pnl >= 0) Green else Red, fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                            Button(onClick = { onSell(p) }, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp), modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Red, contentColor = White)) { Text("SAT", fontSize = 10.sp, fontWeight = FontWeight.Bold) }
                        }
                    }
                }
                repeat(3 - rowPositions.size) { Spacer(Modifier.weight(1f)) }
            }
        }
        Text("Bir coine dokunarak detay ve fiyat grafiğini açabilirsin. Satışlar yalnızca sanal portföyde gerçekleşir.", color = Muted, fontSize = 10.sp)
    }
}

@Composable
private fun CoinDetailScreen(coin: Coin, period: String, candles: List<Candle>, loading: Boolean, error: String, onBack: () -> Unit, onPeriod: (String) -> Unit, onRetry: () -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        TextButton(onClick = onBack) { Text("‹ GERİ", color = Yellow) }
        Text(coin.symbol, color = Yellow, fontSize = 22.sp, fontWeight = FontWeight.Black)
        Text("$${fmt.format(coin.price)} USDT", color = White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Text("24 saat: ${if (coin.change >= 0) "+" else ""}${"%.2f".format(coin.change)}%", color = if (coin.change >= 0) Green else Red, fontSize = 12.sp)
        Text("FİYAT GRAFİĞİ • BINANCE PİYASA VERİSİ", color = Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold)
        val periods = listOf("Günlük", "Haftalık", "Aylık", "3 Aylık", "6 Aylık", "1 Yıllık")
        periods.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                row.forEach { item -> FilterChip(selected = period == item, onClick = { if (period != item) onPeriod(item) }, label = { Text(item, fontSize = 10.sp) }, colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Yellow, selectedLabelColor = Black, labelColor = White)) }
            }
        }
        Surface(color = Panel, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth().height(230.dp)) {
            when {
                loading -> Box(contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Yellow) }
                candles.size < 2 -> Box(contentAlignment = Alignment.Center) { Text(error.ifBlank { "Grafik verisi bulunamadı." }, color = Muted, fontSize = 11.sp) }
                else -> PriceLineChart(candles)
            }
        }
        if (error.isNotBlank()) TextButton(onClick = onRetry) { Text("TEKRAR DENE", color = Yellow) }
        if (candles.isNotEmpty()) {
            val first = candles.first().close; val last = candles.last().close
            val pct = if (first > 0) (last - first) / first * 100 else 0.0
            Text("Dönem değişimi: ${if (pct >= 0) "+" else ""}${"%.2f".format(pct)}%", color = if (pct >= 0) Green else Red, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            Text("${candles.size} fiyat noktası • Geçmiş mum kapanışları", color = Muted, fontSize = 9.sp)
        }
        Text("Kaynak: Binance herkese açık mum (kline) verisi. Grafik yaklaşık piyasa geçmişidir; Paribu işlem fiyatıyla birebir aynı olmayabilir.", color = Muted, fontSize = 9.sp)
    }
}

@Composable
private fun PriceLineChart(candles: List<Candle>) {
    val values = candles.map { it.close }; val minV = values.minOrNull() ?: 0.0; val maxV = values.maxOrNull() ?: 1.0
    Canvas(Modifier.fillMaxSize().padding(14.dp)) {
        val range = (maxV - minV).takeIf { it > 0 } ?: 1.0
        for (i in 0..3) {
            val y = size.height * i / 3f
            drawLine(Color(0xFF343434), Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
        }
        val path = Path()
        values.forEachIndexed { index, value ->
            val x = size.width * index / (values.size - 1).toFloat()
            val y = size.height - ((value - minV) / range * size.height).toFloat()
            if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(path, color = if (values.last() >= values.first()) Green else Red, style = androidx.compose.ui.graphics.drawscope.Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round))
    }
}

internal fun fetchKlines(symbol: String, period: String): List<Candle> {
    val (interval, limit) = when (period) {
        "Haftalık" -> "4h" to 42
        "Aylık" -> "1d" to 30
        "3 Aylık" -> "1d" to 90
        "6 Aylık" -> "3d" to 60
        "1 Yıllık" -> "1w" to 52
        else -> "1h" to 24
    }
    val url = URL("https://data-api.binance.vision/api/v3/klines?symbol=$symbol&interval=$interval&limit=$limit")
    val conn = (url.openConnection() as java.net.HttpURLConnection).apply { connectTimeout = 12000; readTimeout = 12000; requestMethod = "GET" }
    try {
        val arr = JSONArray(conn.inputStream.bufferedReader().use { it.readText() })
        return (0 until arr.length()).map { i -> val row = arr.getJSONArray(i); Candle(row.getString(4).toDouble(), row.getLong(0)) }
    } finally { conn.disconnect() }
}

private fun encodeClosedTrades(items: List<ClosedTrade>): String = JSONArray().apply { items.forEach { put(org.json.JSONObject().put("symbol", it.symbol).put("pnl", it.pnl).put("percent", it.percent).put("closedAt", it.closedAt)) } }.toString()
private fun decodeClosedTrades(raw: String): List<ClosedTrade> = try { val a = JSONArray(raw); (0 until a.length()).map { val o = a.getJSONObject(it); ClosedTrade(o.getString("symbol"), o.getDouble("pnl"), o.getDouble("percent"), o.getLong("closedAt")) } } catch (_: Exception) { emptyList() }

@Composable
private fun SettingsScreen(activity: ComponentActivity) {
    val scope = rememberCoroutineScope()
    var dialogMode by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("Yedekleme dosyası uygulama dışında güvenli şekilde saklanır.") }
    var busy by remember { mutableStateOf(false) }

    val createDocument = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) {
            val pass = password.toCharArray()
            busy = true
            scope.launch {
                try {
                    withContext(Dispatchers.IO) {
                        activity.contentResolver.openOutputStream(uri)?.use { SecureBackup.write(activity, pass, it) }
                            ?: throw IllegalStateException("Yedek dosyası oluşturulamadı.")
                    }
                    status = "Şifreli yedek başarıyla oluşturuldu. Dosyayı güvenli bir yerde sakla."
                } catch (e: Exception) { status = "Yedekleme başarısız: ${e.message ?: "bilinmeyen hata"}" }
                finally { pass.fill('\u0000'); password = ""; confirmPassword = ""; busy = false }
            }
        }
    }
    val openDocument = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val pass = password.toCharArray()
            busy = true
            scope.launch {
                try {
                    withContext(Dispatchers.IO) {
                        activity.contentResolver.openInputStream(uri)?.use { SecureBackup.restore(activity, pass, it) }
                            ?: throw IllegalStateException("Yedek dosyası okunamadı.")
                    }
                    status = "Yedek geri yüklendi. Ekranı yenilemek için uygulamayı kapatıp yeniden aç."
                } catch (e: Exception) { status = "Geri yükleme başarısız. Şifreyi ve dosyayı kontrol et. (${e.message ?: "hata"})" }
                finally { pass.fill('\u0000'); password = ""; confirmPassword = ""; busy = false }
            }
        }
    }

    Column(Modifier.fillMaxSize().padding(top = 12.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("UYGULAMA AYARLARI", color = Yellow, fontWeight = FontWeight.Black, fontSize = 18.sp)
        Surface(color = Panel, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("GÜVENLİ YEDEKLEME", color = Yellow, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                Text("Sanal portföy, bot tercihleri ve Paribu API anahtarları yedeğe dahil edilir. API anahtarları yalnızca şifrelenmiş yedek dosyasının içinde bulunur.", color = White, fontSize = 11.sp)
                Button(enabled = !busy, onClick = { dialogMode = "backup"; password = ""; confirmPassword = "" }, colors = ButtonDefaults.buttonColors(containerColor = Yellow, contentColor = Black), modifier = Modifier.fillMaxWidth()) { Text("ŞİFRELİ YEDEK OLUŞTUR") }
                OutlinedButton(enabled = !busy, onClick = { dialogMode = "restore"; password = ""; confirmPassword = "" }, modifier = Modifier.fillMaxWidth()) { Text("YEDEKTEN GERİ YÜKLE", color = Yellow) }
                Text("Yedekleme şifresini unutma. Bu şifre olmadan dosyanın içeriği geri getirilemez. Şifreyi API Secret Key ile aynı seçme.", color = Color(0xFFFFC857), fontSize = 10.sp)
            }
        }
        Surface(color = Panel, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("GÜVENLİK VE GÜNCELLEME", color = Yellow, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                Text("Paribu anahtarları cihazda Android Keystore ile şifrelenir. Uygulamayı kaldırmak cihazdaki bu anahtarları silebilir; güncelleme öncesinde yedek oluştur.", color = White, fontSize = 11.sp)
                Text("Güncellemelerin eski uygulamanın üzerine kurulabilmesi için paket adı ve APK imzası aynı kalmalıdır. Farklı imzalı APK Android tarafından reddedilir.", color = Muted, fontSize = 10.sp)
            }
        }
        Text(status, color = if (status.contains("başarılı") || status.contains("yüklendi")) Green else Muted, fontSize = 11.sp)
    }

    if (dialogMode.isNotBlank()) {
        val isBackup = dialogMode == "backup"
        AlertDialog(
            onDismissRequest = { dialogMode = ""; password = ""; confirmPassword = "" },
            title = { Text(if (isBackup) "Yedekleme şifresi" else "Yedek şifresini gir") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(if (isBackup) "En az 10 karakterli yeni bir yedekleme şifresi belirle." else "Yedek oluştururken kullandığın şifreyi gir.", fontSize = 12.sp)
                    OutlinedTextField(value = password, onValueChange = { password = it }, label = { Text("Yedekleme şifresi") }, singleLine = true, visualTransformation = PasswordVisualTransformation())
                    if (isBackup) OutlinedTextField(value = confirmPassword, onValueChange = { confirmPassword = it }, label = { Text("Şifreyi tekrar gir") }, singleLine = true, visualTransformation = PasswordVisualTransformation())
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (password.length < 10) status = "Şifre en az 10 karakter olmalı."
                    else if (isBackup && password != confirmPassword) status = "Şifreler eşleşmiyor."
                    else {
                        dialogMode = ""
                        if (isBackup) createDocument.launch("KriptoTradePro_Yedek.ktpbackup")
                        else openDocument.launch(arrayOf("*/*"))
                    }
                }) { Text(if (isBackup) "DOSYA OLUŞTUR" else "DOSYA SEÇ", color = Yellow) }
            },
            dismissButton = { TextButton(onClick = { dialogMode = "" }) { Text("İPTAL") } }
        )
    }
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
