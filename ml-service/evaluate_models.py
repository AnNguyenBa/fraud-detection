import json
import joblib
import numpy as np
import pandas as pd

from sklearn.metrics import (
    accuracy_score,
    precision_score,
    recall_score,
    f1_score,
    confusion_matrix,
    roc_auc_score,
    average_precision_score,
    classification_report,
)

import scoring

print("========== 1. LOAD DATA VÀ MODEL ==========")

data = joblib.load("outputs/prepared_data.joblib")
package = scoring.load_model()

X_test = data["X_test_raw"]
y_test = np.asarray(data["y_test"]).astype(int)

print("Test transactions:", len(X_test))
print("Fraud:", int(y_test.sum()))
print("Normal:", int(len(y_test) - y_test.sum()))

print("\n========== 2. CHẤM ĐIỂM TOÀN BỘ TEST ==========")

all_results = []
batch_size = 1000

for start in range(0, len(X_test), batch_size):
    end = min(start + batch_size, len(X_test))
    transactions = []

    for row in X_test[start:end]:
        transaction = {
            "time": 150000.0,
            "amount": float(row[0])
        }

        for i in range(1, 29):
            transaction[f"v{i}"] = float(row[i])

        transactions.append(transaction)

    batch_results = scoring.score_transactions(
        transactions,
        package
    )

    all_results.extend(batch_results)

    print(f"Đã chấm: {end}/{len(X_test)}")

print("\n========== 3. TÁCH KẾT QUẢ HAI MODEL ==========")

rf_pred = np.array([
    int(result["is_fraud"]) for result in all_results
])

rf_score = np.array([
    float(result["fraud_probability"]) for result in all_results
])

if_pred = np.array([
    int(result["is_anomaly"]) for result in all_results
])

if_score = np.array([
    float(result["anomaly_score"]) for result in all_results
])


def evaluate_model(name, y_true, y_pred, y_score):
    cm = confusion_matrix(y_true, y_pred, labels=[0, 1])

    metrics = {
        "model": name,
        "accuracy": float(accuracy_score(y_true, y_pred)),
        "precision": float(precision_score(
            y_true, y_pred, zero_division=0
        )),
        "recall": float(recall_score(
            y_true, y_pred, zero_division=0
        )),
        "f1": float(f1_score(
            y_true, y_pred, zero_division=0
        )),
        "roc_auc": float(roc_auc_score(y_true, y_score)),
        "pr_auc": float(average_precision_score(y_true, y_score)),
        "confusion_matrix": {
            "TN": int(cm[0, 0]),
            "FP": int(cm[0, 1]),
            "FN": int(cm[1, 0]),
            "TP": int(cm[1, 1]),
        },
        "fraud_detected": int(cm[1, 1]),
        "fraud_missed": int(cm[1, 0]),
        "normal_flagged": int(cm[0, 1]),
    }

    print(f"\n========== {name} ==========")
    print(json.dumps(metrics, indent=4, ensure_ascii=False))

    print("\nClassification report:")
    print(classification_report(
        y_true,
        y_pred,
        target_names=["NORMAL", "FRAUD"],
        zero_division=0
    ))

    return metrics


rf_metrics = evaluate_model(
    "Random Forest",
    y_test,
    rf_pred,
    rf_score
)

if_metrics = evaluate_model(
    "Isolation Forest",
    y_test,
    if_pred,
    if_score
)

print("\n========== 4. LƯU KẾT QUẢ ==========")

metrics_output = {
    "test_size": int(len(y_test)),
    "fraud_count": int(y_test.sum()),
    "normal_count": int(len(y_test) - y_test.sum()),
    "random_forest": rf_metrics,
    "isolation_forest": if_metrics,
}

with open(
    "outputs/full_test_evaluation.json",
    "w",
    encoding="utf-8"
) as f:
    json.dump(
        metrics_output,
        f,
        indent=4,
        ensure_ascii=False
    )

results_df = pd.DataFrame({
    "actual": y_test,
    "rf_probability": rf_score,
    "rf_prediction": rf_pred,
    "if_anomaly_score": if_score,
    "if_prediction": if_pred,
})

results_df.to_csv(
    "outputs/full_test_predictions.csv",
    index=False
)

print("Đã lưu outputs/full_test_evaluation.json")
print("Đã lưu outputs/full_test_predictions.csv")
print("\n========== HOÀN TẤT ==========")
