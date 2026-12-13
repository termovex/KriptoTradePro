
package com.kriptotradepro.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                CryptoTradeScreen()
            }
        }
    }
}

@Composable
fun CryptoTradeScreen() {
    var botActive by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Kripto Trade Pro") }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            item {
                Text("Kripto işlem paneli", fontSize = 24.sp)
                Spacer(Modifier.height(20.dp))

                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(20.dp)) {
                        Text("Hesap bakiyesi")
                        Text("10.000 USDT", fontSize = 28.sp)
                        Text("Demo bakiye")
                    }
                }

                Spacer(Modifier.height(20.dp))

                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(20.dp)) {
                        Text("Bot kontrolü", fontSize = 20.sp)
                        Text(
                            if (botActive) "Bot açık (demo)" else "Bot kapalı"
                        )
                        Switch(
                            checked = botActive,
                            onCheckedChange = { botActive = it }
                        )
                    }
                }

                Spacer(Modifier.height(20.dp))
                Text("Piyasa takibi", fontSize = 20.sp)
                Text("BTC / USDT  -  Demo")
                Text("ETH / USDT  -  Demo")
                Text("SOL / USDT  -  Demo")

                Spacer(Modifier.height(20.dp))
                Text(
                    "Uyarı: Bu sürüm yalnızca arayüz prototipidir. " +
                    "Gerçek alım satım yapmaz."
                )
            }
        }
    }
}
