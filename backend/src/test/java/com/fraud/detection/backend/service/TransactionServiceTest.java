package com.fraud.detection.backend.service;

import com.fraud.detection.backend.common.Constant;
import com.fraud.detection.backend.exception.ResourceNotFoundException;
import com.fraud.detection.backend.model.dto.request.TransactionCreateRequest;
import com.fraud.detection.backend.model.dto.response.MlScoreFeature;
import com.fraud.detection.backend.model.dto.response.MlScoreResponse;
import com.fraud.detection.backend.model.dto.response.MlScoreResult;
import com.fraud.detection.backend.model.dto.response.PagedResponse;
import com.fraud.detection.backend.model.dto.response.TransactionDetailResponse;
import com.fraud.detection.backend.model.dto.response.TransactionSummaryResponse;
import com.fraud.detection.backend.model.entity.Alert;
import com.fraud.detection.backend.model.entity.ModelVersion;
import com.fraud.detection.backend.model.entity.ScoreRuleHit;
import com.fraud.detection.backend.model.entity.Txn;
import com.fraud.detection.backend.model.entity.TxnScore;
import com.fraud.detection.backend.repository.AlertRepository;
import com.fraud.detection.backend.repository.AlertReviewRepository;
import com.fraud.detection.backend.repository.ScoreRuleHitRepository;
import com.fraud.detection.backend.repository.TxnRepository;
import com.fraud.detection.backend.repository.TxnScoreRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TransactionServiceTest {

    private TxnRepository txnRepository;
    private TxnScoreRepository txnScoreRepository;
    private ScoreRuleHitRepository scoreRuleHitRepository;
    private AlertRepository alertRepository;
    private AlertReviewRepository alertReviewRepository;
    private ScoringService scoringService;
    private TransactionService transactionService;

    @BeforeEach
    void setUp() {
        txnRepository = mock(TxnRepository.class);
        txnScoreRepository = mock(TxnScoreRepository.class);
        scoreRuleHitRepository = mock(ScoreRuleHitRepository.class);
        alertRepository = mock(AlertRepository.class);
        alertReviewRepository = mock(AlertReviewRepository.class);
        scoringService = mock(ScoringService.class);

        transactionService = new TransactionService(
                txnRepository,
                txnScoreRepository,
                scoreRuleHitRepository,
                alertRepository,
                alertReviewRepository,
                scoringService
        );
    }

    @Test
    void createsAndScoresTransactionImmediatelyByDefault() {
        Txn txn = sampleTxn(10L, Constant.TXN_STATUS_SCORED);
        TxnScore score = sampleScore(20L, txn, Constant.RISK_HIGH, 1);

        when(scoringService.score(any())).thenReturn(new MlScoreResponse(
                "SUCCESS",
                1,
                "v1",
                List.of(new MlScoreResult(
                        92.0, 88.5, true, true, Constant.RISK_HIGH, Constant.PREDICTION_FRAUD,
                        List.of(new MlScoreFeature("V14", 0.2)), "v1",
                        10L, 20L, 30L, new BigDecimal("70.00"), new BigDecimal("86.60"), LocalDateTime.now()
                ))
        ));
        ScoreRuleHit ruleHit = new ScoreRuleHit();
        ruleHit.setScore(score);
        ruleHit.setRuleCode("ML_FRAUD_PREDICTION");
        ruleHit.setPoints(new BigDecimal("40.00"));
        when(txnRepository.findById(10L)).thenReturn(Optional.of(txn));
        when(txnScoreRepository.findByTxnIdOrderByScoredAtDescIdDesc(10L)).thenReturn(List.of(score));
        when(scoreRuleHitRepository.findByScoreIdIn(List.of(20L))).thenReturn(List.of(ruleHit));
        when(alertRepository.findByScoreId(20L)).thenReturn(Optional.empty());

        TransactionDetailResponse detail = transactionService.createTransaction(sampleCreateRequest(true));

        assertEquals(10L, detail.id());
        assertEquals(Constant.TXN_STATUS_SCORED, detail.status());
        assertNotNull(detail.latestScore());
        assertEquals(Constant.RISK_HIGH, detail.latestScore().riskLevel());
        assertEquals(28, detail.features().size());
        verify(scoringService).score(any());
    }

    @Test
    void listsTransactionsWithLatestScoresAndAlerts() {
        Txn txn = sampleTxn(11L, Constant.TXN_STATUS_SCORED);
        TxnScore score = sampleScore(21L, txn, Constant.RISK_MEDIUM, 0);
        Alert alert = new Alert();
        alert.setId(31L);
        alert.setScore(score);
        alert.setStatus(Constant.ALERT_STATUS_NEW);

        when(txnRepository.findAll(any(Specification.class), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(txn)));
        when(txnScoreRepository.findByTxnIdInOrderByScoredAtDescIdDesc(List.of(11L)))
                .thenReturn(List.of(score));
        when(alertRepository.findByScoreTxnIdInOrderByCreatedAtDescIdDesc(List.of(11L)))
                .thenReturn(List.of(alert));

        PagedResponse<TransactionSummaryResponse> page = transactionService.listTransactions(
                0, 20, "id", "desc", null, null, null, null, null, null
        );

        assertEquals(1, page.items().size());
        assertEquals(31L, page.items().get(0).alertId());
        assertEquals(Constant.RISK_MEDIUM, page.items().get(0).latestScore().riskLevel());
    }

    @Test
    void throwsNotFoundForMissingTransaction() {
        when(txnRepository.findById(999L)).thenReturn(Optional.empty());
        assertThrows(ResourceNotFoundException.class, () -> transactionService.getTransactionDetail(999L));
    }

    private TransactionCreateRequest sampleCreateRequest(Boolean scoreImmediately) {
        return new TransactionCreateRequest(
                BigDecimal.valueOf(150000), BigDecimal.valueOf(250),
                0.1, 0.1, 0.1, 0.1, 0.1, 0.1, 0.1,
                0.1, 0.1, 0.1, 0.1, 0.1, 0.1, 0.1,
                0.1, 0.1, 0.1, 0.1, 0.1, 0.1, 0.1,
                0.1, 0.1, 0.1, 0.1, 0.1, 0.1, 0.1,
                scoreImmediately
        );
    }

    private Txn sampleTxn(Long id, String status) {
        Txn txn = new Txn();
        txn.setId(id);
        txn.setSource(Constant.TXN_SOURCE_REALTIME);
        txn.setTimeSec(BigDecimal.valueOf(150000));
        txn.setAmount(new BigDecimal("250.00"));
        txn.setStatus(status);
        txn.setCreatedAt(LocalDateTime.now());
        return txn;
    }

    private TxnScore sampleScore(Long id, Txn txn, String riskLevel, int isFraud) {
        ModelVersion mv = new ModelVersion();
        mv.setId(1L);
        mv.setVersion("v1");

        TxnScore score = new TxnScore();
        score.setId(id);
        score.setTxn(txn);
        score.setModelVersion(mv);
        score.setAnomalyScore(new BigDecimal("92.00"));
        score.setFraudProbability(new BigDecimal("88.50"));
        score.setRuleScore(new BigDecimal("70.00"));
        score.setFinalScore(new BigDecimal("86.60"));
        score.setRiskLevel(riskLevel);
        score.setIsFraud(isFraud);
        score.setIsAnomaly(1);
        score.setPrediction(isFraud == 1 ? Constant.PREDICTION_FRAUD : Constant.PREDICTION_NORMAL);
        score.setTopFeatures("[{\"feature\":\"V14\",\"importance\":0.2}]");
        score.setScoredAt(LocalDateTime.now());
        return score;
    }
}
