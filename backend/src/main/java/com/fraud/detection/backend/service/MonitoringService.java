package com.fraud.detection.backend.service;

import com.fraud.detection.backend.repository.TxnScoreRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class MonitoringService {

    private final MlScoringClient mlScoringClient;
    private final TxnScoreRepository txnScoreRepository;

    @Transactional(readOnly = true)
    public Map<String, Object> getSummary() {
        Map<String, Object> mlMonitoring = new LinkedHashMap<>(mlScoringClient.getMonitoringSummary());

        // Chỉ tính Precision / Recall / F1 từ các giao dịch thực sự có nhãn class_label trong Oracle.
        List<Map<String, Object>> labeledEvaluations = new ArrayList<>();
        for (Object[] row : txnScoreRepository.aggregateLabeledConfusionByModelVersion()) {
            String version = String.valueOf(row[0]);
            long totalLabeled = ((Number) row[1]).longValue();
            long tp = ((Number) row[2]).longValue();
            long fp = ((Number) row[3]).longValue();
            long fn = ((Number) row[4]).longValue();
            long tn = ((Number) row[5]).longValue();
            double precision = (tp + fp) > 0 ? round4((double) tp / (tp + fp)) : 0.0;
            double recall = (tp + fn) > 0 ? round4((double) tp / (tp + fn)) : 0.0;
            double f1 = (precision + recall) > 0 ? round4(2 * precision * recall / (precision + recall)) : 0.0;

            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("modelVersion", version);
            entry.put("labeledSamples", totalLabeled);
            entry.put("precision", precision);
            entry.put("recall", recall);
            entry.put("f1Score", f1);
            entry.put("confusionMatrix", Map.of("tp", tp, "fp", fp, "fn", fn, "tn", tn));
            labeledEvaluations.add(entry);
        }

        mlMonitoring.put("labeledPerformance", labeledEvaluations);
        mlMonitoring.put("hasGroundTruthLabels", !labeledEvaluations.isEmpty());
        return mlMonitoring;
    }

    private double round4(double value) {
        return Math.round(value * 10000.0) / 10000.0;
    }
}
