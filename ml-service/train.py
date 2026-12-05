"""Train fraud models using a chronological holdout and time-series CV."""
import json
from pathlib import Path

import joblib
import numpy as np
import pandas as pd
from sklearn.linear_model import LogisticRegression
from sklearn.metrics import (average_precision_score, confusion_matrix,
                             precision_recall_curve, precision_score,
                             recall_score, roc_auc_score)
from sklearn.model_selection import TimeSeriesSplit
from sklearn.pipeline import make_pipeline
from sklearn.preprocessing import StandardScaler
from xgboost import XGBClassifier

ROOT = Path(__file__).parent
DATA = ROOT / "data" / "creditcard.csv"
MODELS = ROOT / "models"
SEED = 42
CV_SPLITS = 5

FEATURES = [f"V{i}" for i in range(1, 29)] + ["Amount"]


def best_f1_threshold(y_true, proba):
    """Pick the probability cut-off that maximises F1 on validation data."""
    precision, recall, thresholds = precision_recall_curve(y_true, proba)
    f1 = 2 * precision[:-1] * recall[:-1] / np.clip(
        precision[:-1] + recall[:-1], 1e-12, None)
    return float(thresholds[np.argmax(f1)])


def evaluate(y_true, proba, threshold):
    pred = (proba >= threshold).astype(int)
    tn, fp, fn, tp = confusion_matrix(y_true, pred, labels=[0, 1]).ravel()
    return {
        "pr_auc": round(float(average_precision_score(y_true, proba)), 4),
        "roc_auc": round(float(roc_auc_score(y_true, proba)), 4),
        "threshold": round(float(threshold), 4),
        "precision": round(float(precision_score(y_true, pred, zero_division=0)), 4),
        "recall": round(float(recall_score(y_true, pred, zero_division=0)), 4),
        "true_positives": int(tp),
        "false_positives": int(fp),
        "false_negatives": int(fn),
        "true_negatives": int(tn),
    }


def chronological_split(df):
    """Return stable Time-ordered 70% fit, 15% validation, and 15% test frames."""
    ordered = df.sort_values("Time", kind="mergesort").reset_index(drop=True)
    fit_end = int(len(ordered) * 0.70)
    validation_end = int(len(ordered) * 0.85)
    return (
        ordered.iloc[:fit_end].copy(),
        ordered.iloc[fit_end:validation_end].copy(),
        ordered.iloc[validation_end:].copy(),
    )


def make_xgb(y_train):
    ratio = float((y_train == 0).sum() / (y_train == 1).sum())
    return XGBClassifier(
        n_estimators=500,
        max_depth=4,
        learning_rate=0.05,
        subsample=0.8,
        colsample_bytree=0.8,
        scale_pos_weight=float(np.sqrt(ratio)),
        eval_metric="aucpr",
        early_stopping_rounds=30,
        tree_method="hist",
        n_jobs=-1,
        random_state=SEED,
    )


def cross_validate(features, labels):
    """Evaluate five expanding-window folds; each fold picks its own F1 threshold."""
    splitter = TimeSeriesSplit(n_splits=CV_SPLITS)
    fold_results = {"logistic_regression": [], "xgboost": []}

    for fold_number, (train_indices, validation_indices) in enumerate(
            splitter.split(features), 1):
        x_fit, x_val = features.iloc[train_indices], features.iloc[validation_indices]
        y_fit, y_val = labels.iloc[train_indices], labels.iloc[validation_indices]

        baseline = make_pipeline(
            StandardScaler(),
            LogisticRegression(max_iter=1000, class_weight="balanced"))
        baseline.fit(x_fit, y_fit)
        base_proba = baseline.predict_proba(x_val)[:, 1]
        base_threshold = best_f1_threshold(y_val, base_proba)
        fold_results["logistic_regression"].append(
            cv_metrics(y_val, base_proba, base_threshold, fold_number))

        model = make_xgb(y_fit)
        model.fit(x_fit, y_fit, eval_set=[(x_val, y_val)], verbose=False)
        xgb_proba = model.predict_proba(x_val)[:, 1]
        xgb_threshold = best_f1_threshold(y_val, xgb_proba)
        fold_results["xgboost"].append(
            cv_metrics(y_val, xgb_proba, xgb_threshold, fold_number))

    summary = {}
    for name, folds in fold_results.items():
        summary[name] = {
            "folds": folds,
            "mean": {
                metric: round(float(np.mean([fold[metric] for fold in folds])), 4)
                for metric in ("pr_auc", "precision", "recall")
            },
            "standard_deviation": {
                metric: round(float(np.std([fold[metric] for fold in folds], ddof=1)), 4)
                for metric in ("pr_auc", "precision", "recall")
            },
        }
    return summary


