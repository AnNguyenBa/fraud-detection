package com.fraud.detection.backend.service;

import com.fraud.detection.backend.common.Constant;
import com.fraud.detection.backend.exception.MlServiceException;
import com.fraud.detection.backend.exception.ResourceNotFoundException;
import com.fraud.detection.backend.model.dto.request.MlScoreRequest;
import com.fraud.detection.backend.model.dto.response.LocalExplanationFeature;
import com.fraud.detection.backend.model.dto.response.MlScoreFeature;
import com.fraud.detection.backend.model.dto.response.MlScoreResponse;
import com.fraud.detection.backend.model.dto.response.MlScoreResult;
import com.fraud.detection.backend.model.entity.Alert;
import com.fraud.detection.backend.model.entity.ModelVersion;
import com.fraud.detection.backend.model.entity.ScoreRuleHit;
import com.fraud.detection.backend.model.entity.Txn;
import com.fraud.detection.backend.model.entity.TxnScore;
import com.fraud.detection.backend.repository.AlertRepository;
import com.fraud.detection.backend.repository.ModelVersionRepository;
import com.fraud.detection.backend.repository.ScoreRuleHitRepository;
import com.fraud.detection.backend.repository.TxnRepository;
import com.fraud.detection.backend.repository.TxnScoreRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionOperations;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
public class ScoringService {

    private static final Logger logger = LoggerFactory.getLogger(ScoringService.class);
    private static final ObjectMapper SHARED_OBJECT_MAPPER = new ObjectMapper();
    private static final Set<String> REQUIRED_FIELDS = createRequiredFields();
    private static final BigDecimal HIGH_AMOUNT_THRESHOLD = new BigDecimal("2000.00");
    private static final BigDecimal ELEVATED_AMOUNT_THRESHOLD = new BigDecimal("500.00");

    private final MlScoringClient mlScoringClient;
    private final TxnRepository txnRepository;
    private final TxnScoreRepository txnScoreRepository;
    private final ModelVersionRepository modelVersionRepository;
    private final ScoreRuleHitRepository scoreRuleHitRepository;
    private final AlertRepository alertRepository;
    private final ExperimentService experimentService;
    private final TransactionOperations transactionOperations;
    private final ObjectMapper objectMapper;

    @Autowired
    public ScoringService(
            MlScoringClient mlScoringClient,
            TxnRepository txnRepository,
            TxnScoreRepository txnScoreRepository,
            ModelVersionRepository modelVersionRepository,
            ScoreRuleHitRepository scoreRuleHitRepository,
            AlertRepository alertRepository,
            ExperimentService experimentService,
            PlatformTransactionManager transactionManager
    ) {
        this(
                mlScoringClient,
                txnRepository,
                txnScoreRepository,
                modelVersionRepository,
                scoreRuleHitRepository,
                alertRepository,
                experimentService,
                createRequiresNewTemplate(transactionManager),
                SHARED_OBJECT_MAPPER
        );
    }

    ScoringService(
            MlScoringClient mlScoringClient,
            TxnRepository txnRepository,
            TxnScoreRepository txnScoreRepository,
            ModelVersionRepository modelVersionRepository,
            ScoreRuleHitRepository scoreRuleHitRepository,
            AlertRepository alertRepository,
            TransactionOperations transactionOperations,
            ObjectMapper objectMapper
    ) {
        this(
                mlScoringClient,
                txnRepository,
                txnScoreRepository,
                modelVersionRepository,
                scoreRuleHitRepository,
                alertRepository,
                null,
                transactionOperations,
                objectMapper
        );
    }

    ScoringService(
            MlScoringClient mlScoringClient,
            TxnRepository txnRepository,
            TxnScoreRepository txnScoreRepository,
            ModelVersionRepository modelVersionRepository,
            ScoreRuleHitRepository scoreRuleHitRepository,
            AlertRepository alertRepository,
            ExperimentService experimentService,
            TransactionOperations transactionOperations,
            ObjectMapper objectMapper
    ) {
        this.mlScoringClient = mlScoringClient;
        this.txnRepository = txnRepository;
        this.txnScoreRepository = txnScoreRepository;
        this.modelVersionRepository = modelVersionRepository;
        this.scoreRuleHitRepository = scoreRuleHitRepository;
        this.alertRepository = alertRepository;
        this.experimentService = experimentService;
        this.transactionOperations = transactionOperations;
        this.objectMapper = objectMapper;
    }

