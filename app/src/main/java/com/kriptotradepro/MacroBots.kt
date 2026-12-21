package com.kriptotradepro

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import org.json.JSONObject
import java.util.Locale

private data class MacroInstrument(val symbol: String, val label: String, val price: Double, val usdPrice: Double, val change: Double, val budgetPct: Double)
private data class MacroRawQuote(val ticker: String, val label: String, val quote: Pair<Double, Double>, val budgetPct: Double)
private data class MacroPaperPosition(val symbol: String, val entry: Double, val qty: Double, val peak: Double, val trailing: Boolean)

@Composable
fun MacroBotsScreen(prefs: android.content.SharedPreferences, totalCapital: Double, marketType: String, onBack: () -> Unit) {
    val prefix = if (marketType == "FX") "fx_" else "metals_"
    val budgetKey = if (marketType == "FX") "fx_bot_capital" else "metals_bot_capital"
    val defaultPool = totalCapital * .25
    val pool = prefs.getFloat(budgetKey, defaultPool.toFloat()).toDouble().coerceAtLeast(0.0)
    var running by remember { mutableStateOf(prefs.getBoolean(prefix + "bots_active", false)) }
    var prices by remember { mutableStateOf<List<MacroInstrument>>(emptyList()) }
    var positions by remember { mutableStateOf(loadMacroPositions(prefs, prefix)) }
    var cash by remember { mutableDoubleStateOf(minOf(prefs.getFloat(prefix + "cash", pool.toFloat()).toDouble(), pool)) }
    var scanMessage by remember { mutableStateOf("Piyasa verisi bekleniyor…") }
    var lastScan by remember { mutableLongStateOf(prefs.getLong(prefix + "last_scan", 0L)) }
    var refreshKey by remember { mutableIntStateOf(0) }
    var tradeSymbol by remember { mutableStateOf<String?>(null) }
    var tradeSide by remember { mutableStateOf("BUY") }
    var tradeAmount by remember { mutableStateOf("100") }
    var tradeError by remember { mutableStateOf("") }
    val initialPool = prefs.getFloat(prefix + "initial_pool", 0f).toDouble().takeIf { it > 0 } ?: pool

    LaunchedEffect(refreshKey, running) {
        while (true) {
            try {
                val quotes = withContext(Dispatchers.IO) {
                    val definitions = listOf(
                        Triple("USDTRY=X", "USD / TRY", 50.0), Triple("EURTRY=X", "EUR / TRY", 50.0),
                        Triple("GBPTRY=X", "GBP / TRY • izleme", 0.0), Triple("CHFTRY=X", "CHF / TRY • izleme", 0.0),
                        Triple("JPYTRY=X", "JPY / TRY • izleme", 0.0), Triple("GC=F", "ALTIN • XAU", 41.67),
                        Triple("SI=F", "GÜMÜŞ • XAG", 33.33), Triple("HG=F", "BAKIR", 25.0)
                    ).filter { if (marketType == "FX") it.first.endsWith("=X") else it.first in setOf("GC=F", "SI=F", "HG=F") }
                    val raw = definitions.mapNotNull { (ticker, label, pct) -> runCatching { val q = yahooQuote(ticker); if (q.first != null && q.second != null) MacroRawQuote(ticker, label, q.first!! to q.second!!, pct) else null }.getOrNull() }
                    val usdTry = if (marketType == "FX") raw.firstOrNull { it.ticker == "USDTRY=X" }?.quote?.first else null
                    raw.map { (ticker, label, quote, pct) ->
                        val usdPrice = if (marketType == "FX") quote.first / (usdTry ?: quote.first).coerceAtLeast(0.000001) else quote.first
                        MacroInstrument(ticker, label, quote.first, usdPrice, quote.second, pct)
                    }
                }
                if (marketType == "FX" && !prefs.getBoolean(prefix + "usd_normalized_v1", false)) {
                    val usdTry = quotes.firstOrNull { it.symbol == "USDTRY=X" }?.price ?: 0.0
                    if (usdTry > 0.0) {
                        positions = positions.map { p -> p.copy(entry = p.entry / usdTry, peak = p.peak / usdTry, qty = p.qty * usdTry) }
                        prefs.edit().putString(prefix + "positions", encodeMacroPositions(positions)).putBoolean(prefix + "usd_normalized_v1", true).apply()
                    }
                }
                prices = quotes
                lastScan = System.currentTimeMillis(); prefs.edit().putLong(prefix + "last_scan", lastScan).apply()
                scanMessage = "${quotes.size} piyasa verisi alındı • sanal tarama güncellendi"
                if (running && !prefs.getBoolean("emergency_stop", false)) {
                    var nextCash = cash
                    val nextPositions = positions.toMutableList()
                    val tradable = quotes.filter { it.budgetPct > 0 }
                    // Risk kontrollü sanal motor: yalnızca belirgin pozitif günlük momentumda açılış yapar.
                    for (p in nextPositions.toList()) {
                        val q = quotes.firstOrNull { it.symbol == p.symbol } ?: continue
                        val peak = maxOf(p.peak, q.usdPrice)
                        val trailing = p.trailing || (q.usdPrice / p.entry - 1.0) >= .03
                        val pnlPct = (q.usdPrice / p.entry - 1.0) * 100.0
                        val exit = pnlPct <= -2.0 || (trailing && q.usdPrice <= peak * .985)
                        if (exit) {
                            nextCash += p.qty * q.usdPrice * .999
                            nextPositions.removeAll { it.symbol == p.symbol }
                        } else {
                            val idx = nextPositions.indexOfFirst { it.symbol == p.symbol }
                            if (idx >= 0) nextPositions[idx] = p.copy(peak = peak, trailing = trailing)
                        }
                    }
                    for (q in tradable.sortedByDescending { it.change }) {
                        val maxPositions = prefs.getInt("bot_max_positions", 5).coerceIn(1, 50)
                        if (nextPositions.any { it.symbol == q.symbol } || q.change < .15) continue
                        val requested = initialPool * q.budgetPct / 100.0
                        val already = nextPositions.sumOf { pos -> pos.qty * (quotes.firstOrNull { it.symbol == pos.symbol }?.usdPrice ?: pos.entry) }
                        val availableLimit = (initialPool - already).coerceAtLeast(0.0)
                        val currentEquity = nextCash + already
                        val decision = SharedTradingEngine.evaluate(
                            TradeRiskRequest(
                                mode = SharedTradingEngine.modeFromPreference(prefs.getString("trading_mode", "VIRTUAL")),
                                availableCash = nextCash,
                                equity = currentEquity,
                                remainingAllocation = availableLimit,
                                userTradeLimit = prefs.getFloat("bot_trade_limit", 0f).toDouble(),
                                requestedAmount = requested,
                                openPositions = nextPositions.size,
                                maxOpenPositions = maxPositions,
                                emergencyStop = prefs.getBoolean("emergency_stop", false),
                                minimumOrder = 5.0
                            )
                        )
                        if (decision.allowed) {
                            val amount = decision.approvedAmount
                            nextPositions += MacroPaperPosition(q.symbol, q.usdPrice, amount * .999 / q.usdPrice, q.usdPrice, false)
                            nextCash -= amount
                        }
                    }
                    cash = nextCash; positions = nextPositions
                    prefs.edit().putFloat(prefix + "cash", cash.toFloat()).putString(prefix + "positions", encodeMacroPositions(positions)).apply()
                }
            } catch (e: Exception) { scanMessage = "Veri alınamadı: ${e.message ?: "bağlantıyı kontrol et"}" }
            delay(if (running) 300_000 else 60_000)
        }
    }
    val invested = positions.sumOf { p -> p.qty * (prices.firstOrNull { it.symbol == p.symbol }?.usdPrice ?: p.entry) }
    val equity = cash + invested
    Column(Modifier.fillMaxSize().background(Color(0xFF050505)).verticalScroll(rememberScrollState()).padding(16.dp)) {
        TextButton(onClick = onBack) { Text("← BOT MERKEZİ", color = Color(0xFFFFD400)) }
        Text(if (marketType == "FX") "DÖVİZ BOT MERKEZİ" else "KIYMETLİ MADEN BOT MERKEZİ", color = Color(0xFFFFD400), fontWeight = FontWeight.Black, fontSize = 25.sp)
        Text("AYRI SANAL PORTFÖY • GERÇEK EMİR GÖNDERİLMEZ", color = Color.LightGray, fontSize = 10.sp)
        Spacer(Modifier.height(12.dp))
        Surface(color = Color(0xFF151515), shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp)) {
                Text(if (running) "OTOMATİK SANAL BOTLAR AKTİF" else "BOTLAR DURDURULDU", color = if (running) Color(0xFF38D996) else Color(0xFFFF6868), fontWeight = FontWeight.Bold)
                Text("Ayrılmış bot bütçesi: $${"%.1f".format(Locale.US, initialPool)} USD • Bu bot diğer botların sermayesini kullanmaz.", color = Color.White, fontSize = 12.sp)
                Spacer(Modifier.height(8.dp))
                Button(onClick = { running = !running; prefs.edit().putBoolean(prefix + "bots_active", running).putFloat(prefix + "initial_pool", pool.toFloat()).apply(); if (running) prefs.edit().putBoolean("emergency_stop", false).apply(); refreshKey++ }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = if (running) Color(0xFFFF6868) else Color(0xFF38D996), contentColor = Color.Black)) { Text(if (running) "BOTLARI DURDUR" else "OTOMATİK SANAL BOTLARI BAŞLAT", fontWeight = FontWeight.Bold) }
                OutlinedButton(onClick = { refreshKey++ }, modifier = Modifier.fillMaxWidth()) { Text("ŞİMDİ TARA", color = Color(0xFFFFD400)) }
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MacroMetric("SANAL NAKİT", "$${"%.1f".format(Locale.US, cash)}", Modifier.weight(1f))
            MacroMetric("AÇIK POZİSYON", positions.size.toString(), Modifier.weight(1f))
        }
        MacroMetric("PORTFÖY DEĞERİ", "$${"%.1f".format(Locale.US, equity)} • P/L $${"%.1f".format(Locale.US, equity - initialPool)}", Modifier.fillMaxWidth())
        Spacer(Modifier.height(8.dp))
        Text(scanMessage, color = Color(0xFF38D996), fontSize = 11.sp)
        Text("Son tarama: ${if (lastScan > 0) java.text.SimpleDateFormat("dd.MM HH:mm:ss", Locale.getDefault()).format(java.util.Date(lastScan)) else "—"}", color = Color.LightGray, fontSize = 10.sp)
        Spacer(Modifier.height(12.dp))
        Text(if (marketType == "FX") "DÖVİZ GÜÇ TARAMASI" else "KIYMETLİ MADEN TARAMASI", color = Color(0xFFFFD400), fontWeight = FontWeight.Bold)
        Text(if (marketType == "FX") "USD, EUR, GBP, CHF ve JPY izlenir. İlk sanal işlem dağılımı USD ve EUR üzerindedir." else "Altın (XAU), gümüş (XAG) ve bakır ayrı fiyat ve pozisyonlarla izlenir.", color = Color.LightGray, fontSize = 10.sp)
        prices.forEach { q ->
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                val wholeCurrency = q.symbol == "USDTRY=X" || q.symbol == "EURTRY=X"
                val shownPrice = if (wholeCurrency) java.text.DecimalFormat("#,##0.0").format(q.price) else "%.1f".format(Locale.US, q.price)
                Column(Modifier.weight(1f)) {
                    Text(q.label, color = Color.White, fontWeight = FontWeight.Black, fontSize = 15.sp)
                    Text("Gösterge fiyatı: $shownPrice ${if (marketType == "FX") "TL" else if (q.symbol == "HG=F") "USD/lb" else "USD/ons"}", color = Color.LightGray, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text("${if (q.change >= 0) "+" else ""}${"%.1f".format(Locale.US, q.change)}%", color = if (q.change >= 0) Color(0xFF38D996) else Color(0xFFFF6868), fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(onClick = { tradeSymbol = q.symbol; tradeSide = "BUY"; tradeAmount = "100"; tradeError = "" }, contentPadding = PaddingValues(horizontal = 7.dp, vertical = 0.dp)) { Text("AL", color = Color(0xFF38D996), fontWeight = FontWeight.Bold, fontSize = 11.sp) }
                        TextButton(onClick = { tradeSymbol = q.symbol; tradeSide = "SELL"; tradeError = "" }, enabled = positions.any { it.symbol == q.symbol }, contentPadding = PaddingValues(horizontal = 7.dp, vertical = 0.dp)) { Text("SAT", color = if (positions.any { it.symbol == q.symbol }) Color(0xFFFF6868) else Color.Gray, fontWeight = FontWeight.Bold, fontSize = 11.sp) }
                    }
                }
            }
            HorizontalDivider(color = Color.DarkGray)
        }
        Spacer(Modifier.height(12.dp))
        Text("AÇIK SANAL İŞLEMLER", color = Color(0xFFFFD400), fontWeight = FontWeight.Bold)
        if (positions.isEmpty()) Text("Henüz açık işlem yok. Bot uygun sinyal bulduğunda sanal işlem açar.", color = Color.LightGray, fontSize = 11.sp)
        positions.forEach { p -> Text("${p.symbol} • giriş ${"%.1f".format(Locale.US, p.entry)} • miktar ${"%.1f".format(Locale.US, p.qty)} • takip stop ${if (p.trailing) "aktif" else "bekliyor"}", color = Color.White, fontSize = 11.sp, modifier = Modifier.padding(vertical = 4.dp)) }
        Text("Kurallar: -%2 zarar kes • +%3 seviyesinde takip eden stop • zirveden -%1,5 geri çekilmede satış • işlem başına %0,10 simülasyon maliyeti. Bot ekranı açıkken 5 dakikada bir tarar; ekran/uygulama kapalıyken arka planda kesintisiz çalışmaz.", color = Color(0xFFFFD400), fontSize = 10.sp, modifier = Modifier.padding(top = 14.dp))
    }
    val selectedQuote = prices.firstOrNull { it.symbol == tradeSymbol }
    if (tradeSymbol != null && selectedQuote != null) {
        AlertDialog(
            onDismissRequest = { tradeSymbol = null },
            title = { Text(if (tradeSide == "BUY") "Sanal alım • ${selectedQuote.label}" else "Sanal satış • ${selectedQuote.label}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Gösterge fiyatı: ${"%.1f".format(Locale.US, selectedQuote.price)} ${if (marketType == "FX") "TL" else if (selectedQuote.symbol == "HG=F") "USD/lb" else "USD/ons"} • ${"%.1f".format(Locale.US, selectedQuote.change)}%", color = Color.LightGray, fontSize = 11.sp)
                    if (tradeSide == "BUY") {
                        Text("Alım tutarını USD olarak gir. Yalnızca ${if (marketType == "FX") "döviz" else "kıymetli maden"} sanal bütçesi kullanılır.", fontSize = 12.sp)
                        OutlinedTextField(value = tradeAmount, onValueChange = { tradeAmount = it; tradeError = "" }, label = { Text("Alım tutarı (USD)") }, singleLine = true)
                        Text("Kullanılabilir nakit: $${"%.1f".format(Locale.US, cash)}", color = Color.LightGray, fontSize = 11.sp)
                    } else {
                        val pos = positions.firstOrNull { it.symbol == selectedQuote.symbol }
                        Text("Açık miktarın tamamı güncel gösterge fiyatından sanal olarak satılacak.", fontSize = 12.sp)
                        if (pos != null) Text("Miktar: ${"%.1f".format(Locale.US, pos.qty)} • Tahmini tutar: $${"%.1f".format(Locale.US, pos.qty * selectedQuote.usdPrice)}", color = Color.LightGray, fontSize = 11.sp)
                    }
                    if (tradeError.isNotBlank()) Text(tradeError, color = Color(0xFFFF6868), fontSize = 11.sp)
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (tradeSide == "BUY") {
                        val amount = tradeAmount.replace(",", ".").toDoubleOrNull()
                        val investedNow = positions.sumOf { p -> p.qty * (prices.firstOrNull { it.symbol == p.symbol }?.usdPrice ?: p.entry) }
                        when {
                            prefs.getBoolean("emergency_stop", false) -> tradeError = "Acil durdurma etkin. Önce Bot Merkezi'nden botu yeniden başlat."
                            amount == null || amount < 1.0 -> tradeError = "En az 1 USD tutarında geçerli bir alım gir."
                            positions.any { it.symbol == selectedQuote.symbol } -> tradeError = "Bu enstrümanda zaten açık pozisyon var. Önce mevcut pozisyonu sat."
                            positions.size >= prefs.getInt("bot_max_positions", 5).coerceIn(1, 50) -> tradeError = "Açık pozisyon sınırına ulaşıldı."
                            amount > cash -> tradeError = "Yetersiz nakit. Kullanılabilir: $${"%.1f".format(Locale.US, cash)}"
                            investedNow + amount > pool -> tradeError = "Ayrılmış bot bütçesi aşılır. Kullanılabilir bütçe: $${"%.1f".format(Locale.US, (pool - investedNow).coerceAtLeast(0.0))}"
                            else -> {
                                positions = positions + MacroPaperPosition(selectedQuote.symbol, selectedQuote.usdPrice, amount * .999 / selectedQuote.usdPrice, selectedQuote.usdPrice, false)
                                cash -= amount
                                prefs.edit().putFloat(prefix + "cash", cash.toFloat()).putString(prefix + "positions", encodeMacroPositions(positions)).apply()
                                scanMessage = "${selectedQuote.label} için $${"%.1f".format(Locale.US, amount)} tutarında sanal alım yapıldı."
                                tradeSymbol = null
                            }
                        }
                    } else {
                        val pos = positions.firstOrNull { it.symbol == selectedQuote.symbol }
                        if (pos == null) tradeError = "Satılacak açık pozisyon bulunamadı."
                        else {
                            val proceeds = pos.qty * selectedQuote.usdPrice * .999
                            cash += proceeds
                            positions = positions.filterNot { it.symbol == selectedQuote.symbol }
                            prefs.edit().putFloat(prefix + "cash", cash.toFloat()).putString(prefix + "positions", encodeMacroPositions(positions)).apply()
                            scanMessage = "${selectedQuote.label} pozisyonu sanal olarak satıldı."
                            tradeSymbol = null
                        }
                    }
                }) { Text(if (tradeSide == "BUY") "SANAL ALIMI ONAYLA" else "SANAL SATIŞI ONAYLA") }
            },
            dismissButton = { TextButton(onClick = { tradeSymbol = null }) { Text("İPTAL") } }
        )
    }
}

@Composable private fun MacroMetric(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(color = Color(0xFF151515), shape = RoundedCornerShape(10.dp), modifier = modifier) { Column(Modifier.padding(11.dp)) { Text(label, color = Color.LightGray, fontSize = 9.sp); Text(value, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp) } }
}
private fun loadMacroPositions(prefs: android.content.SharedPreferences, prefix: String): List<MacroPaperPosition> = runCatching {
    val a = JSONArray(prefs.getString(prefix + "positions", "[]")); (0 until a.length()).map { i -> val o = a.getJSONObject(i); MacroPaperPosition(o.getString("symbol"), o.getDouble("entry"), o.getDouble("qty"), o.getDouble("peak"), o.optBoolean("trailing")) }
}.getOrDefault(emptyList())
private fun encodeMacroPositions(rows: List<MacroPaperPosition>): String = JSONArray().also { a -> rows.forEach { a.put(JSONObject().put("symbol", it.symbol).put("entry", it.entry).put("qty", it.qty).put("peak", it.peak).put("trailing", it.trailing)) } }.toString()
