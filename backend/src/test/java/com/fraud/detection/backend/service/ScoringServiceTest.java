package com.fraud.detection.backend.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fraud.detection.backend.exception.MlServiceException;
import com.fraud.detection.backend.model.dto.request.MlScoreRequest;
import com.fraud.detection.backend.model.dto.response.MlScoreFeature;
import com.fraud.detection.backend.model.dto.response.MlScoreResponse;
import com.fraud.detection.backend.model.dto.response.MlScoreResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ScoringServiceTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private MlScoringClient mlScoringClient;
    private ScoringService scoringService;

    @BeforeEach
    void setUp() {
        mlScoringClient = mock(MlScoringClient.class);
        scoringService = new ScoringService(mlScoringClient);
    }

    @Test
    void forwardsValidTransactionAndReturnsRawScores() {
        MlScoreRequest request = new MlScoreRequest(List.of(transaction()));
        MlScoreResponse expected = new MlScoreResponse(
                "SUCCESS",
                1,
                "fraud_detection_v1",
                List.of(new MlScoreResult(
                        40.0,
                        75.0,
                        List.of(new MlScoreFeature("v14", 0.25)),
                        "fraud_detection_v1"
                ))
        );
        when(mlScoringClient.score(request)).thenReturn(expected);

        assertEquals(expected, scoringService.score(request));
        verify(mlScoringClient).score(request);
    }

    @Test
    void rejectsBooleanFeatureBeforeCallingMlService() {
        ObjectNode transaction = transaction();
        transaction.put("v14", true);
        MlScoreRequest request = new MlScoreRequest(List.of(transaction));

        MlServiceException exception = assertThrows(
                MlServiceException.class,
                () -> scoringService.score(request)
        );

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatus());
        verify(mlScoringClient, never()).score(request);
    }

    @Test
    void rejectsUnexpectedFieldsBeforeCallingMlService() {
        ObjectNode transaction = transaction();
        transaction.put("unexpected", 1);
        MlScoreRequest request = new MlScoreRequest(List.of(transaction));

        assertThrows(
                MlServiceException.class,
                () -> scoringService.score(request)
        );
        verify(mlScoringClient, never()).score(request);
    }

    @Test
    void rejectsOutOfRangeMlScore() {
        MlScoreRequest request = new MlScoreRequest(List.of(transaction()));
        when(mlScoringClient.score(request)).thenReturn(new MlScoreResponse(
                "SUCCESS",
                1,
                "fraud_detection_v1",
                List.of(new MlScoreResult(
                        40.0,
                        101.0,
                        List.of(),
                        "fraud_detection_v1"
                ))
        ));

        MlServiceException exception = assertThrows(
                MlServiceException.class,
                () -> scoringService.score(request)
        );

        assertEquals(HttpStatus.BAD_GATEWAY, exception.getStatus());
    }

    private ObjectNode transaction() {
        ObjectNode transaction = objectMapper.createObjectNode()
                .put("time", 1000)
                .put("amount", 250.5);
        for (int i = 1; i <= 28; i++) {
            transaction.put("v" + i, 0.1);
        }
        return transaction;
    }
}
