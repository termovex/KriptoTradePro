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
import androidx.core.content.ContextCompat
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
private val fmt = DecimalFormat("#,##0")
private val tlFmt = DecimalFormat("#,##0")
// Keep full precision in editable amount fields; only on-screen display is rounded.
private val inputFmt = DecimalFormat("#,##0.########")

data class Coin(val symbol: String, val price: Double, val change: Double, val volume: Double, val score: Int)
data class Position(val symbol: String, val entry: Double, val qty: Double, val openedAt: Long)
data class ClosedTrade(val symbol: String, val pnl: Double, val percent: Double, val closedAt: Long)
data class Candle(val open: Double, val high: Double, val low: Double, val close: Double, val time: Long)
data class MultiPeriodCandidate(val coin: Coin, val week: Double, val month: Double, val threeMonths: Double, val sixMonths: Double, val scoreWeek: Int, val scoreMonth: Int, val scoreThreeMonths: Int, val scoreSixMonths: Int)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("paper", MODE_PRIVATE)
        if (!prefs.contains("bg_initial_cash")) prefs.edit().putFloat("bg_initial_cash", 10000f).apply()
        if (!prefs.contains("bot_autostart")) prefs.edit().putBoolean("bot_autostart", true).apply()
        if (prefs.getBoolean("bot_autostart", true)) {
            val botIntent = Intent(this, MarketMonitorService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) ContextCompat.startForegroundService(this, botIntent) else startService(botIntent)
        }
        setContent {
            var initialCapital by remember { mutableDoubleStateOf(prefs.getFloat("bg_initial_cash", 10000f).toDouble()) }
            var coins by remember { mutableStateOf<List<Coin>>(emptyList()) }
            var positions by remember { mutableStateOf(decodePositions(prefs.getString("bg_positions", "[]") ?: "[]")) }
            var history by remember { mutableStateOf<List<ClosedTrade>>(emptyList()) }
            var cash by remember { mutableDoubleStateOf(prefs.getFloat("bg_cash", 10000f).toDouble()) }
            var running by remember { mutableStateOf(prefs.getBoolean("bot_autostart", true) || prefs.getBoolean("bot_active", false)) }
            var loading by remember { mutableStateOf(false) }
            var message by remember { mutableStateOf("Piyasa verisi bekleniyor…") }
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

            MaterialTheme(colorScheme = darkColorScheme(background = Black, surface = Panel, primary = Yellow, onBackground = White, onSurface = White)) {
                Column(Modifier.fillMaxSize().background(Black).padding(16.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("KRİPTO TRADE PRO", color = Yellow, fontWeight = FontWeight.Black, fontSize = 18.sp, maxLines = 1)
                            Text("PAPER TRADING • SANAL PORTFÖY", color = Muted, fontSize = 9.sp, letterSpacing = 0.5.sp, maxLines = 1)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            TextButton(onClick = { section = "Ayarlar"; selectedCoin = null }, contentPadding = PaddingValues(horizontal = 5.dp, vertical = 2.dp)) {
                                Text("⚙", color = Yellow, fontWeight = FontWeight.Black, fontSize = 19.sp)
                            }
                            Surface(color = if (running) Color(0xFF173528) else Color(0xFF3A2525), shape = RoundedCornerShape(20.dp)) {
                                Text(if (running) "● BOT AKTİF" else "BOT PASİF", color = if (running) Green else Red, modifier = Modifier.padding(horizontal = 7.dp, vertical = 7.dp), fontSize = 8.sp, fontWeight = FontWeight.Bold)
                            }
                            Button(
                                onClick = {
                                    if (running) {
                                        stopService(Intent(this@MainActivity, MarketMonitorService::class.java))
                                        prefs.edit().putBoolean("bot_active", false).putBoolean("bot_autostart", false).apply()
                                        running = false
                                    } else {
                                        val intent = Intent(this@MainActivity, MarketMonitorService::class.java)
                                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) ContextCompat.startForegroundService(this@MainActivity, intent) else startService(intent)
                                        prefs.edit().putBoolean("bot_autostart", true).apply()
                                        running = true
                                    }
                                },
                                modifier = Modifier.height(32.dp),
                                contentPadding = PaddingValues(horizontal = 9.dp, vertical = 0.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = Yellow, contentColor = Black),
                                shape = RoundedCornerShape(7.dp)
                            ) { Text(if (running) "BOTU DURDUR" else "BOT ÇALIŞTIR", fontSize = 9.sp, fontWeight = FontWeight.Black, maxLines = 1) }
                        }
                    }
                    Spacer(Modifier.height(5.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                        Button(onClick = { section = "Alım-Satım"; selectedCoin = null }, modifier = Modifier.width(58.dp).height(29.dp), contentPadding = PaddingValues(0.dp), colors = ButtonDefaults.buttonColors(containerColor = Green, contentColor = Black), shape = RoundedCornerShape(7.dp)) { Text("ALIM", fontSize = 10.sp, fontWeight = FontWeight.Black) }
                        Spacer(Modifier.width(5.dp))
                        Button(onClick = { section = "Alım-Satım"; selectedCoin = null }, modifier = Modifier.width(58.dp).height(29.dp), contentPadding = PaddingValues(0.dp), colors = ButtonDefaults.buttonColors(containerColor = Red, contentColor = White), shape = RoundedCornerShape(7.dp)) { Text("SATIM", fontSize = 10.sp, fontWeight = FontWeight.Black) }
                    }
                    Spacer(Modifier.height(6.dp))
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
                        listOf("Piyasa", "Fırsatlar", "Hesap", "Paribu Portföy", "Ayarlar").forEach { item ->
                            FilterChip(selected = section == item, onClick = { section = item; selectedCoin = null }, label = { Text(item, fontSize = 11.sp) },
                                colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Yellow, selectedLabelColor = Black, labelColor = White))
                        }
                    }
                    if (selectedCoin != null && section == "Piyasa") {
                        CoinDetailScreen(
                            coin = selectedCoin!!, period = chartPeriod, candles = chartCandles,
                            loading = chartLoading, error = chartError,
                            onBack = { selectedCoin = null }, onBuy = { buyingCoin = selectedCoin; buyAmountText = "100"; tradeMessage = "" },
                            onSell = { val pos = positions.firstOrNull { it.symbol == selectedCoin!!.symbol }; if (pos != null) { sellingPosition = pos; sellAmountText = inputFmt.format(pos.qty).replace(",", ""); tradeMessage = "" } else tradeMessage = "Bu coin için açık sanal pozisyon bulunmuyor." }, onPeriod = { period ->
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
                    } else if (section == "Alım-Satım") {
                        TradeScreen(coins = coins, positions = positions, onBuy = { c -> buyingCoin = c; buyAmountText = "100"; tradeMessage = "" }, onSell = { p -> sellingPosition = p; sellAmountText = inputFmt.format(p.qty).replace(",", ""); tradeMessage = "" }, onOpen = { c ->
                            selectedCoin = c; section = "Piyasa"; chartPeriod = "Günlük"; chartCandles = emptyList(); chartLoading = true; chartError = ""
                            uiScope.launch { try { chartCandles = withContext(Dispatchers.IO) { fetchKlines(c.symbol, "Günlük") } } catch (e: Exception) { chartError = "Grafik verisi alınamadı." } finally { chartLoading = false } }
                        })
                    } else if (section == "Hesap") {
                        AccountScreen(initialCapital, cash, equity, totalPnl, positions, decodeClosedTrades(prefs.getString("bg_closed_trades", "[]") ?: "[]"))
                    } else if (section == "Paribu Portföy") {
                        ParibuPortfolioScreen(this@MainActivity)
                    } else if (section == "Ayarlar") {
                        SettingsScreen(this@MainActivity, initialCapital, cash, onSaveVirtualBalances = { total, available ->
                            initialCapital = total; cash = available
                            prefs.edit().putFloat("bg_initial_cash", total.toFloat()).putFloat("bg_cash", available.toFloat()).apply()
                        })
                    } else {
                        PortfolioPreview(positions = positions, coins = coins, cash = cash, equity = equity, totalPnl = totalPnl,
                            onSell = { p -> sellingPosition = p; sellAmountText = inputFmt.format(p.qty).replace(",", ""); tradeMessage = "" },
                            onCoin = { symbol ->
                                val c = coins.firstOrNull { it.symbol == symbol } ?: Coin(symbol, positions.first { it.symbol == symbol }.entry, 0.0, 0.0, 0)
                                selectedCoin = c; chartPeriod = "Günlük"; chartCandles = emptyList(); chartLoading = true; chartError = ""
                                uiScope.launch { try { chartCandles = withContext(Dispatchers.IO) { fetchKlines(symbol, "Günlük") } } catch (e: Exception) { chartError = "Grafik verisi alınamadı." } finally { chartLoading = false } }
                            })
                        Spacer(Modifier.height(16.dp))
                        Text("TÜM COİNLER", color = Yellow, fontWeight = FontWeight.Black, fontSize = 18.sp, modifier = Modifier.padding(top = 12.dp, bottom = 8.dp))
                        OutlinedTextField(
                            value = search,
                            onValueChange = { search = it },
                            modifier = Modifier.fillMaxWidth(),
                            placeholder = { Text("Coin ara: BTC, ETH, SOL…", color = Muted) },
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = Yellow, unfocusedBorderColor = Color.DarkGray,
                                focusedTextColor = White, unfocusedTextColor = White, cursorColor = Yellow
                            )
                        )
                        Text("${visible.size} coin listeleniyor • Hacme göre sıralı", color = Muted, fontSize = 10.sp, modifier = Modifier.padding(top = 6.dp))
                        LazyColumn(
                            Modifier.weight(1f).fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(7.dp),
                            contentPadding = PaddingValues(vertical = 8.dp)
                        ) {
                            items(visible.sortedByDescending { it.volume }) { c ->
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
private fun TradeScreen(coins: List<Coin>, positions: List<Position>, onBuy: (Coin) -> Unit, onSell: (Position) -> Unit, onOpen: (Coin) -> Unit) {
    var query by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize()) {
        Text("ALIM-SATIM", color = Yellow, fontWeight = FontWeight.Black, fontSize = 20.sp)
        Text("Sanal işlemler • Gerçek emir gönderilmez", color = Muted, fontSize = 11.sp)
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(value = query, onValueChange = { query = it }, modifier = Modifier.fillMaxWidth(), placeholder = { Text("Coin ara…") }, singleLine = true)
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp), contentPadding = PaddingValues(vertical = 8.dp)) {
            items(coins.filter { it.symbol.contains(query.trim().uppercase()) }.sortedByDescending { it.volume }) { coin ->
                val position = positions.firstOrNull { it.symbol == coin.symbol }
                Surface(color = Panel, shape = RoundedCornerShape(9.dp)) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f).clickable { onOpen(coin) }, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(coin.symbol, color = White, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                            Text("$${fmt.format(coin.price)}", color = White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                            Text("${if (coin.change >= 0) "+" else ""}${"%.0f".format(coin.change)}%", color = if (coin.change >= 0) Green else Red, fontSize = 9.sp)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                            Button(onClick = { onBuy(coin) }, modifier = Modifier.width(56.dp).height(29.dp), colors = ButtonDefaults.buttonColors(containerColor = Green, contentColor = Black), contentPadding = PaddingValues(0.dp), shape = RoundedCornerShape(6.dp)) { Text("ALIM", fontSize = 9.sp, fontWeight = FontWeight.Black) }
                            Button(onClick = { if (position != null) onSell(position) }, enabled = position != null, modifier = Modifier.width(56.dp).height(29.dp), colors = ButtonDefaults.buttonColors(containerColor = Red, contentColor = White, disabledContainerColor = Color(0xFF333333)), contentPadding = PaddingValues(0.dp), shape = RoundedCornerShape(6.dp)) { Text("SATIM", fontSize = 9.sp, fontWeight = FontWeight.Black) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AccountScreen(initialCapital: Double, cash: Double, equity: Double, totalPnl: Double, positions: List<Position>, history: List<ClosedTrade>) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("HESABIM", color = Yellow, fontWeight = FontWeight.Black, fontSize = 20.sp)
        Text("Sanal hesap özeti ve işlem geçmişi", color = Muted, fontSize = 11.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Metric("SANAL TOPLAM", "$${fmt.format(initialCapital)}", White, Modifier.weight(1f))
            Metric("GÜNCEL DEĞER", "$${fmt.format(equity)}", Yellow, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Metric("KULLANILABİLİR", "$${fmt.format(cash)}", Yellow, Modifier.weight(1f))
            Metric("TOPLAM K/Z", "${if (totalPnl >= 0) "+" else ""}$${fmt.format(totalPnl)}", if (totalPnl >= 0) Green else Red, Modifier.weight(1f))
        }
        Surface(color = Panel, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text("HESAP DURUMU", color = Yellow, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                Text("Açık pozisyon: ${positions.size}", color = White, fontSize = 12.sp)
                Text("Gerçekleşmiş işlem: ${history.size}", color = White, fontSize = 12.sp)
                Text("Bu sayfadaki tüm tutarlar sanaldır; gerçek hesap veya cüzdan bakiyesini temsil etmez.", color = Muted, fontSize = 10.sp)
            }
        }
        Text("SON İŞLEMLER", color = Yellow, fontWeight = FontWeight.Black, fontSize = 16.sp)
        if (history.isEmpty()) Text("Henüz kapanmış sanal işlem bulunmuyor.", color = Muted, fontSize = 11.sp)
        history.sortedByDescending { it.closedAt }.take(30).forEach { trade ->
            Surface(color = Panel, shape = RoundedCornerShape(9.dp), modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.fillMaxWidth().padding(10.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column {
                        Text(trade.symbol, color = White, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        Text(java.text.SimpleDateFormat("dd.MM.yyyy HH:mm", java.util.Locale.getDefault()).format(java.util.Date(trade.closedAt)), color = Muted, fontSize = 9.sp)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text("${if (trade.pnl >= 0) "+" else ""}$${fmt.format(trade.pnl)}", color = if (trade.pnl >= 0) Green else Red, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        Text("${if (trade.percent >= 0) "+" else ""}${"%.0f".format(trade.percent)}%", color = Muted, fontSize = 10.sp)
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
                Text("${if (c.change >= 0) "+" else ""}${"%.0f".format(c.change)}%", color = if (c.change >= 0) Green else Red, fontSize = 11.sp)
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
    var scanResults by remember { mutableStateOf<List<MultiPeriodCandidate>>(emptyList()) }
    var scanning by remember { mutableStateOf(false) }
    var scanMessage by remember { mutableStateOf("İlk çok zamanlı tarama hazırlanıyor…") }
    var selectedHorizon by remember { mutableStateOf("1 HAFTA") }
    var lastScan by remember { mutableStateOf("") }
    val scanScope = rememberCoroutineScope()

    fun startScan() {
        if (scanning || coins.isEmpty()) return
        scanning = true
        scanMessage = "Likiditesi yüksek coinler 1 hafta, 1 ay, 3 ay ve 6 ay için inceleniyor…"
        scanScope.launch {
            try {
                val result = withContext(Dispatchers.IO) { scanMultiPeriodCandidates(coins) }
                scanResults = result
                lastScan = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.getDefault()).format(java.util.Date())
                scanMessage = if (result.isEmpty()) "Uygun koşulları sağlayan aday bulunamadı. Bir sonraki tarama beklenecek." else "${result.size} coin çoklu zaman diliminde analiz edildi."
            } catch (e: Exception) {
                scanMessage = "Tarama tamamlanamadı: ${e.message ?: "bağlantı hatası"}"
            } finally { scanning = false }
        }
    }

    LaunchedEffect(coins.size) {
        if (coins.isNotEmpty() && scanResults.isEmpty() && !scanning) startScan()
    }
    LaunchedEffect(coins.size) {
        while (true) {
            delay(600_000)
            if (coins.isNotEmpty() && !scanning) startScan()
        }
    }

    val gainers = remember(coins) { coins.sortedByDescending { it.change }.take(5) }
    val losers = remember(coins) { coins.sortedBy { it.change }.take(5) }
    val horizonResults = remember(scanResults, selectedHorizon) {
        scanResults.mapNotNull { item ->
            val pair = when (selectedHorizon) {
                "1 HAFTA" -> item.week to item.scoreWeek
                "1 AY" -> item.month to item.scoreMonth
                "3 AY" -> item.threeMonths to item.scoreThreeMonths
                else -> item.sixMonths to item.scoreSixMonths
            }
            if (pair.first > 0.0 && pair.second >= 48) Triple(item.coin, pair.first, pair.second) else null
        }.sortedWith(compareByDescending<Triple<Coin, Double, Int>> { it.third }.thenByDescending { it.second }).take(8)
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("ÇOKLU VADE BOT ANALİZİ", color = Yellow, fontWeight = FontWeight.Black, fontSize = 18.sp)
        Text("Bot, yüksek hacimli coinleri 1 haftalık, 1 aylık, 3 aylık ve 6 aylık fiyat geçmişiyle tarar. Tarama yaklaşık 10 dakikada bir yenilenir.", color = Muted, fontSize = 10.sp)
        Surface(color = Panel, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("ALIM İÇİN İNCELENEN COİNLER", color = Yellow, fontWeight = FontWeight.Black, fontSize = 14.sp)
                    TextButton(onClick = { startScan() }, enabled = !scanning && coins.isNotEmpty(), contentPadding = PaddingValues(horizontal = 7.dp)) {
                        Text(if (scanning) "TARANIYOR…" else "YENİLE", color = Yellow, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    }
                }
                Text(scanMessage, color = Muted, fontSize = 10.sp)
                if (lastScan.isNotBlank()) Text("Son tarama: $lastScan", color = Muted, fontSize = 9.sp)
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("1 HAFTA", "1 AY", "3 AY", "6 AY").forEach { horizon ->
                        FilterChip(selected = selectedHorizon == horizon, onClick = { selectedHorizon = horizon }, label = { Text(horizon, fontSize = 10.sp, fontWeight = FontWeight.Bold) }, colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Yellow, selectedLabelColor = Black, labelColor = White))
                    }
                }
                if (horizonResults.isEmpty()) {
                    Text("Bu vade için şu anda pozitif trend ve yeterli puan koşullarını sağlayan coin yok. Bu, alım fırsatı olmadığı anlamına gelebilir.", color = Muted, fontSize = 11.sp)
                } else {
                    horizonResults.forEachIndexed { index, item ->
                        val (coin, change, score) = item
                        Row(Modifier.fillMaxWidth().background(Color(0xFF202020), RoundedCornerShape(9.dp)).clickable { onOpen(coin) }.padding(9.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("${index + 1}", color = Yellow, fontWeight = FontWeight.Black, fontSize = 13.sp, modifier = Modifier.width(22.dp))
                            Column(Modifier.weight(1f)) {
                                Text(coin.symbol.removeSuffix("USDT"), color = White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                Text("Trend puanı $score/100 • ${selectedHorizon.lowercase()}", color = Muted, fontSize = 9.sp)
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text("+${"%.0f".format(change)}%", color = Green, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                Text("$${fmt.format(coin.price)}", color = White, fontSize = 9.sp)
                            }
                        }
                    }
                }
                Text("Puan; ilgili vadedeki fiyat getirisi, EMA20/EMA50 trend yönü ve diğer vadelerdeki trend uyumuyla hesaplanır. Bu bir teknik taramadır; gelecekteki kârı öngörmez veya garanti etmez.", color = Muted, fontSize = 9.sp)
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
            Surface(color = Panel, shape = RoundedCornerShape(12.dp), modifier = Modifier.weight(1f)) {
                Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("EN ÇOK YÜKSELEN", color = Green, fontWeight = FontWeight.Black, fontSize = 14.sp)
                    gainers.forEachIndexed { i, c ->
                        Column(Modifier.fillMaxWidth().clickable { onOpen(c) }.padding(vertical = 3.dp)) {
                            Text("${i + 1}. ${c.symbol.removeSuffix("USDT")}", color = White, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                            Text("+${"%.0f".format(c.change)}%", color = Green, fontSize = 10.sp)
                        }
                        if (i != gainers.lastIndex) Divider(color = Color(0xFF303030))
                    }
                }
            }
            Surface(color = Panel, shape = RoundedCornerShape(12.dp), modifier = Modifier.weight(1f)) {
                Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("EN ÇOK DÜŞEN", color = Red, fontWeight = FontWeight.Black, fontSize = 14.sp)
                    losers.forEachIndexed { i, c ->
                        Column(Modifier.fillMaxWidth().clickable { onOpen(c) }.padding(vertical = 3.dp)) {
                            Text("${i + 1}. ${c.symbol.removeSuffix("USDT")}", color = White, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                            Text("${"%.0f".format(c.change)}%", color = Red, fontSize = 10.sp)
                        }
                        if (i != losers.lastIndex) Divider(color = Color(0xFF303030))
                    }
                }
            }
        }
        Text("Coin adına dokunarak detay grafiğini açabilirsin. SANAL AL işlemi gerçek emir göndermez; yalnızca sanal portföyü etkiler.", color = Yellow, fontSize = 9.sp)
    }
}

private fun scanMultiPeriodCandidates(coins: List<Coin>): List<MultiPeriodCandidate> {
    val universe = coins.asSequence()
        .filter { it.volume >= 1_000_000.0 }
        .sortedByDescending { it.volume }
        .take(18)
        .toList()
    val found = mutableListOf<MultiPeriodCandidate>()
    for (coin in universe) {
        try {
            val url = URL("https://data-api.binance.vision/api/v3/klines?symbol=${coin.symbol}&interval=1d&limit=180")
            val conn = (url.openConnection() as java.net.HttpURLConnection).apply { connectTimeout = 7000; readTimeout = 7000; requestMethod = "GET" }
            val candles = try {
                val arr = JSONArray(conn.inputStream.bufferedReader().use { it.readText() })
                (0 until arr.length()).map { arr.getJSONArray(it).getString(4).toDouble() }
            } finally { conn.disconnect() }
            if (candles.size < 60) continue
            fun change(days: Int): Double {
                val index = (candles.size - 1 - days).coerceAtLeast(0)
                return (candles.last() / candles[index] - 1.0) * 100.0
            }
            val week = change(7); val month = change(30); val three = change(90); val six = change(180)
            fun score(days: Int, ret: Double, other: List<Double>): Int {
                val subset = candles.takeLast(min(candles.size, days.coerceAtLeast(20)))
                val ema20 = calculateEma(subset, 20).last()
                val ema50 = calculateEma(subset, 50).last()
                val trend = (if (candles.last() > ema20) 20 else 0) + (if (ema20 > ema50) 15 else 0)
                val momentum = ((ret + 10.0) / 30.0 * 45.0).toInt().coerceIn(0, 45)
                val confirmation = if (other.count { it > 0 } >= 2) 20 else if (other.count { it > 0 } == 1) 10 else 0
                return (momentum + trend + confirmation).coerceIn(0, 100)
            }
            val candidate = MultiPeriodCandidate(coin, week, month, three, six,
                score(30, week, listOf(month, three, six)),
                score(60, month, listOf(week, three, six)),
                score(120, three, listOf(week, month, six)),
                score(180, six, listOf(week, month, three)))
            found.add(candidate)
        } catch (_: Exception) { }
    }
    return found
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
            Text("+${"%.0f".format(coin.change)}%", color = Green, fontSize = 10.sp)
        }
        Spacer(Modifier.width(5.dp))
        TextButton(onClick = onBuy, contentPadding = PaddingValues(horizontal = 5.dp)) { Text("SANAL AL", color = Yellow, fontSize = 9.sp, fontWeight = FontWeight.Bold) }
    }
}

@Composable
private fun PortfolioPreview(positions: List<Position>, coins: List<Coin>, cash: Double, equity: Double, totalPnl: Double, onSell: (Position) -> Unit, onCoin: (String) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 7.dp, bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("PORTFÖYÜM", color = Yellow, fontWeight = FontWeight.Black, fontSize = 15.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Metric("TOPLAM", "$${fmt.format(equity)}", White, Modifier.weight(1f))
            Metric("KULLANILABİLİR", "$${fmt.format(cash)}", Yellow, Modifier.weight(1f))
            Metric("K/Z", "${if (totalPnl >= 0) "+" else ""}$${fmt.format(totalPnl)}", if (totalPnl >= 0) Green else Red, Modifier.weight(1f))
        }
        Text("AÇIK POZİSYONLAR", color = Yellow, fontWeight = FontWeight.Black, fontSize = 18.sp)
        if (positions.isEmpty()) Text("Henüz açık pozisyon yok.", color = Muted, fontSize = 10.sp)
        else {
            positions.take(9).chunked(3).forEach { rowPositions ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    rowPositions.forEach { p ->
                        val price = coins.firstOrNull { it.symbol == p.symbol }?.price ?: p.entry
                        val pnl = (price - p.entry) * p.qty
                        Surface(color = Panel, shape = RoundedCornerShape(8.dp), modifier = Modifier.weight(1f).clickable { onCoin(p.symbol) }) {
                            Column(Modifier.padding(7.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(p.symbol.removeSuffix("USDT"), color = White, fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                                Text("${if (pnl >= 0) "+" else ""}$${fmt.format(pnl)}", color = if (pnl >= 0) Green else Red, fontSize = 9.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                                Button(onClick = { onSell(p) }, modifier = Modifier.fillMaxWidth().height(23.dp), contentPadding = PaddingValues(0.dp), colors = ButtonDefaults.buttonColors(containerColor = Red, contentColor = White), shape = RoundedCornerShape(5.dp)) { Text("SAT", fontSize = 8.sp, fontWeight = FontWeight.Bold) }
                            }
                        }
                    }
                    repeat(3 - rowPositions.size) { Spacer(Modifier.weight(1f)) }
                }
            }
            if (positions.size > 9) Text("+ ${positions.size - 9} açık pozisyon daha • Hesap sayfasında tümünü görebilirsin.", color = Muted, fontSize = 9.sp)
        }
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
        Text("AÇIK POZİSYONLAR • 3 SÜTUN", color = Yellow, fontWeight = FontWeight.Black, fontSize = 17.sp)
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
private fun CoinDetailScreen(coin: Coin, period: String, candles: List<Candle>, loading: Boolean, error: String, onBack: () -> Unit, onBuy: () -> Unit, onSell: () -> Unit, onPeriod: (String) -> Unit, onRetry: () -> Unit) {
    var ema20On by remember { mutableStateOf(false) }
    var ema50On by remember { mutableStateOf(false) }
    var bandsOn by remember { mutableStateOf(false) }
    var rsiOn by remember { mutableStateOf(false) }
    var macdOn by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("‹ TÜM COİNLER", color = Yellow) }
            Text("GRAFİK ANALİZİ", color = Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold)
        }
        Text(coin.symbol, color = Yellow, fontSize = 22.sp, fontWeight = FontWeight.Black)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("$${fmt.format(coin.price)} USDT", color = White, fontSize = 19.sp, fontWeight = FontWeight.Bold)
            Text("24s ${if (coin.change >= 0) "+" else ""}${"%.0f".format(coin.change)}%", color = if (coin.change >= 0) Green else Red, fontSize = 12.sp)
        }
        val periods = listOf("Günlük", "Haftalık", "Aylık", "3 Aylık", "6 Aylık", "1 Yıllık")
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            periods.forEach { item -> FilterChip(selected = period == item, onClick = { if (period != item) onPeriod(item) }, label = { Text(item, fontSize = 10.sp) }, colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Yellow, selectedLabelColor = Black, labelColor = White)) }
        }
        Text("TEKNİK GÖSTERGELER", color = Muted, fontSize = 9.sp, fontWeight = FontWeight.Bold)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                listOf("EMA 20" to ema20On, "EMA 50" to ema50On, "BOLLINGER" to bandsOn, "RSI" to rsiOn, "MACD" to macdOn).forEach { (label, active) ->
                    FilterChip(selected = active, onClick = { when(label) { "EMA 20" -> ema20On = !ema20On; "EMA 50" -> ema50On = !ema50On; "BOLLINGER" -> bandsOn = !bandsOn; "RSI" -> rsiOn = !rsiOn; "MACD" -> macdOn = !macdOn } }, label = { Text(label, fontSize = 9.sp) }, colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Yellow, selectedLabelColor = Black, labelColor = White))
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Button(onClick = onBuy, modifier = Modifier.width(39.dp).height(23.dp), contentPadding = PaddingValues(0.dp), colors = ButtonDefaults.buttonColors(containerColor = Green, contentColor = Black), shape = RoundedCornerShape(5.dp)) { Text("AL", fontSize = 8.sp, fontWeight = FontWeight.Black) }
                Button(onClick = onSell, modifier = Modifier.width(39.dp).height(23.dp), contentPadding = PaddingValues(0.dp), colors = ButtonDefaults.buttonColors(containerColor = Red, contentColor = White), shape = RoundedCornerShape(5.dp)) { Text("SAT", fontSize = 8.sp, fontWeight = FontWeight.Black) }
            }
        }
        if (loading) {
            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Yellow) }
        } else if (candles.size < 2) {
            Column(Modifier.fillMaxWidth().weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Text(error.ifBlank { "Grafik verisi bulunamadı." }, color = Muted, fontSize = 11.sp)
                TextButton(onClick = onRetry) { Text("TEKRAR DENE", color = Yellow) }
            }
        } else {
            val closes = candles.map { it.close }
            val ema20 = calculateEma(closes, 20)
            val ema50 = calculateEma(closes, 50)
            val bands = calculateBollinger(closes, 20)
            val rsi = calculateRsi(closes, 14)
            val macd = calculateMacd(closes)
            val first = closes.first(); val last = closes.last()
            val pct = if (first > 0) (last - first) / first * 100 else 0.0
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("${candles.size} mum", color = Muted, fontSize = 9.sp)
                Text("Dönem: ${if (pct >= 0) "+" else ""}${"%.0f".format(pct)}%", color = if (pct >= 0) Green else Red, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
            Surface(color = Panel, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth().weight(if (rsiOn || macdOn) 0.62f else 1f)) {
                Column(Modifier.fillMaxSize().padding(8.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("FİYAT (USDT)", color = Muted, fontSize = 9.sp)
                        Text("${fmt.format(closes.last())}", color = Yellow, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    }
                    Row(Modifier.fillMaxWidth().weight(1f)) {
                        Column(Modifier.width(58.dp).fillMaxHeight(), verticalArrangement = Arrangement.SpaceBetween) {
                            val lo = closes.minOrNull() ?: 0.0; val hi = closes.maxOrNull() ?: 1.0
                            (0..4).forEach { i -> Text(fmt.format(hi - (hi-lo)*i/4.0), color = Muted, fontSize = 8.sp, maxLines = 1) }
                        }
                        Box(Modifier.weight(1f).fillMaxHeight()) { PriceLineChart(candles, if (ema20On) ema20 else null, if (ema50On) ema50 else null, if (bandsOn) bands.first else null, if (bandsOn) bands.second else null) }
                    }
                    Row(Modifier.fillMaxWidth().padding(start = 58.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(formatChartTime(candles.first().time), color = Muted, fontSize = 8.sp)
                        Text(formatChartTime(candles[candles.size/2].time), color = Muted, fontSize = 8.sp)
                        Text(formatChartTime(candles.last().time), color = Muted, fontSize = 8.sp)
                    }
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Mum", color = Green, fontSize = 8.sp)
                        if (ema20On) Text("EMA20", color = Color(0xFF42A5F5), fontSize = 8.sp)
                        if (ema50On) Text("EMA50", color = Color(0xFFFFA726), fontSize = 8.sp)
                        if (bandsOn) Text("Bollinger Üst/Alt", color = Color(0xFFCE93D8), fontSize = 8.sp)
                    }
                }
            }
            if (rsiOn) IndicatorPanel("RSI (14)", rsi, 0.0, 100.0, Color(0xFF42A5F5), "30 / 70")
            if (macdOn) IndicatorPanel("MACD (12, 26, 9)", macd.first, null, null, Color(0xFFFFA726), "MACD / Sinyal", macd.second)
        }
        Text("Kaynak: Binance herkese açık mum verisi. Göstergeler seçilen dönem mumlarından hesaplanır; yatırım tavsiyesi değildir.", color = Muted, fontSize = 8.sp)
    }
}

@Composable
private fun PriceLineChart(candles: List<Candle>, ema20: List<Double>?, ema50: List<Double>?, upper: List<Double>?, lower: List<Double>?) {
    val values = candles.flatMap { listOf(it.high, it.low) } + (ema20 ?: emptyList()) + (ema50 ?: emptyList()) + (upper ?: emptyList()) + (lower ?: emptyList())
    val minV = values.minOrNull() ?: 0.0; val maxV = values.maxOrNull() ?: 1.0
    Canvas(Modifier.fillMaxSize().padding(horizontal = 3.dp, vertical = 5.dp)) {
        val range = (maxV - minV).takeIf { it > 0 } ?: 1.0
        for (i in 0..4) { val y = size.height * i / 4f; drawLine(Color(0xFF343434), Offset(0f,y), Offset(size.width,y), 1f) }
        fun drawSeries(series: List<Double>, color: Color, width: Float) {
            if (series.size < 2) return
            val path = Path()
            series.forEachIndexed { index, value -> val x = size.width * index / (series.size-1).toFloat(); val y = size.height - ((value-minV)/range*size.height).toFloat(); if(index==0) path.moveTo(x,y) else path.lineTo(x,y) }
            drawPath(path, color, style = androidx.compose.ui.graphics.drawscope.Stroke(width = width))
        }
        if (upper != null) drawSeries(upper, Color(0xFFCE93D8), 1.2.dp.toPx())
        if (lower != null) drawSeries(lower, Color(0xFFCE93D8), 1.2.dp.toPx())
        val candleWidth = (size.width / candles.size * 0.62f).coerceAtLeast(1.5f)
        candles.forEachIndexed { index, candle ->
            val x = size.width * index / (candles.size - 1).coerceAtLeast(1).toFloat()
            fun y(v: Double) = size.height - ((v-minV)/range*size.height).toFloat()
            val color = if (candle.close >= candle.open) Green else Red
            drawLine(color, Offset(x,y(candle.high)), Offset(x,y(candle.low)), 1.dp.toPx())
            val top = min(y(candle.open), y(candle.close)); val bottom = max(y(candle.open), y(candle.close))
            drawRect(color, topLeft = Offset(x-candleWidth/2, top), size = androidx.compose.ui.geometry.Size(candleWidth, (bottom-top).coerceAtLeast(1.5f)))
        }
        if (ema20 != null) drawSeries(ema20, Color(0xFF42A5F5), 1.5.dp.toPx())
        if (ema50 != null) drawSeries(ema50, Color(0xFFFFA726), 1.5.dp.toPx())
    }
}

@Composable
private fun IndicatorPanel(title: String, values: List<Double>, min: Double?, max: Double?, color: Color, legend: String, secondary: List<Double>? = null) {
    if (values.isEmpty()) return
    val combined = values + (secondary ?: emptyList())
    val lo = min ?: (combined.minOrNull() ?: 0.0); val hi = max ?: (combined.maxOrNull() ?: 1.0)
    Surface(color = Panel, shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth().height(88.dp)) {
        Column(Modifier.padding(horizontal = 9.dp, vertical = 5.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(title, color = White, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                Text("${fmt.format(values.last())} • $legend", color = color, fontSize = 8.sp)
            }
            Canvas(Modifier.fillMaxWidth().weight(1f)) {
                val range = (hi-lo).takeIf { it > 0 } ?: 1.0
                if (min != null && max != null) { listOf(30.0,50.0,70.0).forEach { v -> val y=size.height-(v-lo)/range*size.height; drawLine(Color.DarkGray,Offset(0f,y.toFloat()),Offset(size.width,y.toFloat()),1f) } }
                fun line(series: List<Double>, stroke: Color) { val path=Path(); series.forEachIndexed { i,v -> val x=size.width*i/(series.size-1).coerceAtLeast(1).toFloat(); val y=size.height-((v-lo)/range*size.height).toFloat(); if(i==0) path.moveTo(x,y) else path.lineTo(x,y) }; drawPath(path,stroke,style=androidx.compose.ui.graphics.drawscope.Stroke(width=2.dp.toPx())) }; line(values,color); secondary?.let { line(it, Color(0xFF42A5F5)) }
            }
        }
    }
}

private fun calculateEma(values: List<Double>, period: Int): List<Double> {
    if (values.isEmpty()) return emptyList(); val alpha=2.0/(period+1); var current=values.first()
    return values.map { value -> current=alpha*value+(1-alpha)*current; current }
}
private fun calculateBollinger(values: List<Double>, period: Int): Pair<List<Double>,List<Double>> {
    val upper=mutableListOf<Double>(); val lower=mutableListOf<Double>()
    values.indices.forEach { i -> val window=values.subList(max(0,i-period+1),i+1); val avg=window.average(); val sd=kotlin.math.sqrt(window.map { (it-avg)*(it-avg) }.average()); upper.add(avg+2*sd); lower.add(avg-2*sd) }
    return upper to lower
}
private fun calculateRsi(values: List<Double>, period: Int): List<Double> {
    if(values.isEmpty()) return emptyList(); return values.indices.map { i -> val from=max(1,i-period+1); val changes=(from..i).map { values[it]-values[it-1] }; val gain=changes.filter { it>0 }.sum()/period; val loss=-changes.filter { it<0 }.sum()/period; if(loss==0.0) 100.0 else 100.0-(100.0/(1.0+gain/loss)) }
}
private fun calculateMacd(values: List<Double>): Pair<List<Double>,List<Double>> {
    val a=calculateEma(values,12); val b=calculateEma(values,26); val line=a.indices.map { a[it]-b[it] }; return line to calculateEma(line,9)
}
private fun formatChartTime(time: Long): String = java.text.SimpleDateFormat("dd/MM", java.util.Locale.getDefault()).format(java.util.Date(time))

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
        return (0 until arr.length()).map { i -> val row = arr.getJSONArray(i); Candle(row.getString(1).toDouble(), row.getString(2).toDouble(), row.getString(3).toDouble(), row.getString(4).toDouble(), row.getLong(0)) }
    } finally { conn.disconnect() }
}

private fun encodeClosedTrades(items: List<ClosedTrade>): String = JSONArray().apply { items.forEach { put(org.json.JSONObject().put("symbol", it.symbol).put("pnl", it.pnl).put("percent", it.percent).put("closedAt", it.closedAt)) } }.toString()
private fun decodeClosedTrades(raw: String): List<ClosedTrade> = try { val a = JSONArray(raw); (0 until a.length()).map { val o = a.getJSONObject(it); ClosedTrade(o.getString("symbol"), o.getDouble("pnl"), o.getDouble("percent"), o.getLong("closedAt")) } } catch (_: Exception) { emptyList() }

@Composable
private fun SettingsScreen(activity: ComponentActivity, initialCapital: Double, availableCash: Double, onSaveVirtualBalances: (Double, Double) -> Unit) {
    val scope = rememberCoroutineScope()
    val botPrefs = remember { activity.getSharedPreferences("paper", android.content.Context.MODE_PRIVATE) }
    var tradeLimitInput by remember { mutableStateOf(if (botPrefs.getFloat("bot_trade_limit", 0f) > 0f) inputFmt.format(botPrefs.getFloat("bot_trade_limit", 0f).toDouble()).replace(",", "") else "") }
    var autoStart by remember { mutableStateOf(botPrefs.getBoolean("bot_autostart", true)) }
    var botSettingsStatus by remember { mutableStateOf("") }
    var dialogMode by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("Yedekleme dosyası uygulama dışında güvenli şekilde saklanır.") }
    var busy by remember { mutableStateOf(false) }
    var totalInput by remember { mutableStateOf(inputFmt.format(initialCapital).replace(",", "")) }
    var availableInput by remember { mutableStateOf(inputFmt.format(availableCash).replace(",", "")) }
    var balanceStatus by remember { mutableStateOf("") }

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
                Text("SANAL HESAP BAKİYESİ", color = Yellow, fontWeight = FontWeight.Black, fontSize = 14.sp)
                Text("Deneme yapmak için toplam sanal sermayeni ve kullanılabilir bakiyeni istediğin zaman değiştirebilirsin. Bu değerler gerçek banka veya borsa bakiyesi değildir.", color = White, fontSize = 11.sp)
                OutlinedTextField(value = totalInput, onValueChange = { totalInput = it.filter { ch -> ch.isDigit() || ch == '.' }.take(16) }, label = { Text("Sanal toplam sermaye (USDT)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = availableInput, onValueChange = { availableInput = it.filter { ch -> ch.isDigit() || ch == '.' }.take(16) }, label = { Text("Kullanılabilir bakiye (USDT)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Button(onClick = {
                    val total = totalInput.toDoubleOrNull(); val available = availableInput.toDoubleOrNull()
                    if (total == null || available == null || total < 0 || available < 0) balanceStatus = "Sıfır veya daha büyük geçerli tutarlar gir."
                    else { onSaveVirtualBalances(total, available); balanceStatus = "Sanal hesap bakiyeleri kaydedildi." }
                }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Yellow, contentColor = Black)) { Text("SANAL BAKİYEYİ KAYDET") }
                if (balanceStatus.isNotBlank()) Text(balanceStatus, color = if (balanceStatus.contains("kaydedildi")) Green else Red, fontSize = 11.sp)
            }
        }
        Surface(color = Panel, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Text("AKILLI BOT AYARLARI", color = Yellow, fontWeight = FontWeight.Black, fontSize = 14.sp)
                Text("Botlar uygulama açıldığında otomatik başlar. Bu sürümde arka plan botu sanal işlemler yapar; gerçek emir gönderimi henüz etkin değildir.", color = White, fontSize = 11.sp)
                OutlinedTextField(
                    value = tradeLimitInput,
                    onValueChange = { tradeLimitInput = it.filter { ch -> ch.isDigit() || ch == '.' }.take(14) },
                    label = { Text("İşlem başı üst limit (USDT)") },
                    placeholder = { Text("Örn. 50 — boş bırakılırsa yeni alım yapılmaz") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Otomatik başlat", color = White, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        Text("Uygulamayı açınca sanal botu çalıştır", color = Muted, fontSize = 10.sp)
                    }
                    Switch(checked = autoStart, onCheckedChange = { autoStart = it })
                }
                Surface(color = Color(0xFF202020), shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Risk profili: DENGELİ", color = Green, fontWeight = FontWeight.Black, fontSize = 12.sp)
                        Text("Mevcut sanal stratejide kâr-al +%3, zarar-kes -%2 olarak korunur. İşlem tutarı, belirlediğin limit ile sanal öz sermayenin %2 sınırından düşük olanıdır.", color = White, fontSize = 10.sp)
                        Text("Mod hedefi: SANAL + GERÇEK. Gerçek mod sunucu ve Paribu emir entegrasyonu tamamlanana kadar kilitlidir.", color = Color(0xFFFFC857), fontSize = 10.sp)
                    }
                }
                Button(onClick = {
                    val limit = if (tradeLimitInput.isBlank()) 0.0 else tradeLimitInput.toDoubleOrNull() ?: -1.0
                    if (limit < 0.0) botSettingsStatus = "Geçerli bir işlem limiti gir."
                    else {
                        botPrefs.edit().putFloat("bot_trade_limit", limit.toFloat()).putBoolean("bot_autostart", autoStart).apply()
                        if (autoStart && !botPrefs.getBoolean("bot_active", false)) {
                            val intent = Intent(activity, MarketMonitorService::class.java)
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) ContextCompat.startForegroundService(activity, intent) else activity.startService(intent)
                        } else if (!autoStart && botPrefs.getBoolean("bot_active", false)) {
                            activity.stopService(Intent(activity, MarketMonitorService::class.java))
                        }
                        botSettingsStatus = if (limit == 0.0) "Kaydedildi. İşlem limiti girilene kadar yeni sanal alım yapılmayacak." else "Bot ayarları kaydedildi."
                    }
                }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Yellow, contentColor = Black)) { Text("BOT AYARLARINI KAYDET") }
                if (botSettingsStatus.isNotBlank()) Text(botSettingsStatus, color = if (botSettingsStatus.startsWith("Bot ayarları") || botSettingsStatus.startsWith("Kaydedildi")) Green else Red, fontSize = 11.sp)
            }
        }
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