    private static TransactionOperations createRequiresNewTemplate(
            PlatformTransactionManager transactionManager
    ) {
        TransactionTemplate template = new TransactionTemplate(transactionManager);
        template.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        return template;
    }

    public MlScoreResponse score(MlScoreRequest request) {
        validateRequest(request);

        List<Txn> savedTxns = transactionOperations.execute(status -> persistPendingTransactions(request.transactions()));
        if (savedTxns == null || savedTxns.size() != request.transactions().size()) {
            throw new IllegalStateException("Không thể lưu danh sách giao dịch trước khi chấm điểm");
        }

        return scoreSavedTransactions(savedTxns, request, true);
    }

    public MlScoreResult scoreExistingTransaction(Long txnId) {
        Txn txn = txnRepository.findById(txnId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy giao dịch với ID: " + txnId));
        MlScoreRequest request = new MlScoreRequest(List.of(toTransactionMap(txn)));
        MlScoreResponse response = scoreSavedTransactions(List.of(txn), request, false);
        return response.results().get(0);
    }

    public Map<String, Object> getModelMetrics() {
        return mlScoringClient.getMetrics();
    }

    private MlScoreResponse scoreSavedTransactions(
            List<Txn> savedTxns,
            MlScoreRequest request,
            boolean isNewBatch
    ) {
        String correlationId = UUID.randomUUID().toString();
        String routingKey = savedTxns.isEmpty() || savedTxns.get(0).getId() == null
                ? correlationId
                : String.valueOf(savedTxns.get(0).getId());
        String targetVersion = experimentService != null
                ? experimentService.resolveTargetModelVersion(routingKey)
                : null;

        MlScoreResponse rawResponse;
        try {
            rawResponse = (targetVersion == null)
                    ? mlScoringClient.score(request)
                    : mlScoringClient.score(request, targetVersion, correlationId);
            validateResponse(rawResponse, savedTxns.size());
        } catch (RuntimeException ex) {
            markTransactionsFailed(savedTxns);
            throw ex;
        }

        return transactionOperations.execute(
                status -> persistScoringResults(savedTxns, rawResponse, correlationId, isNewBatch)
        );
    }

    private List<Txn> persistPendingTransactions(List<Map<String, Object>> transactions) {
        List<Txn> entities = new ArrayList<>(transactions.size());
        for (Map<String, Object> map : transactions) {
            entities.add(toEntity(map));
        }
        return txnRepository.saveAll(entities);
    }

    private void markTransactionsFailed(List<Txn> savedTxns) {
        try {
            transactionOperations.executeWithoutResult(status -> {
                for (Txn txn : savedTxns) {
                    txn.setStatus(Constant.TXN_STATUS_ERROR);
                }
                txnRepository.saveAll(savedTxns);
            });
        } catch (RuntimeException persistenceEx) {
            logger.warn("Không thể cập nhật trạng thái LOI_CHAM cho giao dịch", persistenceEx);
        }
    }

    private MlScoreResponse persistScoringResults(
            List<Txn> savedTxns,
            MlScoreResponse rawResponse,
            String fallbackCorrelationId,
            boolean isNewBatch
    ) {
        ModelVersion modelVersion = resolveModelVersion(rawResponse.modelVersion());
        LocalDateTime now = LocalDateTime.now();
        String effectiveCorrelationId = (rawResponse.correlationId() != null && !rawResponse.correlationId().isBlank())
                ? rawResponse.correlationId()
                : fallbackCorrelationId;
        BigDecimal batchLatency = rawResponse.latencyMs() != null
                ? BigDecimal.valueOf(rawResponse.latencyMs()).setScale(3, RoundingMode.HALF_UP)
                : null;

        Map<Long, TxnScore> existingScoresByTxnId = new LinkedHashMap<>();
        Map<Long, Alert> existingAlertsByScoreId = new LinkedHashMap<>();
        if (!isNewBatch && !savedTxns.isEmpty()) {
            List<Long> txnIds = savedTxns.stream().map(Txn::getId).toList();
            for (TxnScore existing : txnScoreRepository.findByTxnIdInAndModelVersionId(txnIds, modelVersion.getId())) {
                existingScoresByTxnId.put(existing.getTxn().getId(), existing);
            }
            if (!existingScoresByTxnId.isEmpty()) {
                List<Long> existingScoreIds = existingScoresByTxnId.values().stream()
                        .map(TxnScore::getId)
                        .toList();
                scoreRuleHitRepository.deleteByScoreIdIn(existingScoreIds);
                for (Alert existingAlert : alertRepository.findByScoreIdIn(existingScoreIds)) {
                    existingAlertsByScoreId.put(existingAlert.getScore().getId(), existingAlert);
                }
            }
        }

        int count = savedTxns.size();
        List<TxnScore> scoresToSave = new ArrayList<>(count);
        List<List<RuleEvaluationHit>> rowRuleHits = new ArrayList<>(count);
        List<Boolean> needsAlert = new ArrayList<>(count);
        List<String> riskLevels = new ArrayList<>(count);
        List<String> predictions = new ArrayList<>(count);
        List<Boolean> fraudFlags = new ArrayList<>(count);
        List<Boolean> anomalyFlags = new ArrayList<>(count);
        List<Double> resolvedThresholds = new ArrayList<>(count);
        List<List<LocalExplanationFeature>> rowLocalExplanations = new ArrayList<>(count);
        List<String> rowExplanationMethods = new ArrayList<>(count);
        List<BigDecimal> rowRuleScores = new ArrayList<>(count);
        List<BigDecimal> rowFinalScores = new ArrayList<>(count);

        for (int i = 0; i < count; i++) {
            Txn txn = savedTxns.get(i);
            MlScoreResult raw = rawResponse.results().get(i);

            boolean isFraud = raw.isFraud() != null
                    ? raw.isFraud()
                    : raw.fraudProbability() >= 50.0;
            boolean isAnomaly = raw.isAnomaly() != null
                    ? raw.isAnomaly()
                    : raw.anomalyScore() >= 99.8;
            String riskLevel = resolveRiskLevel(raw, isFraud, isAnomaly);
            String prediction = (raw.prediction() != null && !raw.prediction().isBlank())
                    ? raw.prediction()
                    : (isFraud ? Constant.PREDICTION_FRAUD : Constant.PREDICTION_NORMAL);
            Double resolvedThreshold = raw.thresholdUsed() != null
                    ? raw.thresholdUsed()
                    : rawResponse.thresholdUsed();
            List<LocalExplanationFeature> localExplanations = raw.localExplanations() != null
                    ? raw.localExplanations()
                    : List.of();
            String explanationMethod = raw.explanationMethod();

            List<RuleEvaluationHit> ruleHits = evaluateRules(txn, isFraud, isAnomaly);
            BigDecimal ruleScore = calculateRuleScore(ruleHits);
            BigDecimal anomalyScore = scaleScore(raw.anomalyScore());
            BigDecimal fraudProb = scaleScore(raw.fraudProbability());
            BigDecimal finalScore = calculateFinalScore(fraudProb, anomalyScore, ruleScore);

            TxnScore txnScore = existingScoresByTxnId.getOrDefault(txn.getId(), new TxnScore());
            txnScore.setTxn(txn);
            txnScore.setModelVersion(modelVersion);
            txnScore.setAnomalyScore(anomalyScore);
            txnScore.setFraudProbability(fraudProb);
            txnScore.setRuleScore(ruleScore);
            txnScore.setFinalScore(finalScore);
            txnScore.setRiskLevel(riskLevel);
            txnScore.setIsFraud(isFraud ? 1 : 0);
            txnScore.setIsAnomaly(isAnomaly ? 1 : 0);
            txnScore.setPrediction(prediction);
            txnScore.setThresholdUsed(resolvedThreshold != null
                    ? BigDecimal.valueOf(resolvedThreshold).setScale(6, RoundingMode.HALF_UP)
                    : null);
            txnScore.setLatencyMs(batchLatency);
            txnScore.setCorrelationId(effectiveCorrelationId);
            txnScore.setExplanationMethod(explanationMethod);
            txnScore.setLocalExplanations(serializeJson(localExplanations));
            txnScore.setTopFeatures(serializeTopFeatures(raw.topFeatures()));
            txnScore.setScoredAt(now);

            scoresToSave.add(txnScore);
            rowRuleHits.add(ruleHits);
            needsAlert.add(Constant.RISK_HIGH.equals(riskLevel) || isFraud);
            riskLevels.add(riskLevel);
            predictions.add(prediction);
            fraudFlags.add(isFraud);
            anomalyFlags.add(isAnomaly);
            resolvedThresholds.add(resolvedThreshold);
            rowLocalExplanations.add(localExplanations);
            rowExplanationMethods.add(explanationMethod);
            rowRuleScores.add(ruleScore);
            rowFinalScores.add(finalScore);

            txn.setStatus(Constant.TXN_STATUS_SCORED);
        }

        List<TxnScore> savedScores = txnScoreRepository.saveAll(scoresToSave);

        List<ScoreRuleHit> allRuleHits = new ArrayList<>();
        List<Alert> alertsToCreate = new ArrayList<>();
        List<Integer> alertRowIndices = new ArrayList<>();
        Long[] alertIds = new Long[count];

        for (int i = 0; i < count; i++) {
            TxnScore savedScore = savedScores.get(i);
            for (RuleEvaluationHit hit : rowRuleHits.get(i)) {
                ScoreRuleHit entity = new ScoreRuleHit();
                entity.setScore(savedScore);
                entity.setRuleCode(hit.ruleCode());
                entity.setPoints(hit.points());
                entity.setDetail(hit.detail());
                allRuleHits.add(entity);
            }

            if (Boolean.TRUE.equals(needsAlert.get(i))) {
                Alert existingAlert = savedScore.getId() != null
                        ? existingAlertsByScoreId.get(savedScore.getId())
                        : null;
                if (existingAlert != null) {
                    alertIds[i] = existingAlert.getId();
                } else {
                    Alert created = new Alert();
                    created.setScore(savedScore);
                    created.setStatus(Constant.ALERT_STATUS_NEW);
                    created.setCreatedAt(now);
                    alertsToCreate.add(created);
                    alertRowIndices.add(i);
                }
            }
        }

        if (!allRuleHits.isEmpty()) {
            scoreRuleHitRepository.saveAll(allRuleHits);
        }
        txnRepository.saveAll(savedTxns);

        if (!alertsToCreate.isEmpty()) {
            List<Alert> createdAlerts = alertRepository.saveAll(alertsToCreate);
            for (int j = 0; j < createdAlerts.size(); j++) {
                alertIds[alertRowIndices.get(j)] = createdAlerts.get(j).getId();
            }
        }

        List<MlScoreResult> enrichedResults = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            Txn txn = savedTxns.get(i);
            TxnScore savedScore = savedScores.get(i);
            MlScoreResult raw = rawResponse.results().get(i);

            enrichedResults.add(new MlScoreResult(
                    raw.anomalyScore(),
                    raw.fraudProbability(),
                    fraudFlags.get(i),
                    anomalyFlags.get(i),
                    riskLevels.get(i),
                    predictions.get(i),
                    resolvedThresholds.get(i),
                    raw.topFeatures(),
                    rowLocalExplanations.get(i),
                    rowExplanationMethods.get(i),
                    raw.modelVersion(),
                    txn.getId(),
                    savedScore.getId(),
                    alertIds[i],
                    rowRuleScores.get(i),
                    rowFinalScores.get(i),
                    savedScore.getScoredAt()
            ));
        }

        return new MlScoreResponse(
                rawResponse.status(),
                enrichedResults.size(),
                rawResponse.modelVersion(),
                rawResponse.thresholdUsed(),
                effectiveCorrelationId,
                rawResponse.latencyMs(),
                enrichedResults
        );
    }

