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

private data class MacroInstrument(val symbol: String, val label: String, val price: Double, val change: Double, val budgetPct: Double)
private data class MacroPaperPosition(val symbol: String, val entry: Double, val qty: Double, val peak: Double, val trailing: Boolean)

@Composable
fun MacroBotsScreen(prefs: android.content.SharedPreferences, totalCapital: Double, onBack: () -> Unit) {
    var running by remember { mutableStateOf(prefs.getBoolean("macro_bots_active", false)) }
    var prices by remember { mutableStateOf<List<MacroInstrument>>(emptyList()) }
    var positions by remember { mutableStateOf(loadMacroPositions(prefs)) }
    var cash by remember { mutableDoubleStateOf(prefs.getFloat("macro_cash", (totalCapital * .5).toFloat()).toDouble()) }
    var scanMessage by remember { mutableStateOf("Piyasa verisi bekleniyor…") }
    var lastScan by remember { mutableLongStateOf(prefs.getLong("macro_last_scan", 0L)) }
    var refreshKey by remember { mutableIntStateOf(0) }
    val pool = totalCapital * .5
    val initialPool = prefs.getFloat("macro_initial_pool", 0f).toDouble().takeIf { it > 0 } ?: pool

    LaunchedEffect(refreshKey, running) {
        while (true) {
            try {
                val quotes = withContext(Dispatchers.IO) {
                    listOf(
                        Triple("USDTRY=X", "USD / TRY", 20.0), Triple("EURTRY=X", "EUR / TRY", 20.0),
                        Triple("GBPTRY=X", "GBP / TRY • izleme", 0.0), Triple("CHFTRY=X", "CHF / TRY • izleme", 0.0),
                        Triple("JPYTRY=X", "JPY / TRY • izleme", 0.0), Triple("GC=F", "ALTIN • XAU", 25.0),
                        Triple("SI=F", "GÜMÜŞ • XAG", 20.0), Triple("HG=F", "BAKIR", 15.0)
                    ).mapNotNull { (ticker, label, pct) -> runCatching { val q = yahooQuote(ticker); if (q.first != null && q.second != null) MacroInstrument(ticker, label, q.first!!, q.second!!, pct) else null }.getOrNull() }
                }
                prices = quotes
                lastScan = System.currentTimeMillis(); prefs.edit().putLong("macro_last_scan", lastScan).apply()
                scanMessage = "${quotes.size} piyasa verisi alındı • sanal tarama güncellendi"
                if (running) {
                    var nextCash = cash
                    val nextPositions = positions.toMutableList()
                    val tradable = quotes.filter { it.budgetPct > 0 }
                    // Risk kontrollü sanal motor: yalnızca belirgin pozitif günlük momentumda açılış yapar.
                    for (p in nextPositions.toList()) {
                        val q = quotes.firstOrNull { it.symbol == p.symbol } ?: continue
                        val peak = maxOf(p.peak, q.price)
                        val trailing = p.trailing || (q.price / p.entry - 1.0) >= .03
                        val pnlPct = (q.price / p.entry - 1.0) * 100.0
                        val exit = pnlPct <= -2.0 || (trailing && q.price <= peak * .985)
                        if (exit) {
                            nextCash += p.qty * q.price * .999
                            nextPositions.removeAll { it.symbol == p.symbol }
                        } else {
                            val idx = nextPositions.indexOfFirst { it.symbol == p.symbol }
                            if (idx >= 0) nextPositions[idx] = p.copy(peak = peak, trailing = trailing)
                        }
                    }
                    for (q in tradable.sortedByDescending { it.change }) {
                        if (nextPositions.size >= 5 || nextPositions.any { it.symbol == q.symbol } || q.change < .15) continue
                        val budget = initialPool * q.budgetPct / 100.0
                        val already = nextPositions.sumOf { pos -> pos.qty * (quotes.firstOrNull { it.symbol == pos.symbol }?.price ?: pos.entry) }
                        val availableLimit = initialPool - already
                        val amount = minOf(budget, nextCash, availableLimit)
                        if (amount >= 5.0) {
                            nextPositions += MacroPaperPosition(q.symbol, q.price, amount * .999 / q.price, q.price, false)
                            nextCash -= amount
                        }
                    }
                    cash = nextCash; positions = nextPositions
                    prefs.edit().putFloat("macro_cash", cash.toFloat()).putString("macro_positions", encodeMacroPositions(positions)).apply()
                }
            } catch (e: Exception) { scanMessage = "Veri alınamadı: ${e.message ?: "bağlantıyı kontrol et"}" }
            delay(if (running) 300_000 else 60_000)
        }
    }
    val invested = positions.sumOf { p -> p.qty * (prices.firstOrNull { it.symbol == p.symbol }?.price ?: p.entry) }
    val equity = cash + invested
    Column(Modifier.fillMaxSize().background(Color(0xFF050505)).verticalScroll(rememberScrollState()).padding(16.dp)) {
        TextButton(onClick = onBack) { Text("← BOT MERKEZİ", color = Color(0xFFFFD400)) }
        Text("DÖVİZ & EMTİA BOTLARI", color = Color(0xFFFFD400), fontWeight = FontWeight.Black, fontSize = 22.sp)
        Text("AYRI SANAL PORTFÖY • GERÇEK EMİR GÖNDERİLMEZ", color = Color.LightGray, fontSize = 10.sp)
        Spacer(Modifier.height(12.dp))
        Surface(color = Color(0xFF151515), shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp)) {
                Text(if (running) "OTOMATİK SANAL BOTLAR AKTİF" else "BOTLAR DURDURULDU", color = if (running) Color(0xFF38D996) else Color(0xFFFF6868), fontWeight = FontWeight.Bold)
                Text("Döviz ve metal sermaye havuzu: $${"%.2f".format(Locale.US, pool)} (%50). USD %20 • EUR %20 • Altın %25 • Gümüş %20 • Bakır %15.", color = Color.White, fontSize = 12.sp)
                Spacer(Modifier.height(8.dp))
                Button(onClick = { running = !running; prefs.edit().putBoolean("macro_bots_active", running).putFloat("macro_initial_pool", pool.toFloat()).apply(); refreshKey++ }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = if (running) Color(0xFFFF6868) else Color(0xFF38D996), contentColor = Color.Black)) { Text(if (running) "BOTLARI DURDUR" else "OTOMATİK SANAL BOTLARI BAŞLAT", fontWeight = FontWeight.Bold) }
                OutlinedButton(onClick = { refreshKey++ }, modifier = Modifier.fillMaxWidth()) { Text("ŞİMDİ TARA", color = Color(0xFFFFD400)) }
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MacroMetric("SANAL NAKİT", "$${"%.2f".format(Locale.US, cash)}", Modifier.weight(1f))
            MacroMetric("AÇIK POZİSYON", positions.size.toString(), Modifier.weight(1f))
        }
        MacroMetric("PORTFÖY DEĞERİ", "$${"%.2f".format(Locale.US, equity)} • P/L $${"%.2f".format(Locale.US, equity - initialPool)}", Modifier.fillMaxWidth())
        Spacer(Modifier.height(8.dp))
        Text(scanMessage, color = Color(0xFF38D996), fontSize = 11.sp)
        Text("Son tarama: ${if (lastScan > 0) java.text.SimpleDateFormat("dd.MM HH:mm:ss", Locale.getDefault()).format(java.util.Date(lastScan)) else "—"}", color = Color.LightGray, fontSize = 10.sp)
        Spacer(Modifier.height(12.dp))
        Text("PİYASA GÜÇ TARAMASI", color = Color(0xFFFFD400), fontWeight = FontWeight.Bold)
        Text("USD, EUR, GBP, CHF ve JPY izlenir. GBP/CHF/JPY ilk sürümde fırsat izleme listesidir; dağılım onayında USD ve EUR işlem varlığıdır.", color = Color.LightGray, fontSize = 10.sp)
        prices.forEach { q ->
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { Text(q.label, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 12.sp); Text("Fiyat: ${"%.5f".format(Locale.US, q.price)}", color = Color.LightGray, fontSize = 10.sp) }
                Text("${if (q.change >= 0) "+" else ""}${"%.2f".format(Locale.US, q.change)}%", color = if (q.change >= 0) Color(0xFF38D996) else Color(0xFFFF6868), fontWeight = FontWeight.Bold)
            }
            HorizontalDivider(color = Color.DarkGray)
        }
        Spacer(Modifier.height(12.dp))
        Text("AÇIK SANAL İŞLEMLER", color = Color(0xFFFFD400), fontWeight = FontWeight.Bold)
        if (positions.isEmpty()) Text("Henüz açık işlem yok. Bot uygun sinyal bulduğunda sanal işlem açar.", color = Color.LightGray, fontSize = 11.sp)
        positions.forEach { p -> Text("${p.symbol} • giriş ${"%.5f".format(Locale.US, p.entry)} • miktar ${"%.5f".format(Locale.US, p.qty)} • takip stop ${if (p.trailing) "aktif" else "bekliyor"}", color = Color.White, fontSize = 11.sp, modifier = Modifier.padding(vertical = 4.dp)) }
        Text("Kurallar: -%2 zarar kes • +%3 seviyesinde takip eden stop • zirveden -%1,5 geri çekilmede satış • işlem başına %0,10 simülasyon maliyeti. Bot ekranı açıkken 5 dakikada bir tarar; ekran/uygulama kapalıyken arka planda kesintisiz çalışmaz.", color = Color(0xFFFFD400), fontSize = 10.sp, modifier = Modifier.padding(top = 14.dp))
    }
}

@Composable private fun MacroMetric(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(color = Color(0xFF151515), shape = RoundedCornerShape(10.dp), modifier = modifier) { Column(Modifier.padding(11.dp)) { Text(label, color = Color.LightGray, fontSize = 9.sp); Text(value, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp) } }
}
private fun loadMacroPositions(prefs: android.content.SharedPreferences): List<MacroPaperPosition> = runCatching {
    val a = JSONArray(prefs.getString("macro_positions", "[]")); (0 until a.length()).map { i -> val o = a.getJSONObject(i); MacroPaperPosition(o.getString("symbol"), o.getDouble("entry"), o.getDouble("qty"), o.getDouble("peak"), o.optBoolean("trailing")) }
}.getOrDefault(emptyList())
private fun encodeMacroPositions(rows: List<MacroPaperPosition>): String = JSONArray().also { a -> rows.forEach { a.put(JSONObject().put("symbol", it.symbol).put("entry", it.entry).put("qty", it.qty).put("peak", it.peak).put("trailing", it.trailing)) } }.toString()
