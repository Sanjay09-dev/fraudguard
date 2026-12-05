"""Generate fixed, stratified feature samples for the optional k6 ML run."""
import json
from pathlib import Path

import numpy as np
import pandas as pd

ROOT = Path(__file__).parent
DATA = ROOT.parent / "ml-service" / "data" / "creditcard.csv"
OUTPUT = ROOT / "sample-features.json"
FEATURES = [f"V{i}" for i in range(1, 29)] + ["Amount"]
SEED = 42


def main():
    dataset = pd.read_csv(DATA, usecols=FEATURES + ["Class"])
    rng = np.random.default_rng(SEED)
    normal_rows = rng.choice(dataset.index[dataset["Class"] == 0], size=16, replace=False)
    fraud_rows = rng.choice(dataset.index[dataset["Class"] == 1], size=4, replace=False)
    selected_rows = np.concatenate((normal_rows, fraud_rows))
    rng.shuffle(selected_rows)

    vectors = dataset.loc[selected_rows, FEATURES].astype(float).to_dict(orient="records")
    OUTPUT.write_text(json.dumps({"vectors": vectors}, indent=2) + "\n", encoding="utf-8")
    print("Generated 20 vectors (16 normal, 4 fraud) with V1-V28 and Amount only.")


if __name__ == "__main__":
    main()