    private ModelVersion resolveModelVersion(String version) {
        return modelVersionRepository.findByVersion(version)
                .orElseGet(() -> {
                    ModelVersion created = new ModelVersion();
                    created.setVersion(version);
                    created.setTrainedAt(LocalDateTime.now());
                    created.setNotes("Auto-registered from ML Service response");
                    return modelVersionRepository.save(created);
                });
    }

    private String resolveRiskLevel(MlScoreResult raw, boolean isFraud, boolean isAnomaly) {
        String level = raw.riskLevel();
        if (Constant.RISK_LOW.equals(level)
                || Constant.RISK_MEDIUM.equals(level)
                || Constant.RISK_HIGH.equals(level)) {
            return level;
        }
        if (raw.fraudProbability() >= 70.0 || (isFraud && raw.anomalyScore() >= 90.0)) {
            return Constant.RISK_HIGH;
        }
        if (raw.fraudProbability() >= 30.0 || isFraud || isAnomaly || raw.anomalyScore() >= 95.0) {
            return Constant.RISK_MEDIUM;
        }
        return Constant.RISK_LOW;
    }

    private List<RuleEvaluationHit> evaluateRules(Txn txn, boolean isFraud, boolean isAnomaly) {
        List<RuleEvaluationHit> hits = new ArrayList<>();
        if (txn.getAmount() != null && txn.getAmount().compareTo(HIGH_AMOUNT_THRESHOLD) >= 0) {
            hits.add(new RuleEvaluationHit(
                    "HIGH_AMOUNT",
                    new BigDecimal("30.00"),
                    "Số tiền giao dịch lớn (>= 2000)"
            ));
        } else if (txn.getAmount() != null && txn.getAmount().compareTo(ELEVATED_AMOUNT_THRESHOLD) >= 0) {
            hits.add(new RuleEvaluationHit(
                    "ELEVATED_AMOUNT",
                    new BigDecimal("15.00"),
                    "Số tiền giao dịch cao hơn ngưỡng thông thường (>= 500)"
            ));
        }
        if (isFraud) {
            hits.add(new RuleEvaluationHit(
                    "ML_FRAUD_PREDICTION",
                    new BigDecimal("40.00"),
                    "Mô hình Random Forest dự đoán giao dịch gian lận"
            ));
        }
        if (isAnomaly) {
            hits.add(new RuleEvaluationHit(
                    "ML_ANOMALY_ALERT",
                    new BigDecimal("30.00"),
                    "Mô hình Isolation Forest phát hiện điểm bất thường vượt ngưỡng"
            ));
        }
        return hits;
    }

