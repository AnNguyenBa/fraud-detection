package com.fraud.detection.backend.service;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;
import com.fraud.detection.backend.common.Constant;
import com.fraud.detection.backend.exception.ResourceNotFoundException;
import com.fraud.detection.backend.model.dto.request.MlScoreRequest;
import com.fraud.detection.backend.model.dto.request.TransactionCreateRequest;
import com.fraud.detection.backend.model.dto.response.AlertReviewResponse;
import com.fraud.detection.backend.model.dto.response.AlertSummaryResponse;
import com.fraud.detection.backend.model.dto.response.LocalExplanationFeature;
import com.fraud.detection.backend.model.dto.response.MlScoreFeature;
import com.fraud.detection.backend.model.dto.response.MlScoreResponse;
import com.fraud.detection.backend.model.dto.response.PagedResponse;
import com.fraud.detection.backend.model.dto.response.RuleHitResponse;
import com.fraud.detection.backend.model.dto.response.TransactionDetailResponse;
import com.fraud.detection.backend.model.dto.response.TransactionScoreSummaryResponse;
import com.fraud.detection.backend.model.dto.response.TransactionSummaryResponse;
import com.fraud.detection.backend.model.entity.Alert;
import com.fraud.detection.backend.model.entity.AlertReview;
import com.fraud.detection.backend.model.entity.ScoreRuleHit;
import com.fraud.detection.backend.model.entity.Txn;
import com.fraud.detection.backend.model.entity.TxnScore;
import com.fraud.detection.backend.repository.AlertRepository;
import com.fraud.detection.backend.repository.AlertReviewRepository;
import com.fraud.detection.backend.repository.ScoreRuleHitRepository;
import com.fraud.detection.backend.repository.TxnRepository;
import com.fraud.detection.backend.repository.TxnScoreRepository;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class TransactionService {

    private static final Set<String> ALLOWED_SORT_FIELDS = Set.of(
            "id", "timeSec", "amount", "status", "createdAt"
    );

    private static final ObjectMapper SHARED_OBJECT_MAPPER = new ObjectMapper();

    private final TxnRepository txnRepository;
    private final TxnScoreRepository txnScoreRepository;
    private final ScoreRuleHitRepository scoreRuleHitRepository;
    private final AlertRepository alertRepository;
    private final AlertReviewRepository alertReviewRepository;
    private final ScoringService scoringService;
    private final ObjectMapper objectMapper = SHARED_OBJECT_MAPPER;

    public TransactionDetailResponse createTransaction(TransactionCreateRequest request) {
        validateFiniteFeatures(request);

        if (request.shouldScoreImmediately()) {
            MlScoreResponse response = scoringService.score(
                    new MlScoreRequest(List.of(toJsonNode(request)))
            );
            Long txnId = response.results().get(0).txnId();
            return getTransactionDetail(txnId);
        }

        Txn saved = savePendingTransaction(request);
        return getTransactionDetail(saved.getId());
    }

    @Transactional
    protected Txn savePendingTransaction(TransactionCreateRequest request) {
        Txn txn = new Txn();
        txn.setSource(Constant.TXN_SOURCE_REALTIME);
        txn.setStatus(Constant.TXN_STATUS_PENDING);
        txn.setTimeSec(request.time());
        txn.setAmount(request.amount().setScale(2, RoundingMode.HALF_UP));
        txn.setV1(request.v1());
        txn.setV2(request.v2());
        txn.setV3(request.v3());
        txn.setV4(request.v4());
        txn.setV5(request.v5());
        txn.setV6(request.v6());
        txn.setV7(request.v7());
        txn.setV8(request.v8());
        txn.setV9(request.v9());
        txn.setV10(request.v10());
        txn.setV11(request.v11());
        txn.setV12(request.v12());
        txn.setV13(request.v13());
        txn.setV14(request.v14());
        txn.setV15(request.v15());
        txn.setV16(request.v16());
        txn.setV17(request.v17());
        txn.setV18(request.v18());
        txn.setV19(request.v19());
        txn.setV20(request.v20());
        txn.setV21(request.v21());
        txn.setV22(request.v22());
        txn.setV23(request.v23());
        txn.setV24(request.v24());
        txn.setV25(request.v25());
        txn.setV26(request.v26());
        txn.setV27(request.v27());
        txn.setV28(request.v28());
        txn.setCreatedAt(LocalDateTime.now());
        return txnRepository.save(txn);
    }

    @Transactional(readOnly = true)
    public PagedResponse<TransactionSummaryResponse> listTransactions(
            int page,
            int size,
            String sortBy,
            String sortDir,
            String status,
            String source,
            String riskLevel,
            String search,
            BigDecimal minAmount,
            BigDecimal maxAmount
    ) {
        int safePage = Math.max(page, 0);
        int safeSize = Math.min(Math.max(size, 1), 100);
        String resolvedSort = (sortBy != null && ALLOWED_SORT_FIELDS.contains(sortBy)) ? sortBy : "id";
        Sort.Direction direction = "asc".equalsIgnoreCase(sortDir) ? Sort.Direction.ASC : Sort.Direction.DESC;
        Pageable pageable = PageRequest.of(safePage, safeSize, Sort.by(direction, resolvedSort));

        Specification<Txn> spec = buildSpecification(status, source, riskLevel, search, minAmount, maxAmount);
        Page<Txn> txnPage = txnRepository.findAll(spec, pageable);

        List<Txn> txns = txnPage.getContent();
        if (txns.isEmpty()) {
            return new PagedResponse<>(List.of(), safePage, safeSize, txnPage.getTotalElements(), txnPage.getTotalPages());
        }

        List<Long> txnIds = txns.stream().map(Txn::getId).toList();
        Map<Long, TxnScore> latestScores = new LinkedHashMap<>();
        for (TxnScore score : txnScoreRepository.findByTxnIdInOrderByScoredAtDescIdDesc(txnIds)) {
            latestScores.putIfAbsent(score.getTxn().getId(), score);
        }

        Map<Long, Alert> alertsByTxnId = new LinkedHashMap<>();
        for (Alert alert : alertRepository.findByScoreTxnIdInOrderByCreatedAtDescIdDesc(txnIds)) {
            alertsByTxnId.putIfAbsent(alert.getScore().getTxn().getId(), alert);
        }

        List<TransactionSummaryResponse> items = txns.stream()
                .map(txn -> toSummaryResponse(
                        txn,
                        latestScores.get(txn.getId()),
                        alertsByTxnId.get(txn.getId())
                ))
                .toList();

        return new PagedResponse<>(
                items,
                txnPage.getNumber(),
                txnPage.getSize(),
                txnPage.getTotalElements(),
                txnPage.getTotalPages()
        );
    }

    @Transactional(readOnly = true)
    public TransactionDetailResponse getTransactionDetail(Long id) {
        Txn txn = txnRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy giao dịch với ID: " + id));
        return buildTransactionDetail(txn, null, null);
    }

    @Transactional(readOnly = true)
    public TransactionDetailResponse getTransactionDetailWithPreloadedAlert(
            Txn txn,
            Alert preloadedAlert,
            AlertReviewResponse preloadedLatestReview
    ) {
        return buildTransactionDetail(txn, preloadedAlert, preloadedLatestReview);
    }

    private TransactionDetailResponse buildTransactionDetail(
            Txn txn,
            Alert preloadedAlert,
            AlertReviewResponse preloadedLatestReview
    ) {
        List<TxnScore> scoreEntities = txnScoreRepository.findByTxnIdOrderByScoredAtDescIdDesc(txn.getId());
        Map<Long, List<ScoreRuleHit>> hitsByScoreId = loadRuleHitsGroupedByScoreId(scoreEntities);
        List<TransactionScoreSummaryResponse> scoreHistory = scoreEntities.stream()
                .map(score -> toScoreSummary(score, hitsByScoreId.getOrDefault(score.getId(), List.of())))
                .toList();

        TransactionScoreSummaryResponse latestScore = scoreHistory.isEmpty() ? null : scoreHistory.get(0);

        AlertSummaryResponse alertSummary = null;
        if (!scoreEntities.isEmpty()) {
            Long latestScoreId = scoreEntities.get(0).getId();
            if (preloadedAlert != null
                    && preloadedAlert.getScore() != null
                    && latestScoreId != null
                    && latestScoreId.equals(preloadedAlert.getScore().getId())) {
                alertSummary = toAlertSummary(preloadedAlert, preloadedLatestReview);
            } else {
                Alert alert = alertRepository.findByScoreId(latestScoreId).orElse(null);
                if (alert != null) {
                    List<AlertReview> reviews = alertReviewRepository.findByAlertIdOrderByReviewedAtDesc(alert.getId());
                    AlertReviewResponse latestReview = reviews.isEmpty() ? null : toReviewResponse(reviews.get(0));
                    alertSummary = toAlertSummary(alert, latestReview);
                }
            }
        }

        return new TransactionDetailResponse(
                txn.getId(),
                txn.getSource(),
                txn.getSourceSystem(),
                txn.getSourceTransactionId(),
                txn.getTimeSec(),
                txn.getAmount(),
                txn.getStatus(),
                txn.getClassLabel(),
                txn.getCreatedAt(),
                extractFeaturesMap(txn),
                latestScore,
                scoreHistory,
                alertSummary
        );
    }

    @Transactional(readOnly = true)
    public List<TransactionScoreSummaryResponse> getScoreHistory(Long txnId) {
        if (!txnRepository.existsById(txnId)) {
            throw new ResourceNotFoundException("Không tìm thấy giao dịch với ID: " + txnId);
        }
        List<TxnScore> scoreEntities = txnScoreRepository.findByTxnIdOrderByScoredAtDescIdDesc(txnId);
        Map<Long, List<ScoreRuleHit>> hitsByScoreId = loadRuleHitsGroupedByScoreId(scoreEntities);
        return scoreEntities.stream()
                .map(score -> toScoreSummary(score, hitsByScoreId.getOrDefault(score.getId(), List.of())))
                .toList();
    }

    private Map<Long, List<ScoreRuleHit>> loadRuleHitsGroupedByScoreId(List<TxnScore> scores) {
        if (scores == null || scores.isEmpty()) {
            return Map.of();
        }
        List<Long> scoreIds = scores.stream()
                .map(TxnScore::getId)
                .filter(id -> id != null)
                .toList();
        if (scoreIds.isEmpty()) {
            return Map.of();
        }
        Map<Long, List<ScoreRuleHit>> grouped = new LinkedHashMap<>();
        for (ScoreRuleHit hit : scoreRuleHitRepository.findByScoreIdIn(scoreIds)) {
            if (hit.getScore() != null && hit.getScore().getId() != null) {
                grouped.computeIfAbsent(hit.getScore().getId(), k -> new ArrayList<>()).add(hit);
            }
        }
        return grouped;
    }

    public TransactionDetailResponse scoreExistingTransaction(Long txnId) {
        scoringService.scoreExistingTransaction(txnId);
        return getTransactionDetail(txnId);
    }

    public TransactionSummaryResponse toSummaryResponse(Txn txn, TxnScore latestScore, Alert alert) {
        return new TransactionSummaryResponse(
                txn.getId(),
                txn.getSource(),
                txn.getSourceSystem(),
                txn.getSourceTransactionId(),
                txn.getTimeSec(),
                txn.getAmount(),
                txn.getStatus(),
                txn.getCreatedAt(),
                latestScore == null ? null : toScoreSummary(latestScore, List.of()),
                alert == null ? null : alert.getId(),
                alert == null ? null : alert.getStatus()
        );
    }

    public TransactionScoreSummaryResponse toScoreSummary(TxnScore score, List<ScoreRuleHit> ruleHits) {
        boolean isFraud = score.getIsFraud() != null
                ? score.getIsFraud() == 1
                : score.getFraudProbability().compareTo(new BigDecimal("50.00")) >= 0;
        boolean isAnomaly = score.getIsAnomaly() != null
                ? score.getIsAnomaly() == 1
                : score.getAnomalyScore().compareTo(new BigDecimal("99.80")) >= 0;
        String prediction = score.getPrediction() != null
                ? score.getPrediction()
                : (isFraud ? Constant.PREDICTION_FRAUD : Constant.PREDICTION_NORMAL);

        List<RuleHitResponse> hitDtos = ruleHits.stream()
                .map(hit -> new RuleHitResponse(hit.getId(), hit.getRuleCode(), hit.getPoints(), hit.getDetail()))
                .toList();

        return new TransactionScoreSummaryResponse(
                score.getId(),
                score.getModelVersion() != null ? score.getModelVersion().getVersion() : null,
                score.getAnomalyScore(),
                score.getFraudProbability(),
                score.getRuleScore(),
                score.getFinalScore(),
                score.getRiskLevel(),
                isFraud,
                isAnomaly,
                prediction,
                score.getThresholdUsed(),
                score.getLatencyMs(),
                score.getCorrelationId(),
                score.getExplanationMethod(),
                deserializeTopFeatures(score.getTopFeatures()),
                deserializeLocalExplanations(score.getLocalExplanations()),
                hitDtos,
                score.getScoredAt()
        );
    }

    public AlertSummaryResponse toAlertSummary(Alert alert, AlertReviewResponse latestReview) {
        TxnScore score = alert.getScore();
        Txn txn = score.getTxn();
        boolean isFraud = score.getIsFraud() != null
                ? score.getIsFraud() == 1
                : score.getFraudProbability().compareTo(new BigDecimal("50.00")) >= 0;
        String prediction = score.getPrediction() != null
                ? score.getPrediction()
                : (isFraud ? Constant.PREDICTION_FRAUD : Constant.PREDICTION_NORMAL);

        return new AlertSummaryResponse(
                alert.getId(),
                score.getId(),
                txn.getId(),
                txn.getAmount(),
                txn.getTimeSec(),
                txn.getStatus(),
                alert.getStatus(),
                score.getRiskLevel(),
                score.getFraudProbability(),
                score.getAnomalyScore(),
                score.getFinalScore(),
                prediction,
                score.getModelVersion() != null ? score.getModelVersion().getVersion() : null,
                alert.getCreatedAt(),
                latestReview
        );
    }

    public AlertReviewResponse toReviewResponse(AlertReview review) {
        return new AlertReviewResponse(
                review.getId(),
                review.getAlert().getId(),
                review.getReviewer() != null ? review.getReviewer().getId() : null,
                review.getReviewer() != null ? review.getReviewer().getUsername() : null,
                review.getVerdict(),
                review.getNote(),
                review.getReviewedAt()
        );
    }

    private Specification<Txn> buildSpecification(
            String status,
            String source,
            String riskLevel,
            String search,
            BigDecimal minAmount,
            BigDecimal maxAmount
    ) {
        return (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();

            if (status != null && !status.isBlank()) {
                predicates.add(cb.equal(root.get("status"), status.trim().toUpperCase()));
            }
            if (source != null && !source.isBlank()) {
                predicates.add(cb.equal(root.get("source"), source.trim().toUpperCase()));
            }
            if (minAmount != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.get("amount"), minAmount));
            }
            if (maxAmount != null) {
                predicates.add(cb.lessThanOrEqualTo(root.get("amount"), maxAmount));
            }
            if (search != null && !search.isBlank()) {
                String trimmed = search.trim();
                List<Predicate> searchPredicates = new ArrayList<>();
                try {
                    long numericId = Long.parseLong(trimmed);
                    searchPredicates.add(cb.equal(root.get("id"), numericId));
                } catch (NumberFormatException ignored) {
                }
                searchPredicates.add(cb.like(cb.lower(root.get("sourceTransactionId")), "%" + trimmed.toLowerCase() + "%"));
                predicates.add(cb.or(searchPredicates.toArray(Predicate[]::new)));
            }
            if (riskLevel != null && !riskLevel.isBlank()) {
                Subquery<Long> latestScoreSubquery = query.subquery(Long.class);
                Root<TxnScore> s1 = latestScoreSubquery.from(TxnScore.class);

                Subquery<Long> maxIdSubquery = query.subquery(Long.class);
                Root<TxnScore> s2 = maxIdSubquery.from(TxnScore.class);
                maxIdSubquery.select(cb.max(s2.get("id")))
                        .where(cb.equal(s2.get("txn").get("id"), root.get("id")));

                latestScoreSubquery.select(s1.get("txn").get("id"))
                        .where(
                                cb.equal(s1.get("txn").get("id"), root.get("id")),
                                cb.equal(s1.get("id"), maxIdSubquery),
                                cb.equal(s1.get("riskLevel"), riskLevel.trim().toUpperCase())
                        );
                predicates.add(cb.exists(latestScoreSubquery));
            }

            return cb.and(predicates.toArray(Predicate[]::new));
        };
    }

    private List<MlScoreFeature> deserializeTopFeatures(String topFeaturesJson) {
        if (topFeaturesJson == null || topFeaturesJson.isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(topFeaturesJson, new TypeReference<>() {
            });
        } catch (Exception ex) {
            return List.of();
        }
    }

    private List<LocalExplanationFeature> deserializeLocalExplanations(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<>() {
            });
        } catch (Exception ex) {
            return List.of();
        }
    }

    private Map<String, Double> extractFeaturesMap(Txn txn) {
        Map<String, Double> map = new LinkedHashMap<>();
        map.put("v1", txn.getV1());
        map.put("v2", txn.getV2());
        map.put("v3", txn.getV3());
        map.put("v4", txn.getV4());
        map.put("v5", txn.getV5());
        map.put("v6", txn.getV6());
        map.put("v7", txn.getV7());
        map.put("v8", txn.getV8());
        map.put("v9", txn.getV9());
        map.put("v10", txn.getV10());
        map.put("v11", txn.getV11());
        map.put("v12", txn.getV12());
        map.put("v13", txn.getV13());
        map.put("v14", txn.getV14());
        map.put("v15", txn.getV15());
        map.put("v16", txn.getV16());
        map.put("v17", txn.getV17());
        map.put("v18", txn.getV18());
        map.put("v19", txn.getV19());
        map.put("v20", txn.getV20());
        map.put("v21", txn.getV21());
        map.put("v22", txn.getV22());
        map.put("v23", txn.getV23());
        map.put("v24", txn.getV24());
        map.put("v25", txn.getV25());
        map.put("v26", txn.getV26());
        map.put("v27", txn.getV27());
        map.put("v28", txn.getV28());
        return map;
    }

    private Map<String, Object> toJsonNode(TransactionCreateRequest req) {
        Map<String, Object> node = new LinkedHashMap<>();
        node.put("time", req.time().doubleValue());
        node.put("amount", req.amount().doubleValue());
        node.put("v1", req.v1());
        node.put("v2", req.v2());
        node.put("v3", req.v3());
        node.put("v4", req.v4());
        node.put("v5", req.v5());
        node.put("v6", req.v6());
        node.put("v7", req.v7());
        node.put("v8", req.v8());
        node.put("v9", req.v9());
        node.put("v10", req.v10());
        node.put("v11", req.v11());
        node.put("v12", req.v12());
        node.put("v13", req.v13());
        node.put("v14", req.v14());
        node.put("v15", req.v15());
        node.put("v16", req.v16());
        node.put("v17", req.v17());
        node.put("v18", req.v18());
        node.put("v19", req.v19());
        node.put("v20", req.v20());
        node.put("v21", req.v21());
        node.put("v22", req.v22());
        node.put("v23", req.v23());
        node.put("v24", req.v24());
        node.put("v25", req.v25());
        node.put("v26", req.v26());
        node.put("v27", req.v27());
        node.put("v28", req.v28());
        return node;
    }

    private void validateFiniteFeatures(TransactionCreateRequest req) {
        double[] values = {
                req.v1(), req.v2(), req.v3(), req.v4(), req.v5(), req.v6(), req.v7(),
                req.v8(), req.v9(), req.v10(), req.v11(), req.v12(), req.v13(), req.v14(),
                req.v15(), req.v16(), req.v17(), req.v18(), req.v19(), req.v20(), req.v21(),
                req.v22(), req.v23(), req.v24(), req.v25(), req.v26(), req.v27(), req.v28()
        };
        for (int i = 0; i < values.length; i++) {
            if (!Double.isFinite(values[i])) {
                throw new IllegalArgumentException("Giá trị v" + (i + 1) + " phải là số hữu hạn");
            }
        }
    }
}