def cv_metrics(y_true, proba, threshold, fold_number):
    predicted = (proba >= threshold).astype(int)
    return {
        "fold": fold_number,
        "validation_rows": int(len(y_true)),
        "validation_fraud": int(y_true.sum()),
        "pr_auc": round(float(average_precision_score(y_true, proba)), 4),
        "precision": round(float(precision_score(y_true, predicted, zero_division=0)), 4),
        "recall": round(float(recall_score(y_true, predicted, zero_division=0)), 4),
        "threshold": round(float(threshold), 4),
    }


def main():
    old_metrics = json.loads((MODELS / "metrics.json").read_text())
    df = pd.read_csv(DATA)
    fit, validation, test = chronological_split(df)
    splits = {"fit": fit, "validation": validation, "test": test}

    print(f"Rows: {len(df):,} | Fraud: {int(df['Class'].sum())}")
    for name, part in splits.items():
        print(f"{name.title()} split: {len(part):,} rows | "
              f"{int(part['Class'].sum())} fraud")
    if int(test["Class"].sum()) < 40:
        raise ValueError("Time-ordered test split has fewer than 40 fraud cases.")

    x_fit, y_fit = fit[FEATURES], fit["Class"]
    x_val, y_val = validation[FEATURES], validation["Class"]
    x_test, y_test = test[FEATURES], test["Class"]

    cv_part = pd.concat([fit, validation], ignore_index=True)
    cv_results = cross_validate(cv_part[FEATURES], cv_part["Class"])

    baseline = make_pipeline(
        StandardScaler(),
        LogisticRegression(max_iter=1000, class_weight="balanced"))
    baseline.fit(x_fit, y_fit)
    baseline_val_proba = baseline.predict_proba(x_val)[:, 1]
    baseline_threshold = best_f1_threshold(y_val, baseline_val_proba)
    baseline_metrics = evaluate(
        y_test, baseline.predict_proba(x_test)[:, 1], baseline_threshold)

    model = make_xgb(y_fit)
    model.fit(x_fit, y_fit, eval_set=[(x_val, y_val)], verbose=False)
    threshold = best_f1_threshold(y_val, model.predict_proba(x_val)[:, 1])
    xgb_metrics = evaluate(y_test, model.predict_proba(x_test)[:, 1], threshold)

    print("\nOld random-split metrics | new time-ordered test metrics")
    print(f"{'model':<22}{'old PR-AUC':>12}{'new PR-AUC':>12}"
          f"{'old recall':>12}{'new recall':>12}")
    for key, name, new_values in [
            ("logistic_regression", "logistic regression", baseline_metrics),
            ("xgboost", "xgboost", xgb_metrics)]:
        old_values = old_metrics[key]
        print(f"{name:<22}{old_values['pr_auc']:>12.4f}"
              f"{new_values['pr_auc']:>12.4f}{old_values['recall']:>12.4f}"
              f"{new_values['recall']:>12.4f}")
    print(f"\nXGBoost threshold: {threshold:.4f} | "
          f"trees used: {model.best_iteration + 1}")

    MODELS.mkdir(exist_ok=True)
    joblib.dump({"model": model, "features": FEATURES, "threshold": threshold},
                MODELS / "fraud_model.joblib")
    metrics = {
        "dataset": {
            "rows": len(df),
            "fraud": int(df["Class"].sum()),
            "splits": {
                name: {"rows": len(part), "fraud": int(part["Class"].sum())}
                for name, part in splits.items()
            },
        },
        "logistic_regression": baseline_metrics,
        "xgboost": xgb_metrics,
        "time_series_cv": {
            "splits": CV_SPLITS,
            "data": "fit_plus_validation",
            "threshold_selection": "F1 maximised on each fold validation window",
            "models": cv_results,
        },
    }
    (MODELS / "metrics.json").write_text(json.dumps(metrics, indent=2) + "\n")
    print(f"\nSaved model and metrics to {MODELS}")


if __name__ == "__main__":
    main()