    private BigDecimal calculateRuleScore(List<RuleEvaluationHit> hits) {
        BigDecimal total = BigDecimal.ZERO;
        for (RuleEvaluationHit hit : hits) {
            total = total.add(hit.points());
        }
        if (total.compareTo(new BigDecimal("100.00")) > 0) {
            return new BigDecimal("100.00");
        }
        return total.setScale(2, RoundingMode.HALF_UP);
    }

    private BigDecimal calculateFinalScore(
            BigDecimal fraudProb,
            BigDecimal anomalyScore,
            BigDecimal ruleScore
    ) {
        BigDecimal weighted = fraudProb.multiply(new BigDecimal("0.60"))
                .add(anomalyScore.multiply(new BigDecimal("0.25")))
                .add(ruleScore.multiply(new BigDecimal("0.15")));
        if (weighted.compareTo(BigDecimal.ZERO) < 0) {
            return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }
        if (weighted.compareTo(new BigDecimal("100.00")) > 0) {
            return new BigDecimal("100.00");
        }
        return weighted.setScale(2, RoundingMode.HALF_UP);
    }

    private BigDecimal scaleScore(Double value) {
        return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP);
    }

    private String serializeTopFeatures(List<MlScoreFeature> topFeatures) {
        return serializeJson(topFeatures == null ? List.of() : topFeatures);
    }

    private String serializeJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value == null ? List.of() : value);
        } catch (JacksonException ex) {
            logger.warn("Không thể serialize dữ liệu sang JSON", ex);
            return "[]";
        }
    }

    private Txn toEntity(Map<String, Object> map) {
        Txn txn = new Txn();
        txn.setSource(Constant.TXN_SOURCE_REALTIME);
        txn.setStatus(Constant.TXN_STATUS_PENDING);
        txn.setTimeSec(BigDecimal.valueOf(asDouble(map, "time")));
        txn.setAmount(BigDecimal.valueOf(asDouble(map, "amount")).setScale(2, RoundingMode.HALF_UP));
        txn.setV1(asDouble(map, "v1"));
        txn.setV2(asDouble(map, "v2"));
        txn.setV3(asDouble(map, "v3"));
        txn.setV4(asDouble(map, "v4"));
        txn.setV5(asDouble(map, "v5"));
        txn.setV6(asDouble(map, "v6"));
        txn.setV7(asDouble(map, "v7"));
        txn.setV8(asDouble(map, "v8"));
        txn.setV9(asDouble(map, "v9"));
        txn.setV10(asDouble(map, "v10"));
        txn.setV11(asDouble(map, "v11"));
        txn.setV12(asDouble(map, "v12"));
        txn.setV13(asDouble(map, "v13"));
        txn.setV14(asDouble(map, "v14"));
        txn.setV15(asDouble(map, "v15"));
        txn.setV16(asDouble(map, "v16"));
        txn.setV17(asDouble(map, "v17"));
        txn.setV18(asDouble(map, "v18"));
        txn.setV19(asDouble(map, "v19"));
        txn.setV20(asDouble(map, "v20"));
        txn.setV21(asDouble(map, "v21"));
        txn.setV22(asDouble(map, "v22"));
        txn.setV23(asDouble(map, "v23"));
        txn.setV24(asDouble(map, "v24"));
        txn.setV25(asDouble(map, "v25"));
        txn.setV26(asDouble(map, "v26"));
        txn.setV27(asDouble(map, "v27"));
        txn.setV28(asDouble(map, "v28"));
        txn.setCreatedAt(LocalDateTime.now());
        return txn;
    }

    private double asDouble(Map<String, Object> map, String key) {
        return ((Number) map.get(key)).doubleValue();
    }

    private Map<String, Object> toTransactionMap(Txn txn) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("time", txn.getTimeSec() != null ? txn.getTimeSec().doubleValue() : 0.0);
        map.put("amount", txn.getAmount() != null ? txn.getAmount().doubleValue() : 0.0);
        map.put("v1", valueOrZero(txn.getV1()));
        map.put("v2", valueOrZero(txn.getV2()));
        map.put("v3", valueOrZero(txn.getV3()));
        map.put("v4", valueOrZero(txn.getV4()));
        map.put("v5", valueOrZero(txn.getV5()));
        map.put("v6", valueOrZero(txn.getV6()));
        map.put("v7", valueOrZero(txn.getV7()));
        map.put("v8", valueOrZero(txn.getV8()));
        map.put("v9", valueOrZero(txn.getV9()));
        map.put("v10", valueOrZero(txn.getV10()));
        map.put("v11", valueOrZero(txn.getV11()));
        map.put("v12", valueOrZero(txn.getV12()));
        map.put("v13", valueOrZero(txn.getV13()));
        map.put("v14", valueOrZero(txn.getV14()));
        map.put("v15", valueOrZero(txn.getV15()));
        map.put("v16", valueOrZero(txn.getV16()));
        map.put("v17", valueOrZero(txn.getV17()));
        map.put("v18", valueOrZero(txn.getV18()));
        map.put("v19", valueOrZero(txn.getV19()));
        map.put("v20", valueOrZero(txn.getV20()));
        map.put("v21", valueOrZero(txn.getV21()));
        map.put("v22", valueOrZero(txn.getV22()));
        map.put("v23", valueOrZero(txn.getV23()));
        map.put("v24", valueOrZero(txn.getV24()));
        map.put("v25", valueOrZero(txn.getV25()));
        map.put("v26", valueOrZero(txn.getV26()));
        map.put("v27", valueOrZero(txn.getV27()));
        map.put("v28", valueOrZero(txn.getV28()));
        return map;
    }

    private double valueOrZero(Double value) {
        return value != null ? value : 0.0;
    }

    private void validateRequest(MlScoreRequest request) {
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
    }

    private void validateTransaction(
            Map<String, Object> transaction,
            int index
    ) {
        if (transaction == null) {
            throw new MlServiceException(
                    "Giao dịch thứ " + (index + 1) + " không hợp lệ",
                    HttpStatus.BAD_REQUEST
            );
        }

        if (!transaction.keySet().equals(REQUIRED_FIELDS)) {
            throw new MlServiceException(
                    "Giao dịch thứ " + (index + 1)
                            + " phải có đúng các trường time, amount, v1-v28",
                    HttpStatus.BAD_REQUEST
            );
        }

        for (String field : REQUIRED_FIELDS) {
            Object value = transaction.get(field);
            if (!(value instanceof Number number)
                    || !Double.isFinite(number.doubleValue())) {
                throw new MlServiceException(
                        "Giá trị " + field
                                + " của giao dịch thứ " + (index + 1)
                                + " không hợp lệ",
                        HttpStatus.BAD_REQUEST
                );
            }
        }

        if (asDouble(transaction, "time") < 0
                || asDouble(transaction, "amount") < 0) {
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

    private record RuleEvaluationHit(String ruleCode, BigDecimal points, String detail) {
    }
}
