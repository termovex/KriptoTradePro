package com.kriptotradepro.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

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

@Composable
fun CryptoTradeScreen() {
    var botActive by remember { mutableStateOf(false) }

    Scaffold { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("KRIPTO TRADE PRO", fontSize = 26.sp)
            Text("Demo işlem paneli")

            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(20.dp)) {
                    Text("Hesap bakiyesi")
                    Spacer(modifier = Modifier.height(6.dp))
                    Text("10.000 USDT", fontSize = 28.sp)
                    Text("Sanal bakiye • Demo")
                }
            }

            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(20.dp)) {
                    Text("Bot kontrolü", fontSize = 20.sp)
                    Text(if (botActive) "Bot açık (yalnızca demo)" else "Bot kapalı")
                    Switch(
                        checked = botActive,
                        onCheckedChange = { botActive = it }
                    )
                }
            }

            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(20.dp)) {
                    Text("Piyasa listesi", fontSize = 20.sp)
                    Spacer(modifier = Modifier.height(8.dp))
                    Text("BTC / USDT     Demo")
                    Text("ETH / USDT     Demo")
                    Text("SOL / USDT     Demo")
                }
            }

            Text(
                "UYARI: Bu uygulama prototiptir. Canlı piyasa verisi veya gerçek alım-satım işlemi içermez."
            )
        }
    }
}
