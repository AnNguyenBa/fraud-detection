package com.fraud.detection.backend.service;

import tools.jackson.databind.ObjectMapper;
import com.fraud.detection.backend.common.Constant;
import com.fraud.detection.backend.exception.MlServiceException;
import com.fraud.detection.backend.model.dto.request.MlScoreRequest;
import com.fraud.detection.backend.model.dto.response.MlScoreFeature;
import com.fraud.detection.backend.model.dto.response.MlScoreResponse;
import com.fraud.detection.backend.model.dto.response.MlScoreResult;
import com.fraud.detection.backend.model.entity.Alert;
import com.fraud.detection.backend.model.entity.ModelVersion;
import com.fraud.detection.backend.model.entity.Txn;
import com.fraud.detection.backend.model.entity.TxnScore;
import com.fraud.detection.backend.repository.AlertRepository;
import com.fraud.detection.backend.repository.ModelVersionRepository;
import com.fraud.detection.backend.repository.ScoreRuleHitRepository;
import com.fraud.detection.backend.repository.TxnRepository;
import com.fraud.detection.backend.repository.TxnScoreRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.support.TransactionOperations;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyIterable;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ScoringServiceTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private MlScoringClient mlScoringClient;
    private TxnRepository txnRepository;
    private TxnScoreRepository txnScoreRepository;
    private ModelVersionRepository modelVersionRepository;
    private ScoreRuleHitRepository scoreRuleHitRepository;
    private AlertRepository alertRepository;
    private ScoringService scoringService;

    @BeforeEach
    void setUp() {
        mlScoringClient = mock(MlScoringClient.class);
        txnRepository = mock(TxnRepository.class);
        txnScoreRepository = mock(TxnScoreRepository.class);
        modelVersionRepository = mock(ModelVersionRepository.class);
        scoreRuleHitRepository = mock(ScoreRuleHitRepository.class);
        alertRepository = mock(AlertRepository.class);

        AtomicLong txnSeq = new AtomicLong(100);
        when(txnRepository.save(any(Txn.class))).thenAnswer(inv -> {
            Txn txn = inv.getArgument(0);
            if (txn.getId() == null) {
                txn.setId(txnSeq.incrementAndGet());
            }
            return txn;
        });
        when(txnRepository.saveAll(anyIterable())).thenAnswer(inv -> {
            List<Txn> list = new java.util.ArrayList<>();
            for (Object item : (Iterable<?>) inv.getArgument(0)) {
                Txn txn = (Txn) item;
                if (txn.getId() == null) {
                    txn.setId(txnSeq.incrementAndGet());
                }
                list.add(txn);
            }
            return list;
        });
        when(modelVersionRepository.findByVersion(any())).thenAnswer(inv -> {
            ModelVersion mv = new ModelVersion();
            mv.setId(1L);
            mv.setVersion(inv.getArgument(0));
            return Optional.of(mv);
        });
        when(txnScoreRepository.findByTxnIdAndModelVersionId(any(), any())).thenReturn(Optional.empty());
        when(txnScoreRepository.save(any(TxnScore.class))).thenAnswer(inv -> {
            TxnScore score = inv.getArgument(0);
            if (score.getId() == null) {
                score.setId(200L);
            }
            return score;
        });
        AtomicLong scoreSeq = new AtomicLong(200);
        when(txnScoreRepository.saveAll(anyIterable())).thenAnswer(inv -> {
            List<TxnScore> list = new java.util.ArrayList<>();
            for (Object item : (Iterable<?>) inv.getArgument(0)) {
                TxnScore score = (TxnScore) item;
                if (score.getId() == null) {
                    score.setId(scoreSeq.incrementAndGet());
                }
                list.add(score);
            }
            return list;
        });
        when(alertRepository.findByScoreId(any())).thenReturn(Optional.empty());
        when(alertRepository.save(any(Alert.class))).thenAnswer(inv -> {
            Alert alert = inv.getArgument(0);
            if (alert.getId() == null) {
                alert.setId(300L);
            }
            return alert;
        });
        AtomicLong alertSeq = new AtomicLong(300);
        when(alertRepository.saveAll(anyIterable())).thenAnswer(inv -> {
            List<Alert> list = new java.util.ArrayList<>();
            for (Object item : (Iterable<?>) inv.getArgument(0)) {
                Alert alert = (Alert) item;
                if (alert.getId() == null) {
                    alert.setId(alertSeq.incrementAndGet());
                }
                list.add(alert);
            }
            return list;
        });

        scoringService = new ScoringService(
                mlScoringClient,
                txnRepository,
                txnScoreRepository,
                modelVersionRepository,
                scoreRuleHitRepository,
                alertRepository,
                TransactionOperations.withoutTransaction(),
                objectMapper
        );
    }

    @Test
    void forwardsValidTransactionPersistsScoreAndCreatesAlertForHighRisk() {
        MlScoreRequest request = new MlScoreRequest(List.of(transaction()));
        MlScoreResponse mlResponse = new MlScoreResponse(
                "SUCCESS",
                1,
                "v1",
                List.of(new MlScoreResult(
                        40.0,
                        75.0,
                        true,
                        false,
                        Constant.RISK_HIGH,
                        Constant.PREDICTION_FRAUD,
                        List.of(new MlScoreFeature("V14", 0.25)),
                        "v1",
                        null,
                        null,
                        null,
                        null,
                        null,
                        null
                ))
        );
        when(mlScoringClient.score(request)).thenReturn(mlResponse);

        MlScoreResponse actual = scoringService.score(request);

        assertEquals("SUCCESS", actual.status());
        assertEquals(1, actual.total());
        assertEquals("v1", actual.modelVersion());
        MlScoreResult result = actual.results().get(0);
        assertEquals(75.0, result.fraudProbability());
        assertEquals(40.0, result.anomalyScore());
        assertEquals(Boolean.TRUE, result.isFraud());
        assertEquals(Constant.RISK_HIGH, result.riskLevel());
        assertNotNull(result.txnId());
        assertNotNull(result.scoreId());
        assertNotNull(result.alertId());

        verify(mlScoringClient).score(request);
        verify(txnScoreRepository).saveAll(anyIterable());
        verify(alertRepository).saveAll(anyIterable());
        verify(txnRepository, times(2)).saveAll(anyIterable());
    }

    @Test
    void lowRiskTransactionDoesNotCreateAlert() {
        MlScoreRequest request = new MlScoreRequest(List.of(transaction()));
        MlScoreResponse mlResponse = new MlScoreResponse(
                "SUCCESS",
                1,
                "v1",
                List.of(new MlScoreResult(
                        12.0,
                        3.5,
                        false,
                        false,
                        Constant.RISK_LOW,
                        Constant.PREDICTION_NORMAL,
                        List.of(new MlScoreFeature("V14", 0.25)),
                        "v1",
                        null,
                        null,
                        null,
                        null,
                        null,
                        null
                ))
        );
        when(mlScoringClient.score(request)).thenReturn(mlResponse);

        MlScoreResponse actual = scoringService.score(request);

        assertNull(actual.results().get(0).alertId());
        verify(alertRepository, never()).save(any(Alert.class));
        verify(alertRepository, never()).saveAll(anyIterable());
    }

    @Test
    void rejectsBooleanFeatureBeforeCallingMlService() {
        Map<String, Object> transaction = transaction();
        transaction.put("v14", true);
        MlScoreRequest request = new MlScoreRequest(List.of(transaction));

        MlServiceException exception = assertThrows(
                MlServiceException.class,
                () -> scoringService.score(request)
        );

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatus());
        verify(mlScoringClient, never()).score(request);
        verify(txnRepository, never()).save(any(Txn.class));
    }

    @Test
    void rejectsUnexpectedFieldsBeforeCallingMlService() {
        Map<String, Object> transaction = transaction();
        transaction.put("unexpected", 1);
        MlScoreRequest request = new MlScoreRequest(List.of(transaction));

        assertThrows(
                MlServiceException.class,
                () -> scoringService.score(request)
        );
        verify(mlScoringClient, never()).score(request);
    }

    @Test
    void marksSavedTransactionAsErrorWhenMlResponseInvalid() {
        MlScoreRequest request = new MlScoreRequest(List.of(transaction()));
        when(mlScoringClient.score(request)).thenReturn(new MlScoreResponse(
                "SUCCESS",
                1,
                "v1",
                List.of(new MlScoreResult(
                        40.0,
                        101.0,
                        List.of(),
                        "v1"
                ))
        ));

        MlServiceException exception = assertThrows(
                MlServiceException.class,
                () -> scoringService.score(request)
        );

        assertEquals(HttpStatus.BAD_GATEWAY, exception.getStatus());
        verify(txnRepository, times(2)).saveAll(anyIterable());
    }

    private Map<String, Object> transaction() {
        Map<String, Object> transaction = new LinkedHashMap<>();
        transaction.put("time", 1000);
        transaction.put("amount", 250.5);
        for (int i = 1; i <= 28; i++) {
            transaction.put("v" + i, 0.1);
        }
        return transaction;
    }
}
