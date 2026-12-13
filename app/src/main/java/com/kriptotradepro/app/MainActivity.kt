package com.kriptotradepro.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val Background = Color(0xFF0B1020)
private val Panel = Color(0xFF151D30)
private val Green = Color(0xFF20C997)
private val Muted = Color(0xFF9AA7BD)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { KriptoTradeProApp() }
    }
}

@Composable
fun KriptoTradeProApp() {
    var botRunning by remember { mutableStateOf(false) }
    var selectedTab by remember { mutableStateOf("Piyasa") }

    MaterialTheme(
        colorScheme = darkColorScheme(
            background = Background,
            surface = Panel,
            primary = Green,
            onBackground = Color.White,
            onSurface = Color.White
        )
    ) {
        Scaffold(containerColor = Background) { padding ->
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("KRİPTO TRADE PRO", color = Green, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            Text("Kontrol Paneli", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                        }
                        Surface(color = Color(0xFF18382F), shape = RoundedCornerShape(20.dp)) {
                            Text("● SANAL MOD", color = Green, modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
                item {
                    Surface(color = Panel, shape = RoundedCornerShape(18.dp)) {
                        Column(Modifier.fillMaxWidth().padding(18.dp)) {
                            Text("SANAL PORTFÖY", color = Muted, fontSize = 12.sp)
                            Spacer(Modifier.height(7.dp))
                            Text("₺100.000,00", color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Bold)
                            Text("Başlangıç sanal bakiyesi · Demo", color = Muted, fontSize = 12.sp)
                            Spacer(Modifier.height(15.dp))
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Metric("Günlük K/Z", "₺0,00", Green)
                                Metric("Açık işlemler", "0", Color.White)
                                Metric("Risk / işlem", "0,5%", Color.White)
                            }
                        }
                    }
                }
                item {
                    SectionTitle("İzleme listesi")
                    CoinRow("BTC / TRY", "Bitcoin", "Canlı bağlantı bekleniyor", "—")
                    CoinRow("ETH / TRY", "Ethereum", "Canlı bağlantı bekleniyor", "—")
                    CoinRow("SOL / TRY", "Solana", "Canlı bağlantı bekleniyor", "—")
                    Text("Fiyatlar henüz bağlı değil; ekranda tahmini veya uydurma fiyat gösterilmez.", color = Muted, fontSize = 11.sp)
                }
                item {
                    SectionTitle("Otomatik işlem")
                    Surface(color = Panel, shape = RoundedCornerShape(18.dp)) {
                        Column(Modifier.fillMaxWidth().padding(16.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(if (botRunning) "Sanal bot çalışıyor" else "Sanal bot durduruldu", fontWeight = FontWeight.Bold, color = Color.White)
                                    Text("Gerçek emir gönderimi devre dışı", color = Muted, fontSize = 12.sp)
                                }
                                Switch(checked = botRunning, onCheckedChange = { botRunning = it })
                            }
                            Spacer(Modifier.height(10.dp))
                            Button(
                                onClick = { botRunning = false },
                                modifier = Modifier.fillMaxWidth(),
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF8E3545))
                            ) { Text("ACİL DURDUR") }
                        }
                    }
                }
                item {
                    SectionTitle("Teknik analiz")
                    Surface(color = Panel, shape = RoundedCornerShape(18.dp)) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                            AnalysisLine("RSI (14)", "Veri bekleniyor")
                            AnalysisLine("MACD", "Veri bekleniyor")
                            AnalysisLine("EMA 20 / 50", "Veri bekleniyor")
                            AnalysisLine("Hacim", "Veri bekleniyor")
                        }
                    }
                }
                item {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                        listOf("Piyasa", "Analiz", "Geçmiş").forEach { tab ->
                            TextButton(onClick = { selectedTab = tab }) {
                                Text(tab, color = if (selectedTab == tab) Green else Muted, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                    Text("Seçili bölüm: $selectedTab · İlk sürüm arayüz prototipidir.", color = Muted, fontSize = 11.sp)
                }
                item {
                    Text("Güvenlik: Bu sürüm yalnızca arayüz prototipidir. Canlı piyasa bağlantısı, sunucu ve gerçek emir entegrasyonu henüz eklenmemiştir. Gerçek para ile işlem yapmaz.", color = Muted, fontSize = 11.sp)
                }
            }
        }
    }
}

@Composable
private fun Metric(label: String, value: String, valueColor: Color) {
    Column {
        Text(label, color = Muted, fontSize = 10.sp)
        Text(value, color = valueColor, fontWeight = FontWeight.Bold, fontSize = 14.sp)
    }
}

@Composable
private fun SectionTitle(title: String) {
    Text(title, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
}

@Composable
private fun CoinRow(pair: String, name: String, status: String, price: String) {
    Surface(color = Panel, shape = RoundedCornerShape(14.dp)) {
        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(pair, color = Color.White, fontWeight = FontWeight.Bold)
                Text("$name · $status", color = Muted, fontSize = 11.sp)
            }
            Text(price, color = Color.White, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun AnalysisLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, color = Muted)
        Text(value, color = Color.White, fontWeight = FontWeight.Medium)
    }
}
