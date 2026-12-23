"""
Local Explainability (SHAP) cho mô hình phát hiện gian lận.

Phân biệt rõ:
- Global Feature Importance: mức độ quan trọng trung bình của feature trên toàn mô hình.
- Local Explanation (SHAP): mức đóng góp thực tế của từng feature vào xác suất dự đoán
  của riêng giao dịch đang xét (dương = tăng nguy cơ gian lận, âm = giảm nguy cơ).
"""

from __future__ import annotations

import logging
from typing import Any

import numpy as np
import shap


logger = logging.getLogger("fraud_explainer")

MAX_EXPLAIN_BATCH = 50
DEFAULT_TOP_EXPLANATIONS = 5


def _get_or_create_tree_explainer(package: dict[str, Any], model: Any) -> shap.TreeExplainer | None:
    cached = package.get("_shap_explainer")
    if cached is not None:
        return cached
    try:
        explainer = shap.TreeExplainer(model)
        package["_shap_explainer"] = explainer
        return explainer
    except Exception as exc:
        logger.warning("Không thể khởi tạo shap.TreeExplainer: %s", exc)
        return None


def _extract_class1_shap_matrix(raw_values: Any, model: Any) -> np.ndarray:
    classes = list(getattr(model, "classes_", [0, 1]))
    pos_idx = classes.index(1) if 1 in classes else 1

    if isinstance(raw_values, list):
        return np.asarray(raw_values[pos_idx], dtype=np.float64)

    arr = np.asarray(raw_values, dtype=np.float64)
    if arr.ndim == 3:
        return arr[:, :, pos_idx]
    if arr.ndim == 2:
        return arr
    raise ValueError(f"Unexpected SHAP array shape: {arr.shape}")


def _extract_base_value(explainer: shap.TreeExplainer, model: Any) -> float | None:
    expected = getattr(explainer, "expected_value", None)
    if expected is None:
        return None
    classes = list(getattr(model, "classes_", [0, 1]))
    pos_idx = classes.index(1) if 1 in classes else 1
    arr = np.asarray(expected, dtype=np.float64).ravel()
    if arr.size == 0:
        return None
    idx = pos_idx if pos_idx < arr.size else 0
    return round(float(arr[idx]), 6)


def explain_batch(
    X_model_input: np.ndarray,
    package: dict[str, Any],
    top_k: int = DEFAULT_TOP_EXPLANATIONS,
) -> tuple[list[list[dict[str, Any]]], str, float | None]:
    """
    Tính giải thích cục bộ cho batch giao dịch.

    Trả về: (list per-row local explanations, explanation_method, base_value)
    """
    n_rows = int(X_model_input.shape[0])
    feature_columns = list(package["feature_columns"])
    model = package.get("supervised_model") or package.get("random_forest")

    if n_rows > MAX_EXPLAIN_BATCH:
        return [[] for _ in range(n_rows)], "skipped_large_batch", None

    if hasattr(model, "estimators_") or model.__class__.__name__.endswith("TreeClassifier"):
        explainer = _get_or_create_tree_explainer(package, model)
        if explainer is not None:
            try:
                raw_values = explainer.shap_values(X_model_input)
                shap_matrix = _extract_class1_shap_matrix(raw_values, model)
                base_value = _extract_base_value(explainer, model)
                explanations = _format_explanations(X_model_input, shap_matrix, feature_columns, top_k)
                return explanations, "tree_shap", base_value
            except Exception as exc:
                logger.warning("Tính TreeSHAP thất bại: %s", exc)

    if hasattr(model, "coef_"):
        coef = np.asarray(model.coef_[0], dtype=np.float64)
        contrib_matrix = X_model_input * coef
        intercept = float(np.asarray(getattr(model, "intercept_", [0.0])).ravel()[0])
        explanations = _format_explanations(X_model_input, contrib_matrix, feature_columns, top_k)
        return explanations, "linear_contribution", round(intercept, 6)

    return [[] for _ in range(n_rows)], "unavailable", None


def _format_explanations(
    X_matrix: np.ndarray,
    contrib_matrix: np.ndarray,
    feature_columns: list[str],
    top_k: int,
) -> list[list[dict[str, Any]]]:
    formatted_rows: list[list[dict[str, Any]]] = []
    for row_idx in range(X_matrix.shape[0]):
        row_values = X_matrix[row_idx]
        row_contribs = contrib_matrix[row_idx]
        sorted_indices = np.argsort(np.abs(row_contribs))[::-1][:top_k]

        items = []
        for col_idx in sorted_indices:
            shap_val = float(row_contribs[col_idx])
            items.append(
                {
                    "feature": feature_columns[col_idx],
                    "value": round(float(row_values[col_idx]), 6),
                    "shap_value": round(shap_val, 6),
                    "impact": "INCREASE_RISK" if shap_val >= 0 else "DECREASE_RISK",
                }
            )
        formatted_rows.append(items)
    return formatted_rows
