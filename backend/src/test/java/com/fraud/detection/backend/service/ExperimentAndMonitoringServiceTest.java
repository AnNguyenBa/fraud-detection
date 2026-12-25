package com.fraud.detection.backend.service;

import com.fraud.detection.backend.model.dto.request.AbExperimentUpdateRequest;
import com.fraud.detection.backend.model.entity.AbExperiment;
import com.fraud.detection.backend.repository.AbExperimentRepository;
import com.fraud.detection.backend.repository.TxnScoreRepository;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ExperimentAndMonitoringServiceTest {

    @Test
    void resolvesDeterministicAbRoutingAndChecksMinSamples() {
        AbExperimentRepository expRepo = mock(AbExperimentRepository.class);
        TxnScoreRepository scoreRepo = mock(TxnScoreRepository.class);

        AbExperiment exp = new AbExperiment();
        exp.setId(1L);
        exp.setName("v1 vs v2");
        exp.setControlVersion("v1");
        exp.setCandidateVersion("v2");
        exp.setTrafficPercent(50);
        exp.setMinSamplesRequired(30);
        exp.setActive(1);

        when(expRepo.findTopByActiveOrderByUpdatedAtDescIdDesc(1)).thenReturn(Optional.of(exp));
        when(expRepo.findTopByOrderByUpdatedAtDescIdDesc()).thenReturn(Optional.of(exp));
        when(scoreRepo.aggregateLabeledConfusionByModelVersion()).thenReturn(List.of());
        when(scoreRepo.aggregateStatsByModelVersion()).thenReturn(List.of(
                new Object[]{"v1", 10L, 1L, 1L, 12.5, 45.0, 22.0},
                new Object[]{"v2", 8L, 1L, 1L, 14.0, 44.0, 24.0}
        ));

        ExperimentService service = new ExperimentService(expRepo, scoreRepo);

        String routeA = service.resolveTargetModelVersion("100");
        String routeB = service.resolveTargetModelVersion("100");
        assertEquals(routeA, routeB);
        assertTrue("v1".equals(routeA) || "v2".equals(routeA));

        Map<String, Object> overview = service.getExperimentOverview();
        assertFalse((Boolean) overview.get("statisticallyReady"));
        assertEquals(2, ((List<?>) overview.get("variants")).size());

        // Khi traffic = 0 -> không ép routing sang candidate.
        exp.setTrafficPercent(0);
        assertNull(service.resolveTargetModelVersion("100"));

        when(expRepo.save(any(AbExperiment.class))).thenAnswer(inv -> inv.getArgument(0));
        Map<String, Object> updated = service.updateExperiment(
                new AbExperimentUpdateRequest("v1", "v2", 25, 30, false, "Canary"),
                "admin"
        );
        assertEquals(2, ((List<?>) updated.get("variants")).size());
        Map<?, ?> updatedConfig = (Map<?, ?>) updated.get("experiment");
        assertEquals(false, updatedConfig.get("active"));
        assertEquals(25, updatedConfig.get("trafficPercent"));
    }

    @Test
    void monitoringServiceCombinesMlTelemetryWithOracleLabeledPerformance() {
        MlScoringClient client = mock(MlScoringClient.class);
        TxnScoreRepository scoreRepo = mock(TxnScoreRepository.class);

        when(client.getMonitoringSummary()).thenReturn(Map.of(
                "total_transactions_analyzed", 40,
                "drift", Map.of("status", "NO_DRIFT", "max_psi", 0.04)
        ));
        when(scoreRepo.aggregateLabeledConfusionByModelVersion()).thenReturn(List.<Object[]>of(
                new Object[]{"v1", 50L, 4L, 1L, 1L, 44L}
        ));

        MonitoringService monitoringService = new MonitoringService(client, scoreRepo);
        Map<String, Object> summary = monitoringService.getSummary();

        assertTrue((Boolean) summary.get("hasGroundTruthLabels"));
        List<?> labeled = (List<?>) summary.get("labeledPerformance");
        assertEquals(1, labeled.size());
    }
}
