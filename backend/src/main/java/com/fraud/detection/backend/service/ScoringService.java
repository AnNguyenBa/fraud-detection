package com.fraud.detection.backend.service;

import com.fraud.detection.backend.exception.MlServiceException;
import com.fraud.detection.backend.model.dto.request.MlScoreRequest;
import com.fraud.detection.backend.model.dto.response.MlScoreFeature;
import com.fraud.detection.backend.model.dto.response.MlScoreResponse;
import com.fraud.detection.backend.model.dto.response.MlScoreResult;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.util.HashSet;
import java.util.Set;

@Service
public class ScoringService {

    private final MlScoringClient mlScoringClient;

    private static final Set<String> REQUIRED_FIELDS =
            createRequiredFields();

    public ScoringService(MlScoringClient mlScoringClient) {
        this.mlScoringClient = mlScoringClient;
    }

    public MlScoreResponse score(MlScoreRequest request) {

        if (request == null || request.transactions() == null
                || request.transactions().isEmpty()) {
            throw new MlServiceException(
                    "Danh sách giao dịch không được để trống",
                    HttpStatus.BAD_REQUEST
            );
        }

        if (request.transactions().size() > 1000) {
            throw new MlServiceException(
                    "Tối đa 1000 giao dịch mỗi lần",
                    HttpStatus.BAD_REQUEST
            );
        }

        for (int i = 0; i < request.transactions().size(); i++) {
            validateTransaction(request.transactions().get(i), i);
        }

        MlScoreResponse response = mlScoringClient.score(request);
        validateResponse(response, request.transactions().size());
        return response;
    }

    private void validateTransaction(
            JsonNode transaction,
            int index
    ) {
        if (transaction == null || !transaction.isObject()) {
            throw new MlServiceException(
                    "Giao dịch thứ " + (index + 1) + " không hợp lệ",
                    HttpStatus.BAD_REQUEST
            );
        }

        Set<String> fields = new HashSet<>();
        transaction.fieldNames().forEachRemaining(fields::add);
        if (!fields.equals(REQUIRED_FIELDS)) {
            throw new MlServiceException(
                    "Giao dịch thứ " + (index + 1)
                            + " phải có đúng các trường time, amount, v1-v28",
                    HttpStatus.BAD_REQUEST
            );
        }

        for (String field : REQUIRED_FIELDS) {
            JsonNode value = transaction.get(field);
            if (value == null || !value.isNumber()
                    || !Double.isFinite(value.doubleValue())) {
                throw new MlServiceException(
                        "Giá trị " + field
                                + " của giao dịch thứ " + (index + 1)
                                + " không hợp lệ",
                        HttpStatus.BAD_REQUEST
                );
            }
        }

        if (transaction.get("time").doubleValue() < 0
                || transaction.get("amount").doubleValue() < 0) {
            throw new MlServiceException(
                    "Time và Amount không được âm",
                    HttpStatus.BAD_REQUEST
            );
        }
    }

    private void validateResponse(MlScoreResponse response, int expectedTotal) {
        if (response == null
                || !"SUCCESS".equals(response.status())
                || response.total() == null
                || response.total() != expectedTotal
                || response.results() == null
                || response.results().size() != expectedTotal
                || response.modelVersion() == null
                || response.modelVersion().isBlank()) {
            throw invalidMlResponse();
        }

        for (MlScoreResult result : response.results()) {
            if (result == null
                    || !isValidScore(result.anomalyScore())
                    || !isValidScore(result.fraudProbability())
                    || result.modelVersion() == null
                    || result.modelVersion().isBlank()
                    || result.topFeatures() == null) {
                throw invalidMlResponse();
            }

            for (MlScoreFeature feature : result.topFeatures()) {
                if (feature == null
                        || feature.feature() == null
                        || feature.feature().isBlank()
                        || feature.importance() == null
                        || !Double.isFinite(feature.importance())
                        || feature.importance() < 0) {
                    throw invalidMlResponse();
                }
            }
        }
    }

    private boolean isValidScore(Double score) {
        return score != null && Double.isFinite(score)
                && score >= 0 && score <= 100;
    }

    private MlServiceException invalidMlResponse() {
        return new MlServiceException(
                "ML Service trả về response không hợp lệ",
                HttpStatus.BAD_GATEWAY
        );
    }

    private static Set<String> createRequiredFields() {

        Set<String> fields = new HashSet<>();

        fields.add("time");
        fields.add("amount");

        for (int i = 1; i <= 28; i++) {
            fields.add("v" + i);
        }

        return Set.copyOf(fields);
    }
}
