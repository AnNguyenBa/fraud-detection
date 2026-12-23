package com.fraud.detection.backend.controller;

import com.fraud.detection.backend.common.Constant;
import com.fraud.detection.backend.exception.GlobalExceptionHandler;
import com.fraud.detection.backend.exception.ResourceNotFoundException;
import com.fraud.detection.backend.model.dto.response.DashboardSummaryResponse;
import com.fraud.detection.backend.model.dto.response.MlScoreResponse;
import com.fraud.detection.backend.model.dto.response.MlScoreResult;
import com.fraud.detection.backend.service.AlertService;
import com.fraud.detection.backend.service.DashboardService;
import com.fraud.detection.backend.service.ExperimentService;
import com.fraud.detection.backend.service.MlScoringClient;
import com.fraud.detection.backend.service.MonitoringService;
import com.fraud.detection.backend.service.ReviewService;
import com.fraud.detection.backend.service.ScoringService;
import com.fraud.detection.backend.service.TransactionService;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;
import java.util.Map;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class BackendControllersTest {

    @Test
    void dashboardControllerReturnsSummary() throws Exception {
        DashboardService dashboardService = mock(DashboardService.class);
        when(dashboardService.getSummary()).thenReturn(new DashboardSummaryResponse(
                10, 8, 1, 1, 0, 0, 10.0, 1, 1,
                Map.of(Constant.ALERT_STATUS_NEW, 1L),
                Map.of(Constant.RISK_HIGH, 1L),
                Map.of(Constant.RISK_LOW, 8L, Constant.RISK_MEDIUM, 1L, Constant.RISK_HIGH, 1L),
                Map.of(Constant.TXN_STATUS_SCORED, 10L),
                List.of()
        ));

        MockMvc mvc = MockMvcBuilders.standaloneSetup(new DashboardController(dashboardService))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();

        mvc.perform(get("/api/dashboard/summary"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalTransactions").value(10))
                .andExpect(jsonPath("$.fraudRate").value(10.0));
    }

    @Test
    void transactionControllerValidatesCreatePayloadAndMapsNotFound() throws Exception {
        TransactionService transactionService = mock(TransactionService.class);
        when(transactionService.getTransactionDetail(999L))
                .thenThrow(new ResourceNotFoundException("Không tìm thấy giao dịch với ID: 999"));

        MockMvc mvc = MockMvcBuilders.standaloneSetup(new TransactionController(transactionService))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();

        mvc.perform(post("/api/transactions")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"time\":-1,\"amount\":100}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));

        mvc.perform(get("/api/transactions/999"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));
    }

    @Test
    void alertControllerValidatesBlankStatus() throws Exception {
        AlertService alertService = mock(AlertService.class);
        ReviewService reviewService = mock(ReviewService.class);

        MockMvc mvc = MockMvcBuilders.standaloneSetup(new AlertController(alertService, reviewService))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();

        mvc.perform(patch("/api/alerts/1/status")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void scoringControllerAcceptsTransactionJsonPayload() throws Exception {
        ScoringService scoringService = mock(ScoringService.class);
        when(scoringService.score(any())).thenReturn(new MlScoreResponse(
                "SUCCESS",
                1,
                "v1",
                List.of(new MlScoreResult(10.0, 2.5, List.of(), "v1"))
        ));

        MockMvc mvc = MockMvcBuilders.standaloneSetup(new ScoringController(scoringService))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();

        StringBuilder txJson = new StringBuilder("{\"transactions\":[{\"time\":100,\"amount\":50");
        for (int i = 1; i <= 28; i++) {
            txJson.append(",\"v").append(i).append("\":0.1");
        }
        txJson.append("}]}");

        mvc.perform(post("/api/scoring/score")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(txJson.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCESS"));
    }

    @Test
    void monitoringAndModelControllersReturnExpectedPayloads() throws Exception {
        MonitoringService monitoringService = mock(MonitoringService.class);
        when(monitoringService.getSummary()).thenReturn(Map.of(
                "total_transactions_analyzed", 12,
                "hasGroundTruthLabels", false
        ));
        MockMvc monitoringMvc = MockMvcBuilders.standaloneSetup(new MonitoringController(monitoringService))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
        monitoringMvc.perform(get("/api/monitoring/summary"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total_transactions_analyzed").value(12));

        MlScoringClient mlClient = mock(MlScoringClient.class);
        ExperimentService experimentService = mock(ExperimentService.class);
        when(mlClient.getRegistry()).thenReturn(Map.of("active_version", "v1"));
        when(experimentService.getExperimentOverview()).thenReturn(Map.of("statisticallyReady", false));

        MockMvc modelMvc = MockMvcBuilders.standaloneSetup(new ModelAdminController(mlClient, experimentService))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
        modelMvc.perform(get("/api/models/registry"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active_version").value("v1"));
        modelMvc.perform(get("/api/models/ab-experiment"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.statisticallyReady").value(false));
    }
}
