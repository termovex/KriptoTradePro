# Kripto Trade Pro — Paper Trading

Android app with a black/yellow/white interface and a virtual trading prototype.

## Included
- Reads public Binance Spot 24-hour ticker data (USDT pairs) without API keys.
- Refreshes every 30 seconds while the app is open and bot is active.
- Ranks candidates using a simple momentum/liquidity pre-screen.
- Virtual portfolio starting at 10,000 USDT.
- Virtual positions only; no real Binance orders are sent.
- Basic demo exits: +3% take profit and -2% stop loss.
- Up to five concurrent virtual positions; nominal stake is 2% of virtual equity.

## Important limitations
- This is a prototype, not a profit predictor. Scores are a simple 24h momentum/liquidity screen, not a validated daily/weekly/monthly forecasting model.
- The Daily/Weekly/Monthly tabs currently present different sorting/pre-screen views; full multi-timeframe OHLCV indicators, backtesting, fees, slippage, durable trade journal, and verified performance statistics are the next development stage.
- Android periodic refresh runs only while the app process is alive; this is not a cloud 24/7 bot. For true 24/7 operation, deploy a separate secure backend worker.
- Paper portfolio cash is persisted locally; open positions/history are currently in app memory and reset when the app process restarts.
- No API key or secret is required. Never put Binance credentials in the app or GitHub.


## Background mode (tablet screen off)
- Tap **ARKA PLAN BOTUNU BAŞLAT** in the app.
- Android starts a foreground data-sync service with an ongoing notification.
- The service acquires a partial CPU wake lock and scans public Binance USDT ticker data every 30 seconds while the service remains alive.
- Virtual positions, virtual cash, and the closed-trade journal are stored in app SharedPreferences and updated by the background service.
- Tap **BOTU DURAKLAT** to stop the service.
- Allow notifications and set the app battery usage to **Unrestricted / Don't optimize** in Android settings for best reliability.

### Android limitations
This is an on-device foreground-service design, not a guaranteed cloud 24/7 service. Android vendors may still stop apps due to battery management, memory pressure, force-stop, reboot, connectivity loss, or OS policy. The service does not automatically start after device reboot in this build. A force-stopped app cannot keep running. Continuous partial wake lock can increase battery use and device heat; keep the tablet plugged in and well ventilated.


## Build
The repository includes a GitHub Actions workflow. Push the files to the repository and download the APK from the workflow's Artifacts after a successful build. The project could not be compiled locally in this environment because Gradle is not installed; use the GitHub Actions build result to validate the Android build.

## Paribu portfolio module (read-only first release)

This source adds a separate **Paribu Portföy** tab while leaving the Binance market list and the existing paper-trading service in place. The Paribu screen currently reads account assets only. It does not contain order creation, order cancellation, or withdrawal calls.

### Paribu API key safety

1. Create a dedicated API key on Paribu's website.
2. Select **Read-only** permissions only. Do not enable trade or withdrawal permissions.
3. Enter the API key and secret in the Paribu tab. The app encrypts both values with an Android Keystore AES-GCM key before storing them locally.
4. Never commit API credentials to GitHub or send them in chat. If a key is exposed, revoke it from Paribu immediately.

The current first increment displays asset quantities (available, locked, total). Cost basis, transaction-history reconciliation, TRY valuation, and allocation chart are deliberately not fabricated; they require mapping the exact live Paribu response schemas and market-price pairs in a follow-up pass. The app makes no real orders.

### Build with GitHub Actions

Push the project to `main` or `master`, or open **Actions → Build Android APK → Run workflow**. Download the APK from the completed workflow's **Artifacts** section.

> The source ZIP does not include a prebuilt APK. GitHub Actions performs the Android build on GitHub's runner.
