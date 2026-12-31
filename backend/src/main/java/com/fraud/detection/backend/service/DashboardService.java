package com.fraud.detection.backend.service;

import com.fraud.detection.backend.common.Constant;
import com.fraud.detection.backend.model.dto.response.DashboardSummaryResponse;
import com.fraud.detection.backend.model.dto.response.TimeSeriesPointResponse;
import com.fraud.detection.backend.repository.AlertRepository;
import com.fraud.detection.backend.repository.TxnRepository;
import com.fraud.detection.backend.repository.TxnScoreRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class DashboardService {

    private final TxnRepository txnRepository;
    private final TxnScoreRepository txnScoreRepository;
    private final AlertRepository alertRepository;
    private final ScoringService scoringService;

    @Transactional(readOnly = true)
    public DashboardSummaryResponse getSummary() {
        long totalTransactions = txnRepository.count();

        Map<String, Long> txnsByStatus = initializeMap(
                Constant.TXN_STATUS_PENDING,
                Constant.TXN_STATUS_SCORED,
                Constant.TXN_STATUS_ERROR
        );
        for (Object[] row : txnRepository.countGroupedByStatus()) {
            if (row[0] != null && row[1] != null) {
                txnsByStatus.put(row[0].toString(), ((Number) row[1]).longValue());
            }
        }

        Map<String, Long> txnsByRiskLevel = initializeMap(
                Constant.RISK_LOW,
                Constant.RISK_MEDIUM,
                Constant.RISK_HIGH
        );

        long lowRiskTransactions = 0L;
        long suspiciousTransactions = 0L;
        long highRiskTransactions = 0L;
        long fraudTransactions = 0L;
        long normalTotal = 0L;
        BigDecimal totalRiskAmount = BigDecimal.ZERO;

        List<Object[]> latestScoreMetrics = txnScoreRepository.aggregateLatestScoreMetrics();
        if (latestScoreMetrics != null && !latestScoreMetrics.isEmpty() && latestScoreMetrics.get(0) != null) {
            Object[] row = latestScoreMetrics.get(0);
            lowRiskTransactions = toLong(row[0]);
            suspiciousTransactions = toLong(row[1]);
            highRiskTransactions = toLong(row[2]);
            fraudTransactions = toLong(row[3]);
            normalTotal = toLong(row[4]);
            totalRiskAmount = toBigDecimal(row[5]);
            txnsByRiskLevel.put(Constant.RISK_LOW, lowRiskTransactions);
            txnsByRiskLevel.put(Constant.RISK_MEDIUM, suspiciousTransactions);
            txnsByRiskLevel.put(Constant.RISK_HIGH, highRiskTransactions);
        }

        long pendingTransactions = txnsByStatus.getOrDefault(Constant.TXN_STATUS_PENDING, 0L);
        long errorTransactions = txnsByStatus.getOrDefault(Constant.TXN_STATUS_ERROR, 0L);
        long scoredTransactions = fraudTransactions + normalTotal;
        double fraudRate = scoredTransactions > 0
                ? Math.round((fraudTransactions * 10000.0) / scoredTransactions) / 100.0
                : 0.0;

        long totalAlerts = alertRepository.count();
        Map<String, Long> alertsByStatus = initializeMap(
                Constant.ALERT_STATUS_NEW,
                Constant.ALERT_STATUS_REVIEWING,
                Constant.ALERT_STATUS_CLOSED
        );
        for (Object[] row : alertRepository.countGroupedByStatus()) {
            if (row[0] != null && row[1] != null) {
                alertsByStatus.put(row[0].toString(), ((Number) row[1]).longValue());
            }
        }

        Map<String, Long> alertsByRiskLevel = initializeMap(
                Constant.RISK_LOW,
                Constant.RISK_MEDIUM,
                Constant.RISK_HIGH
        );
        for (Object[] row : alertRepository.countGroupedByRiskLevel()) {
            if (row[0] != null && row[1] != null) {
                alertsByRiskLevel.put(row[0].toString(), ((Number) row[1]).longValue());
            }
        }

        long openAlerts = alertsByStatus.getOrDefault(Constant.ALERT_STATUS_NEW, 0L)
                + alertsByStatus.getOrDefault(Constant.ALERT_STATUS_REVIEWING, 0L);

        List<TimeSeriesPointResponse> timeSeries = txnRepository.aggregateByHourBucket().stream()
                .map(row -> {
                    long bucket = row[0] != null ? ((Number) row[0]).longValue() : 0L;
                    long total = row[1] != null ? ((Number) row[1]).longValue() : 0L;
                    long fraud = row[2] != null ? ((Number) row[2]).longValue() : 0L;
                    long normal = Math.max(0L, total - fraud);
                    return new TimeSeriesPointResponse(
                            bucket,
                            bucket + "h - " + (bucket + 1) + "h",
                            total,
                            fraud,
                            normal
                    );
                })
                .toList();

        return new DashboardSummaryResponse(
                totalTransactions,
                lowRiskTransactions,
                suspiciousTransactions,
                fraudTransactions,
                pendingTransactions,
                errorTransactions,
                fraudRate,
                totalRiskAmount,
                totalAlerts,
                openAlerts,
                alertsByStatus,
                alertsByRiskLevel,
                txnsByRiskLevel,
                txnsByStatus,
                timeSeries
        );
    }

    public Map<String, Object> getModelMetrics() {
        return scoringService.getModelMetrics();
    }

    private long toLong(Object value) {
        return value instanceof Number number ? number.longValue() : 0L;
    }

    private BigDecimal toBigDecimal(Object value) {
        if (value instanceof BigDecimal bd) {
            return bd;
        }
        if (value instanceof Number number) {
            return BigDecimal.valueOf(number.doubleValue());
        }
        return BigDecimal.ZERO;
    }

    private Map<String, Long> initializeMap(String... keys) {
        Map<String, Long> map = new LinkedHashMap<>();
        for (String key : keys) {
            map.put(key, 0L);
        }
        return map;
    }
}
