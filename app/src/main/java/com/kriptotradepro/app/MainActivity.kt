package com.kriptotradepro.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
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
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val Bg = Color(0xFF090E1A)
private val Panel = Color(0xFF141D2E)
private val Accent = Color(0xFF00D6B2)
private val Muted = Color(0xFF91A0B8)
private val Up = Color(0xFF16C784)
private val Down = Color(0xFFEA3943)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme { CryptoApp() } }
    }
}

data class MarketCoin(val symbol: String, val price: String, val change: Double, val volume: Double)

private fun fetchMarkets(): List<MarketCoin> {
    val conn = (URL("https://data-api.binance.vision/api/v3/ticker/24hr").openConnection() as HttpURLConnection).apply {
        connectTimeout = 12000
        readTimeout = 12000
        setRequestProperty("Accept", "application/json")
    }
    try {
        if (conn.responseCode !in 200..299) error("Binance HTTP ${conn.responseCode}")
        val array = JSONArray(conn.inputStream.bufferedReader().use { it.readText() })
        val rows = mutableListOf<MarketCoin>()
        for (i in 0 until array.length()) {
            val o = array.getJSONObject(i)
            val symbol = o.optString("symbol")
            if (symbol.endsWith("USDT")) rows += MarketCoin(symbol, o.optString("lastPrice"), o.optDouble("priceChangePercent"), o.optDouble("quoteVolume"))
        }
        return rows.sortedByDescending { it.volume }
    } finally { conn.disconnect() }
}

@Composable
fun CryptoApp() {
    var tab by remember { mutableStateOf(0) }
    var coins by remember { mutableStateOf<List<MarketCoin>>(emptyList()) }
    var query by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var updated by remember { mutableStateOf("Veri bekleniyor") }
    var loading by remember { mutableStateOf(true) }
    val scope = rememberCoroutineScope()

    fun refresh() {
        scope.launch {
            loading = true
            try {
                coins = withContext(Dispatchers.IO) { fetchMarkets() }
                error = null
                updated = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
            } catch (e: Exception) { error = e.localizedMessage ?: "Veri alınamadı" }
            loading = false
        }
    }

    LaunchedEffect(Unit) {
        while (isActive) { refresh(); delay(15000) }
    }

    val filtered = coins.filter { it.symbol.contains(query.trim().uppercase()) }
    Column(Modifier.fillMaxSize().background(Bg).padding(16.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column {
                Text("KRIPTO", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                Text("TRADE PRO", color = Accent, fontSize = 25.sp, fontWeight = FontWeight.ExtraBold)
            }
            Surface(color = Color(0xFF12352F), shape = RoundedCornerShape(40.dp)) {
                Text("● CANLI PİYASA", color = Accent, modifier = Modifier.padding(10.dp), fontSize = 11.sp)
            }
        }
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SummaryCard("USDT PARİTELERİ", "${coins.size}", Modifier.weight(1f))
            SummaryCard("SON GÜNCELLEME", updated, Modifier.weight(1f))
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { tab = 0 }, colors = ButtonDefaults.buttonColors(containerColor = if (tab == 0) Accent else Panel, contentColor = if (tab == 0) Bg else Color.White)) { Text("Piyasalar") }
            Button(onClick = { tab = 1 }, colors = ButtonDefaults.buttonColors(containerColor = if (tab == 1) Accent else Panel, contentColor = if (tab == 1) Bg else Color.White)) { Text("Bot Merkezi") }
        }
        Spacer(Modifier.height(8.dp))
        if (tab == 0) {
            OutlinedTextField(
                value = query, onValueChange = { query = it }, modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("Coin ara: BTC, ETH, PEPE...", color = Muted) }, singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(focusedTextColor = Color.White, unfocusedTextColor = Color.White, focusedBorderColor = Accent, unfocusedBorderColor = Muted, cursorColor = Accent)
            )
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("COIN / PARİTE", color = Muted, fontSize = 11.sp)
                Text("FİYAT       24S %", color = Muted, fontSize = 11.sp)
            }
            if (loading && coins.isEmpty()) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Accent)
            if (error != null) Text("Bağlantı hatası: $error", color = Color(0xFFFFB454), fontSize = 12.sp)
            LazyColumn(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                items(filtered, key = { it.symbol }) { coin ->
                    Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(13.dp), modifier = Modifier.fillMaxWidth()) {
                        Row(Modifier.fillMaxWidth().padding(13.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(coin.symbol.removeSuffix("USDT"), color = Color.White, fontWeight = FontWeight.Bold)
                                Text(coin.symbol, color = Muted, fontSize = 10.sp)
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text(coin.price, color = Color.White, fontWeight = FontWeight.SemiBold)
                                Text(String.format(Locale.US, "%+.2f%%", coin.change), color = if (coin.change >= 0) Up else Down, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
        } else {
            Text("7/24 BOT MERKEZİ", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Card(colors = CardDefaults.cardColors(containerColor = Panel)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Sunucu bağlantısı", color = Color.White, fontWeight = FontWeight.Bold)
                    Text("Henüz sunucu bağlanmadı", color = Color(0xFFFFB454))
                    Text("Tablet kapalıyken botun çalışması için sürekli açık bir VPS/cloud sunucusu, HTTPS ve güvenli oturum açma gerekir.", color = Muted)
                }
            }
            Card(colors = CardDefaults.cardColors(containerColor = Panel)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Güvenlik", color = Color.White, fontWeight = FontWeight.Bold)
                    Text("Binance şifreni veya API secret'ını bu uygulamaya yazma. API anahtarı yalnızca güvenli sunucuda saklanmalı; para çekme izni kapalı olmalı.", color = Muted)
                    Text("Bu sürüm gerçek emir göndermez.", color = Color(0xFFFFB454))
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text("Canlı piyasa verisi Binance herkese açık API'sinden gelir. İşlem gönderimi kapalıdır.", color = Muted, fontSize = 10.sp)
    }
}

@Composable
fun SummaryCard(title: String, value: String, modifier: Modifier = Modifier) {
    Card(modifier, colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(15.dp)) {
        Column(Modifier.padding(13.dp)) {
            Text(title, color = Muted, fontSize = 10.sp)
            Text(value, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp)
        }
    }
}
