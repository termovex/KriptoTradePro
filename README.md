# Kripto Trade Pro — Paper Trading

Android app with a black/yellow/white interface and a virtual trading prototype.

## Included
- Reads public Binance Spot 24-hour ticker data (USDT pairs) without API keys.
- Refreshes every 30 seconds while the app is open and bot is active.
- Ranks candidates using a simple momentum/liquidity pre-screen.
- Virtual portfolio starting at 10,000 USDT.
- Virtual positions only; no real Binance orders are sent.
- Basic demo exits: +3% take profit and -2% stop loss. Manual virtual sell is also available from the Portfolio screen.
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


## Updates in this build
- Added Market / Portfolio / Settings navigation.
- Added manual virtual sell for every open position, with current market price and realized P/L.
- Added persistent closed-trade history and open-position portfolio display.
- Added a confirmation-protected **Reset all trades** setting: stops the background bot, clears open positions and trade history, and restores the virtual balance to 10,000 USDT.
- Added clear status messages when a buy or sell cannot be completed.

**Trading scope:** this remains a paper-trading app. Buy and sell buttons only update the local virtual portfolio; they do not place real Binance orders.


## Full package 2.1.0 — build and install

This ZIP is the complete Android Studio source project, not an APK installer.
The APK is produced by the included GitHub Actions workflow after a successful build.

### Build with Android Studio
1. Extract the ZIP.
2. Open the `KriptoTradePro_ArkaPlan_7x24` folder in Android Studio.
3. Use JDK 17 and allow Gradle to sync/download dependencies.
4. Select **Build > Build Bundle(s) / APK(s) > Build APK(s)**.
5. The debug APK is generated at `app/build/outputs/apk/debug/app-debug.apk`.

### Build with GitHub Actions
1. Create or open a GitHub repository.
2. Upload the *contents* of this project folder to the repository root (so `app/`,
   `build.gradle.kts`, and `.github/` are at the root).
3. Open **Actions** and run **Build Android APK**, or push to `main` / `master`.
4. When the workflow succeeds, download the
   `KriptoTradePro-2.1.0-debug-apk` artifact. It contains `app-debug.apk`.
5. Transfer that APK to the Android device and install it. Android may ask to allow
   installation from that file manager/browser.

### Current trading scope
This is a virtual/paper-trading application. It reads public Binance market data,
but buy/sell actions change only the local virtual portfolio; it does not submit
real orders to Binance. The reset action stops the background service, clears
open virtual positions and closed-trade history, and restores 10,000 USDT.
