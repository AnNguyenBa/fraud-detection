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
import org.springframework.security.access.AccessDeniedException;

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

        alertService = new AlertService(alertRepository, alertReviewRepository, hitRepository, txnRepository, transactionService);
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

        // Maker đẩy duyệt: MOI -> DANG_XEM (Chờ duyệt)
        AlertSummaryResponse updated = alertService.updateAlertStatus(1L, new AlertStatusUpdateRequest("dang_xem"), false);
        assertEquals(Constant.ALERT_STATUS_REVIEWING, updated.status());

        assertThrows(
                IllegalArgumentException.class,
                () -> alertService.updateAlertStatus(1L, new AlertStatusUpdateRequest("INVALID"), false)
        );
    }

    @Test
    void createsReviewAndClosesAlertOnFraudVerdict() {
        // Hồ sơ phải đang ở trạng thái Chờ duyệt (DANG_XEM) thì Checker mới được duyệt
        Alert alert = sampleAlert(5L, Constant.ALERT_STATUS_REVIEWING);
        AppUser user = new AppUser();
        user.setId(2L);
        user.setUsername("checker01");

        when(alertRepository.findById(5L)).thenReturn(Optional.of(alert));
        when(appUserRepository.findByUsername("checker01")).thenReturn(Optional.of(user));
        when(alertRepository.save(any(Alert.class))).thenAnswer(inv -> inv.getArgument(0));
        when(alertReviewRepository.save(any(AlertReview.class))).thenAnswer(inv -> {
            AlertReview review = inv.getArgument(0);
            review.setId(99L);
            return review;
        });

        AlertReviewResponse response = reviewService.createReview(
                5L,
                new AlertReviewCreateRequest("GIAN_LAN", "Confirmed fraud", null),
                "checker01",
                true
        );

        assertEquals(99L, response.id());
        assertEquals("checker01", response.reviewerUsername());
        assertEquals(Constant.VERDICT_FRAUD, response.verdict());
        assertEquals(Constant.ALERT_STATUS_CLOSED, alert.getStatus());
        assertEquals(1, alert.getScore().getTxn().getClassLabel());
        verify(txnRepository).save(alert.getScore().getTxn());
    }

    @Test
    void feedbackLoopSetsNormalClassLabelZeroAndSkipsWhenNeedMoreInfo() {
        Alert alert = sampleAlert(6L, Constant.ALERT_STATUS_REVIEWING);
        AppUser user = new AppUser();
        user.setId(3L);
        user.setUsername("checker01");

        when(alertRepository.findById(6L)).thenReturn(Optional.of(alert));
        when(appUserRepository.findByUsername("checker01")).thenReturn(Optional.of(user));
        when(alertRepository.save(any(Alert.class))).thenAnswer(inv -> inv.getArgument(0));
        when(alertReviewRepository.save(any(AlertReview.class))).thenAnswer(inv -> {
            AlertReview review = inv.getArgument(0);
            review.setId(100L);
            return review;
        });

        reviewService.createReview(
                6L,
                new AlertReviewCreateRequest("CAN_XEM_THEM", "Verify cardholder", null),
                "checker01",
                true
        );
        assertNull(alert.getScore().getTxn().getClassLabel());
        assertEquals(Constant.ALERT_STATUS_REVIEWING, alert.getStatus());
        verify(txnRepository, never()).save(any(Txn.class));

        reviewService.createReview(
                6L,
                new AlertReviewCreateRequest("BINH_THUONG", "Legitimate purchase", null),
                "checker01",
                true
        );
        assertEquals(0, alert.getScore().getTxn().getClassLabel());
        assertEquals(Constant.ALERT_STATUS_CLOSED, alert.getStatus());
        verify(txnRepository).save(alert.getScore().getTxn());
    }

    @Test
    void makerMovesAlertToPendingCheckerApprovalWithoutClosingOrSyncingLabel() {
        Alert alert = sampleAlert(7L, Constant.ALERT_STATUS_NEW);
        AppUser maker = new AppUser();
        maker.setId(4L);
        maker.setUsername("maker01");

        when(alertRepository.findById(7L)).thenReturn(Optional.of(alert));
        when(alertRepository.findWithDetailsById(7L)).thenReturn(Optional.of(alert));
        when(appUserRepository.findByUsername("maker01")).thenReturn(Optional.of(maker));
        when(alertRepository.save(any(Alert.class))).thenAnswer(inv -> inv.getArgument(0));
        when(alertReviewRepository.save(any(AlertReview.class))).thenAnswer(inv -> {
            AlertReview review = inv.getArgument(0);
            review.setId(101L);
            return review;
        });

        // Maker submits proposal on MOI -> moves to DANG_XEM (Chờ duyệt), does NOT approve or sync classLabel
        reviewService.createReview(
                7L,
                new AlertReviewCreateRequest("GIAN_LAN", "Maker proposes fraud", null),
                "maker01",
                false
        );
        assertEquals(Constant.ALERT_STATUS_REVIEWING, alert.getStatus());
        assertNull(alert.getScore().getTxn().getClassLabel());
        verify(txnRepository, never()).save(any(Txn.class));

        // Maker cannot approve (DA_DONG) or modify alert once in Chờ duyệt (DANG_XEM)
        assertThrows(
                AccessDeniedException.class,
                () -> alertService.updateAlertStatus(7L, new AlertStatusUpdateRequest("DA_DONG"), false)
        );
        assertThrows(
                AccessDeniedException.class,
                () -> alertService.updateAlertStatus(7L, new AlertStatusUpdateRequest("MOI"), false)
        );

        // Checker approves alert in DANG_XEM -> moves to DA_DONG (Duyệt) and syncs classLabel
        AlertReview makerReview = new AlertReview();
        makerReview.setId(101L);
        makerReview.setAlert(alert);
        makerReview.setReviewer(maker);
        makerReview.setVerdict(Constant.VERDICT_FRAUD);
        makerReview.setNote("Maker proposes fraud");
        makerReview.setReviewedAt(LocalDateTime.now());
        when(alertReviewRepository.findByAlertIdOrderByReviewedAtDesc(7L)).thenReturn(List.of(makerReview));

        AlertSummaryResponse closed = alertService.updateAlertStatus(7L, new AlertStatusUpdateRequest("DA_DONG"), true);
        assertEquals(Constant.ALERT_STATUS_CLOSED, closed.status());
        assertEquals(1, alert.getScore().getTxn().getClassLabel());
        verify(txnRepository).save(alert.getScore().getTxn());
    }

    @Test
    void makerCannotReopenOrModifyClosedAlert() {
        Alert closedAlert = sampleAlert(8L, Constant.ALERT_STATUS_CLOSED);
        when(alertRepository.findWithDetailsById(8L)).thenReturn(Optional.of(closedAlert));
        when(alertRepository.findById(8L)).thenReturn(Optional.of(closedAlert));

        assertThrows(
                AccessDeniedException.class,
                () -> alertService.updateAlertStatus(8L, new AlertStatusUpdateRequest("DANG_XEM"), false)
        );
        assertThrows(
                AccessDeniedException.class,
                () -> reviewService.createReview(
                        8L,
                        new AlertReviewCreateRequest("BINH_THUONG", "Override", null),
                        "maker01",
                        false
                )
        );
    }

    @Test
    void checkerCannotApproveOrPushNewAlertAndClearsLabelOnReopen() {
        Alert newAlert = sampleAlert(9L, Constant.ALERT_STATUS_NEW);
        when(alertRepository.findWithDetailsById(9L)).thenReturn(Optional.of(newAlert));
        when(alertRepository.findById(9L)).thenReturn(Optional.of(newAlert));
        when(alertReviewRepository.findByAlertIdOrderByReviewedAtDesc(9L)).thenReturn(List.of());
        when(alertRepository.save(any(Alert.class))).thenAnswer(inv -> inv.getArgument(0));

        // Checker CANNOT approve MOI alert directly
        assertThrows(
                AccessDeniedException.class,
                () -> alertService.updateAlertStatus(9L, new AlertStatusUpdateRequest("DA_DONG"), true)
        );
        // Checker CANNOT push MOI -> DANG_XEM on behalf of Maker
        assertThrows(
                AccessDeniedException.class,
                () -> alertService.updateAlertStatus(9L, new AlertStatusUpdateRequest("DANG_XEM"), true)
        );
        // Checker CANNOT review/approve MOI alert directly
        assertThrows(
                AccessDeniedException.class,
                () -> reviewService.createReview(
                        9L,
                        new AlertReviewCreateRequest("GIAN_LAN", "Direct approve", "DA_DONG"),
                        "checker01",
                        true
                )
        );

        // Maker pushes MOI -> DANG_XEM (Chờ duyệt)
        AlertSummaryResponse pending = alertService.updateAlertStatus(
                9L, new AlertStatusUpdateRequest("DANG_XEM"), false
        );
        assertEquals(Constant.ALERT_STATUS_REVIEWING, pending.status());

        // Now Checker approves DANG_XEM -> DA_DONG (Duyệt)
        AlertSummaryResponse approved = alertService.updateAlertStatus(
                9L, new AlertStatusUpdateRequest("DA_DONG"), true
        );
        assertEquals(Constant.ALERT_STATUS_CLOSED, approved.status());

        // Reopening a closed alert back to DANG_XEM clears synced classLabel
        newAlert.getScore().getTxn().setClassLabel(1);
        AlertSummaryResponse reopened = alertService.updateAlertStatus(
                9L, new AlertStatusUpdateRequest("DANG_XEM"), true
        );
        assertEquals(Constant.ALERT_STATUS_REVIEWING, reopened.status());
        assertNull(newAlert.getScore().getTxn().getClassLabel());
        verify(txnRepository).save(newAlert.getScore().getTxn());
    }

    @Test
    void checkerCanRecordReviewWhileKeepingAlertInPendingApprovalStatus() {
        Alert alert = sampleAlert(10L, Constant.ALERT_STATUS_REVIEWING);
        AppUser checker = new AppUser();
        checker.setId(5L);
        checker.setUsername("checker01");

        when(alertRepository.findById(10L)).thenReturn(Optional.of(alert));
        when(appUserRepository.findByUsername("checker01")).thenReturn(Optional.of(checker));
        when(alertRepository.save(any(Alert.class))).thenAnswer(inv -> inv.getArgument(0));
        when(alertReviewRepository.save(any(AlertReview.class))).thenAnswer(inv -> {
            AlertReview review = inv.getArgument(0);
            review.setId(102L);
            return review;
        });

        reviewService.createReview(
                10L,
                new AlertReviewCreateRequest("GIAN_LAN", "Đang kiểm tra thêm với ngân hàng phát hành", "DANG_XEM"),
                "checker01",
                true
        );

        assertEquals(Constant.ALERT_STATUS_REVIEWING, alert.getStatus());
        assertNull(alert.getScore().getTxn().getClassLabel());
        verify(txnRepository, never()).save(any(Txn.class));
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
