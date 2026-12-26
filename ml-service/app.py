"""Fraud scoring service: loads the trained model and serves predictions over REST."""
import json
import math
from contextlib import asynccontextmanager
from pathlib import Path

import joblib
import pandas as pd
from fastapi import FastAPI, HTTPException
from fastapi.responses import JSONResponse
from pydantic import BaseModel

MODEL_PATH = Path(__file__).parent / "models" / "fraud_model.joblib"
METRICS_PATH = Path(__file__).parent / "models" / "metrics.json"
MODEL_VERSION = "xgb-1"

state: dict = {}


def _is_ready() -> bool:
    return state.get("model") is not None and bool(state.get("features"))


def _load_metrics() -> dict | None:
    if not METRICS_PATH.is_file():
        return None
    with METRICS_PATH.open("r", encoding="utf-8") as handle:
        return json.load(handle)


@asynccontextmanager
async def lifespan(app: FastAPI):
    bundle = joblib.load(MODEL_PATH)       # loaded once at start-up, not per request
    bundle["model"].set_params(n_jobs=1)   # single-row predictions don't need threads
    state.update(bundle)
    state["metrics"] = _load_metrics()
    yield
    state.clear()


app = FastAPI(title="Fraudguard ML service", lifespan=lifespan)


class PredictRequest(BaseModel):
    features: dict[str, float]


class PredictResponse(BaseModel):
    fraud_probability: float
    score: float
    threshold: float
    model_version: str


def to_score(probability: float, threshold: float) -> float:
    """Rescale so that the model's own threshold maps to 0.5."""
    threshold = min(max(threshold, 1e-6), 1 - 1e-6)
    if probability < threshold:
        return 0.5 * probability / threshold
    return 0.5 + 0.5 * (probability - threshold) / (1 - threshold)


@app.get("/health")
def health():
    return {"status": "ok", "model_version": MODEL_VERSION}


@app.get("/ready")
def ready():
    if not _is_ready():
        return JSONResponse(
            status_code=503,
            content={"status": "not_ready", "model_version": MODEL_VERSION},
        )
    return {"status": "ready", "model_version": MODEL_VERSION}


@app.get("/model/info")
def model_info():
    if not _is_ready():
        raise HTTPException(status_code=503, detail="Model not loaded")
    return {
        "model_version": MODEL_VERSION,
        "features": list(state["features"]),
        "threshold": round(float(state["threshold"]), 4),
        "metrics": state.get("metrics"),
    }


@app.post("/predict", response_model=PredictResponse)
def predict(req: PredictRequest):
    if not _is_ready():
        raise HTTPException(status_code=503, detail="Model not loaded")

    features = state["features"]
    expected = set(features)
    missing = [f for f in features if f not in req.features]
    if missing:
        raise HTTPException(status_code=422, detail=f"Missing features: {missing}")

    unknown = sorted(k for k in req.features if k not in expected)
    if unknown:
        raise HTTPException(status_code=422, detail=f"Unknown features: {unknown}")

    row = {f: req.features[f] for f in features}
    if not all(math.isfinite(v) for v in row.values()):
        raise HTTPException(status_code=422, detail="Features must be finite numbers")

    frame = pd.DataFrame([row], columns=features)
    probability = float(state["model"].predict_proba(frame)[:, 1][0])
    threshold = state["threshold"]

    return PredictResponse(
        fraud_probability=round(probability, 6),
        score=round(to_score(probability, threshold), 4),
        threshold=round(threshold, 4),
        model_version=MODEL_VERSION,
    )