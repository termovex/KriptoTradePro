
from fastapi import FastAPI
from datetime import datetime, timezone

app = FastAPI(
    title="Kripto Trade Pro",
    version="0.1.0",
    description="Automated crypto trading - Paper Trading"
)

# Güvenli başlangıç ayarları
BOT_STATE = {
    "mode": "PAPER",
    "running": False,
    "emergency_stop": True,
    "real_trading_enabled": False,
    "daily_loss_limit_percent": 2.0,
    "risk_per_trade_percent": 0.5,
    "coins": ["BTC/TRY", "ETH/TRY", "SOL/TRY"]
}


@app.get("/")
def home():
    return {
        "project": "Kripto Trade Pro",
        "status": "online",
        "mode": "PAPER"
    }


@app.get("/api/health")
def health():
    return {
        "status": "healthy",
        "time": datetime.now(timezone.utc).isoformat()
    }


@app.get("/api/status")
def get_status():
    return BOT_STATE


@app.post("/api/paper/start")
def start_paper_trading():
    if BOT_STATE["emergency_stop"]:
        return {
            "success": False,
            "message": "Emergency stop is active."
        }

    BOT_STATE["running"] = True

    return {
        "success": True,
        "message": "Paper trading started."
    }


@app.post("/api/stop")
def stop_bot():
    BOT_STATE["running"] = False
    BOT_STATE["emergency_stop"] = True

    return {
        "success": True,
        "message": "Bot stopped."
    }


@app.post("/api/paper/enable")
def enable_paper_mode():
    BOT_STATE["emergency_stop"] = False

    return {
        "success": True,
        "message": "Paper mode enabled. No real orders can be sent."
    }

