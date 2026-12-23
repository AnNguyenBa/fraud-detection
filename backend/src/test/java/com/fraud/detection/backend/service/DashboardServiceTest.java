package com.fraud.detection.backend.service;

import com.fraud.detection.backend.common.Constant;
import com.fraud.detection.backend.model.dto.response.DashboardSummaryResponse;
import com.fraud.detection.backend.repository.AlertRepository;
import com.fraud.detection.backend.repository.TxnRepository;
import com.fraud.detection.backend.repository.TxnScoreRepository;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class DashboardServiceTest {

    @Test
    void aggregatesStatisticsDirectlyFromRepositories() {
        TxnRepository txnRepository = mock(TxnRepository.class);
        TxnScoreRepository txnScoreRepository = mock(TxnScoreRepository.class);
        AlertRepository alertRepository = mock(AlertRepository.class);
        ScoringService scoringService = mock(ScoringService.class);

        when(txnRepository.count()).thenReturn(100L);
        when(txnRepository.countGroupedByStatus()).thenReturn(List.of(
                new Object[]{Constant.TXN_STATUS_SCORED, 95L},
                new Object[]{Constant.TXN_STATUS_PENDING, 3L},
                new Object[]{Constant.TXN_STATUS_ERROR, 2L}
        ));
        when(txnScoreRepository.countLatestGroupedByRiskLevel()).thenReturn(List.of(
                new Object[]{Constant.RISK_LOW, 80L},
                new Object[]{Constant.RISK_MEDIUM, 10L},
                new Object[]{Constant.RISK_HIGH, 5L}
        ));
        when(txnScoreRepository.countLatestFraudTransactions()).thenReturn(5L);
        when(txnScoreRepository.countLatestNormalTransactions()).thenReturn(90L);
        when(txnScoreRepository.sumLatestRiskTransactionAmount()).thenReturn(new BigDecimal("12500.50"));
        when(alertRepository.count()).thenReturn(5L);
        when(alertRepository.countGroupedByStatus()).thenReturn(List.of(
                new Object[]{Constant.ALERT_STATUS_NEW, 2L},
                new Object[]{Constant.ALERT_STATUS_REVIEWING, 1L},
                new Object[]{Constant.ALERT_STATUS_CLOSED, 2L}
        ));
        when(alertRepository.countGroupedByRiskLevel()).thenReturn(List.<Object[]>of(
                new Object[]{Constant.RISK_HIGH, 5L}
        ));
        when(txnRepository.aggregateByHourBucket()).thenReturn(List.of(
                new Object[]{0L, 60L, 2L},
                new Object[]{1L, 40L, 3L}
        ));

        DashboardService service = new DashboardService(
                txnRepository, txnScoreRepository, alertRepository, scoringService
        );

        DashboardSummaryResponse summary = service.getSummary();

        assertEquals(100L, summary.totalTransactions());
        assertEquals(80L, summary.normalTransactions());
        assertEquals(10L, summary.suspiciousTransactions());
        assertEquals(5L, summary.fraudTransactions());
        assertEquals(3L, summary.pendingTransactions());
        assertEquals(2L, summary.errorTransactions());
        assertEquals(5.26, summary.fraudRate());
        assertEquals(new BigDecimal("12500.50"), summary.totalRiskTransactionAmount());
        assertEquals(5L, summary.totalAlerts());
        assertEquals(3L, summary.openAlerts());
        assertEquals(2, summary.timeSeries().size());
        assertEquals(58L, summary.timeSeries().get(0).normalTransactions());
    }
}
