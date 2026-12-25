package com.fraud.detection.backend.service;

import com.fraud.detection.backend.common.Constant;
import com.fraud.detection.backend.model.dto.request.AlertReviewCreateRequest;
import com.fraud.detection.backend.model.dto.request.AlertStatusUpdateRequest;
import com.fraud.detection.backend.model.dto.response.AlertReviewResponse;
import com.fraud.detection.backend.model.dto.response.AlertSummaryResponse;
import com.fraud.detection.backend.model.entity.Alert;
import com.fraud.detection.backend.model.entity.AlertReview;
import com.fraud.detection.backend.model.entity.AppUser;
import com.fraud.detection.backend.model.entity.ModelVersion;
import com.fraud.detection.backend.model.entity.Txn;
import com.fraud.detection.backend.model.entity.TxnScore;
import com.fraud.detection.backend.repository.AlertRepository;
import com.fraud.detection.backend.repository.AlertReviewRepository;
import com.fraud.detection.backend.repository.AppUserRepository;
import com.fraud.detection.backend.repository.ScoreRuleHitRepository;
import com.fraud.detection.backend.repository.TxnRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AlertAndReviewServiceTest {

    private AlertRepository alertRepository;
    private AlertReviewRepository alertReviewRepository;
    private AppUserRepository appUserRepository;
    private TxnRepository txnRepository;
    private AlertService alertService;
    private ReviewService reviewService;

    @BeforeEach
    void setUp() {
        alertRepository = mock(AlertRepository.class);
        alertReviewRepository = mock(AlertReviewRepository.class);
        appUserRepository = mock(AppUserRepository.class);
        txnRepository = mock(TxnRepository.class);
        ScoreRuleHitRepository hitRepository = mock(ScoreRuleHitRepository.class);
        TransactionService transactionService = new TransactionService(
                null, null, hitRepository, alertRepository, alertReviewRepository, null
        );

        alertService = new AlertService(alertRepository, alertReviewRepository, hitRepository, transactionService);
        reviewService = new ReviewService(
                alertRepository, alertReviewRepository, appUserRepository, txnRepository, transactionService
        );
    }

    @Test
    void updatesAlertStatusWhenValidAndRejectsInvalidStatus() {
        Alert alert = sampleAlert(1L, Constant.ALERT_STATUS_NEW);
        when(alertRepository.findWithDetailsById(1L)).thenReturn(Optional.of(alert));
        when(alertRepository.save(any(Alert.class))).thenAnswer(inv -> inv.getArgument(0));
        when(alertReviewRepository.findByAlertIdOrderByReviewedAtDesc(1L)).thenReturn(List.of());

        AlertSummaryResponse updated = alertService.updateAlertStatus(1L, new AlertStatusUpdateRequest("dang_xem"));
        assertEquals(Constant.ALERT_STATUS_REVIEWING, updated.status());

        assertThrows(
                IllegalArgumentException.class,
                () -> alertService.updateAlertStatus(1L, new AlertStatusUpdateRequest("INVALID"))
        );
    }

    @Test
    void createsReviewAndClosesAlertOnFraudVerdict() {
        Alert alert = sampleAlert(5L, Constant.ALERT_STATUS_NEW);
        AppUser user = new AppUser();
        user.setId(2L);
        user.setUsername("analyst");

        when(alertRepository.findById(5L)).thenReturn(Optional.of(alert));
        when(appUserRepository.findByUsername("analyst")).thenReturn(Optional.of(user));
        when(alertRepository.save(any(Alert.class))).thenAnswer(inv -> inv.getArgument(0));
        when(alertReviewRepository.save(any(AlertReview.class))).thenAnswer(inv -> {
            AlertReview review = inv.getArgument(0);
            review.setId(99L);
            return review;
        });

        AlertReviewResponse response = reviewService.createReview(
                5L,
                new AlertReviewCreateRequest("GIAN_LAN", "Confirmed fraud", null),
                "analyst"
        );

        assertEquals(99L, response.id());
        assertEquals("analyst", response.reviewerUsername());
        assertEquals(Constant.VERDICT_FRAUD, response.verdict());
        assertEquals(Constant.ALERT_STATUS_CLOSED, alert.getStatus());
        assertEquals(1, alert.getScore().getTxn().getClassLabel());
        verify(txnRepository).save(alert.getScore().getTxn());
    }

    @Test
    void feedbackLoopSetsNormalClassLabelZeroAndSkipsWhenNeedMoreInfo() {
        Alert alert = sampleAlert(6L, Constant.ALERT_STATUS_NEW);
        AppUser user = new AppUser();
        user.setId(3L);
        user.setUsername("manager");

        when(alertRepository.findById(6L)).thenReturn(Optional.of(alert));
        when(appUserRepository.findByUsername("manager")).thenReturn(Optional.of(user));
        when(alertRepository.save(any(Alert.class))).thenAnswer(inv -> inv.getArgument(0));
        when(alertReviewRepository.save(any(AlertReview.class))).thenAnswer(inv -> {
            AlertReview review = inv.getArgument(0);
            review.setId(100L);
            return review;
        });

        reviewService.createReview(
                6L,
                new AlertReviewCreateRequest("CAN_XEM_THEM", "Verify cardholder", null),
                "manager"
        );
        assertNull(alert.getScore().getTxn().getClassLabel());
        assertEquals(Constant.ALERT_STATUS_REVIEWING, alert.getStatus());
        verify(txnRepository, never()).save(any(Txn.class));

        reviewService.createReview(
                6L,
                new AlertReviewCreateRequest("BINH_THUONG", "Legitimate purchase", null),
                "manager"
        );
        assertEquals(0, alert.getScore().getTxn().getClassLabel());
        assertEquals(Constant.ALERT_STATUS_CLOSED, alert.getStatus());
        verify(txnRepository).save(alert.getScore().getTxn());
    }

    private Alert sampleAlert(Long id, String status) {
        Txn txn = new Txn();
        txn.setId(10L);
        txn.setAmount(new BigDecimal("500.00"));
        txn.setTimeSec(BigDecimal.valueOf(100));
        txn.setStatus(Constant.TXN_STATUS_SCORED);

        ModelVersion mv = new ModelVersion();
        mv.setVersion("v1");

        TxnScore score = new TxnScore();
        score.setId(20L);
        score.setTxn(txn);
        score.setModelVersion(mv);
        score.setAnomalyScore(new BigDecimal("90.00"));
        score.setFraudProbability(new BigDecimal("80.00"));
        score.setRuleScore(new BigDecimal("55.00"));
        score.setFinalScore(new BigDecimal("78.75"));
        score.setRiskLevel(Constant.RISK_HIGH);
        score.setIsFraud(1);
        score.setPrediction(Constant.PREDICTION_FRAUD);

        Alert alert = new Alert();
        alert.setId(id);
        alert.setScore(score);
        alert.setStatus(status);
        alert.setCreatedAt(LocalDateTime.now());
        return alert;
    }
}
