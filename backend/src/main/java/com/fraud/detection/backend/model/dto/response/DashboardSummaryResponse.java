package com.fraud.detection.backend.model.dto.response;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

public record DashboardSummaryResponse(
        long totalTransactions,
        long normalTransactions,
        long suspiciousTransactions,
        long fraudTransactions,
        long pendingTransactions,
        long errorTransactions,
        double fraudRate,
        BigDecimal totalRiskTransactionAmount,
        long totalAlerts,
        long openAlerts,
        Map<String, Long> alertsByStatus,
        Map<String, Long> alertsByRiskLevel,
        Map<String, Long> transactionsByRiskLevel,
        Map<String, Long> transactionsByStatus,
        List<TimeSeriesPointResponse> timeSeries
) {
    public DashboardSummaryResponse(
            long totalTransactions,
            long normalTransactions,
            long suspiciousTransactions,
            long fraudTransactions,
            long pendingTransactions,
            long errorTransactions,
            double fraudRate,
            long totalAlerts,
            long openAlerts,
            Map<String, Long> alertsByStatus,
            Map<String, Long> alertsByRiskLevel,
            Map<String, Long> transactionsByRiskLevel,
            Map<String, Long> transactionsByStatus,
            List<TimeSeriesPointResponse> timeSeries
    ) {
        this(
                totalTransactions,
                normalTransactions,
                suspiciousTransactions,
                fraudTransactions,
                pendingTransactions,
                errorTransactions,
                fraudRate,
                BigDecimal.ZERO,
                totalAlerts,
                openAlerts,
                alertsByStatus,
                alertsByRiskLevel,
                transactionsByRiskLevel,
                transactionsByStatus,
                timeSeries
        );
    }
}
