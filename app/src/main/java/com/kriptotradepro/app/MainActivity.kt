package com.kriptotradepro.app

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    CryptoTradeScreen()
                }
            }
        }
    }
}

private data class CoinPrice(
    val symbol: String,
    val label: String,
    val price: String
)

@Composable
fun CryptoTradeScreen() {
    var botActive by remember { mutableStateOf(false) }
    var prices by remember { mutableStateOf<List<CoinPrice>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var updatedAt by remember { mutableStateOf("Henüz güncellenmedi") }
    var refreshKey by remember { mutableStateOf(0) }

    DisposableEffect(refreshKey) {
        val executor = Executors.newSingleThreadScheduledExecutor()
        val mainHandler = Handler(Looper.getMainLooper())

        fun loadPrices() {
            try {
                val url = URL(
                    "https://data-api.binance.vision/api/v3/ticker/price?symbols=%5B%22BTCUSDT%22,%22ETHUSDT%22,%22SOLUSDT%22%5D"
                )
                val connection = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 10000
                    readTimeout = 10000
                    setRequestProperty("Accept", "application/json")
                }

                val responseText = try {
                    if (connection.responseCode !in 200..299) {
                        throw IllegalStateException("Sunucu HTTP ${connection.responseCode} yanıtı verdi")
                    }
                    connection.inputStream.bufferedReader().use { it.readText() }
                } finally {
                    connection.disconnect()
                }

                val json = JSONArray(responseText)
                val labels = mapOf(
                    "BTCUSDT" to "Bitcoin",
                    "ETHUSDT" to "Ethereum",
                    "SOLUSDT" to "Solana"
                )
                val result = buildList {
                    for (i in 0 until json.length()) {
                        val item = json.getJSONObject(i)
                        val symbol = item.getString("symbol")
                        add(
                            CoinPrice(
                                symbol = symbol,
                                label = labels[symbol] ?: symbol,
                                price = item.getString("price")
                            )
                        )
                    }
                }
                val time = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())

                mainHandler.post {
                    prices = result
                    error = null
                    loading = false
                    updatedAt = time
                }
            } catch (e: Exception) {
                mainHandler.post {
                    error = e.localizedMessage ?: "Veriler alınamadı"
                    loading = false
                }
            }
        }

        executor.execute { loadPrices() }
        val ticker = executor.scheduleAtFixedRate(
            { loadPrices() },
            10,
            10,
            TimeUnit.SECONDS
        )

        onDispose {
            ticker.cancel(true)
            executor.shutdownNow()
        }
    }

    Scaffold { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("KRIPTO TRADE PRO", fontSize = 26.sp)
            Text("Canlı piyasa paneli")

            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("Binance Spot • USDT")
                    Spacer(modifier = Modifier.height(8.dp))

                    if (loading && prices.isEmpty()) {
                        CircularProgressIndicator()
                    }

                    if (prices.isEmpty() && error != null) {
                        Text("Bağlantı hatası: $error")
                    }

                    prices.forEach { coin ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 7.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column {
                                Text(coin.label)
                                Text(coin.symbol, style = MaterialTheme.typography.bodySmall)
                            }
                            Text("${coin.price} USDT", fontSize = 17.sp)
                        }
                    }

                    if (error != null && prices.isNotEmpty()) {
                        Text("Son yenileme başarısız: $error")
                    }

                    Spacer(modifier = Modifier.height(8.dp))
                    Text("Son güncelleme: $updatedAt")
                    Text("Otomatik yenileme: 10 saniye")
                    Button(
                        onClick = { refreshKey++ },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Şimdi yenile")
                    }
                }
            }

            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("Demo bot kontrolü", fontSize = 20.sp)
                    Text(if (botActive) "Bot açık (yalnızca demo)" else "Bot kapalı")
                    Switch(
                        checked = botActive,
                        onCheckedChange = { botActive = it }
                    )
                }
            }

            Text(
                "Bilgi: Fiyatlar Binance'in herkese açık API'sinden alınır. " +
                    "Bu uygulama gerçek alım-satım emri göndermez."
            )
        }
    }
}
