package com.fraud.detection.backend.service;

import com.fraud.detection.backend.model.dto.request.AbExperimentUpdateRequest;
import com.fraud.detection.backend.model.entity.AbExperiment;
import com.fraud.detection.backend.repository.AbExperimentRepository;
import com.fraud.detection.backend.repository.TxnScoreRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class ExperimentService {

    private final AbExperimentRepository abExperimentRepository;
    private final TxnScoreRepository txnScoreRepository;

    @Transactional(readOnly = true)
    public String resolveTargetModelVersion(String routingKey) {
        AbExperiment active = abExperimentRepository
                .findTopByActiveOrderByUpdatedAtDescIdDesc(1)
                .orElse(null);

        if (active == null || active.getTrafficPercent() == null || active.getTrafficPercent() <= 0) {
            return null;
        }
        if (active.getTrafficPercent() >= 100) {
            return active.getCandidateVersion();
        }

        int bucket = Math.floorMod(routingKey == null ? 0 : routingKey.hashCode(), 100);
        return bucket < active.getTrafficPercent()
                ? active.getCandidateVersion()
                : active.getControlVersion();
    }

    @Transactional(readOnly = true)
    public Map<String, Object> getExperimentOverview() {
        AbExperiment active = abExperimentRepository
                .findTopByActiveOrderByUpdatedAtDescIdDesc(1)
                .orElse(null);

        int minSamples = active != null && active.getMinSamplesRequired() != null
                ? active.getMinSamplesRequired()
                : 30;

        Map<String, Map<String, Object>> labeledByVersion = new LinkedHashMap<>();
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
            labeledByVersion.put(version, Map.of(
                    "labeledCount", totalLabeled,
                    "tp", tp,
                    "fp", fp,
                    "fn", fn,
                    "tn", tn,
                    "precision", precision,
                    "recall", recall,
                    "f1Score", f1
            ));
        }

        List<Map<String, Object>> variantStats = new ArrayList<>();
        long minObserved = Long.MAX_VALUE;
        for (Object[] row : txnScoreRepository.aggregateStatsByModelVersion()) {
            String version = String.valueOf(row[0]);
            long count = ((Number) row[1]).longValue();
            long fraudCount = ((Number) row[2]).longValue();
            long highRiskCount = ((Number) row[3]).longValue();
            double avgProb = row[4] != null ? round4(((Number) row[4]).doubleValue()) : 0.0;
            double avgAnomaly = row[5] != null ? round4(((Number) row[5]).doubleValue()) : 0.0;
            double avgLatency = row[6] != null ? round4(((Number) row[6]).doubleValue()) : 0.0;
            minObserved = Math.min(minObserved, count);

            Map<String, Object> item = new LinkedHashMap<>();
            item.put("modelVersion", version);
            item.put("sampleCount", count);
            item.put("fraudPredictedCount", fraudCount);
            item.put("highRiskCount", highRiskCount);
            item.put("fraudRatePercent", count > 0 ? round4(fraudCount * 100.0 / count) : 0.0);
            item.put("avgFraudProbability", avgProb);
            item.put("avgAnomalyScore", avgAnomaly);
            item.put("avgLatencyMs", avgLatency);
            item.put("labeledEvaluation", labeledByVersion.get(version));
            variantStats.add(item);
        }

        boolean hasMultipleVariants = variantStats.size() >= 2;
        boolean statisticallyReady = hasMultipleVariants && minObserved != Long.MAX_VALUE && minObserved >= minSamples;

        Map<String, Object> configMap = new LinkedHashMap<>();
        if (active != null) {
            configMap.put("id", active.getId());
            configMap.put("name", active.getName());
            configMap.put("controlVersion", active.getControlVersion());
            configMap.put("candidateVersion", active.getCandidateVersion());
            configMap.put("trafficPercent", active.getTrafficPercent());
            configMap.put("minSamplesRequired", active.getMinSamplesRequired());
            configMap.put("active", active.getActive() == 1);
            configMap.put("updatedBy", active.getUpdatedBy());
            configMap.put("updatedAt", active.getUpdatedAt());
        } else {
            configMap.put("name", "Default Model Comparison");
            configMap.put("controlVersion", "v1");
            configMap.put("candidateVersion", "v2");
            configMap.put("trafficPercent", 0);
            configMap.put("minSamplesRequired", 30);
            configMap.put("active", false);
        }

        return Map.of(
                "experiment", configMap,
                "variants", variantStats,
                "statisticallyReady", statisticallyReady,
                "minSamplesRequired", minSamples,
                "note", statisticallyReady
                        ? "Đã đủ số lượng mẫu tối thiểu trên các phiên bản để so sánh A/B."
                        : "Chưa đủ số mẫu tối thiểu (" + minSamples + " giao dịch mỗi phiên bản) để kết luận A/B có ý nghĩa thống kê; hãy dùng so sánh offline trên tập Test kết hợp theo dõi thêm."
        );
    }

    @Transactional
    public Map<String, Object> updateExperiment(AbExperimentUpdateRequest request, String username) {
        AbExperiment entity = abExperimentRepository
                .findTopByActiveOrderByUpdatedAtDescIdDesc(1)
                .orElseGet(AbExperiment::new);

        entity.setName(request.name() != null && !request.name().isBlank()
                ? request.name().trim()
                : "Control vs Candidate Fraud Experiment");
        entity.setControlVersion(request.controlVersion().trim());
        entity.setCandidateVersion(request.candidateVersion().trim());
        entity.setTrafficPercent(request.trafficPercent());
        entity.setMinSamplesRequired(request.minSamplesRequired());
        entity.setActive(request.active() ? 1 : 0);
        entity.setUpdatedBy(username);
        entity.setUpdatedAt(LocalDateTime.now());
        abExperimentRepository.save(entity);

        return getExperimentOverview();
    }

    private double round4(double value) {
        return Math.round(value * 10000.0) / 10000.0;
    }
}
