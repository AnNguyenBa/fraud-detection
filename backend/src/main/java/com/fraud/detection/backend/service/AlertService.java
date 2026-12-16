package com.fraud.detection.backend.service;

import com.fraud.detection.backend.common.Constant;
import com.fraud.detection.backend.exception.ResourceNotFoundException;
import com.fraud.detection.backend.model.dto.request.AlertStatusUpdateRequest;
import com.fraud.detection.backend.model.dto.response.AlertDetailResponse;
import com.fraud.detection.backend.model.dto.response.AlertReviewResponse;
import com.fraud.detection.backend.model.dto.response.AlertSummaryResponse;
import com.fraud.detection.backend.model.dto.response.PagedResponse;
import com.fraud.detection.backend.model.dto.response.TransactionDetailResponse;
import com.fraud.detection.backend.model.dto.response.TransactionScoreSummaryResponse;
import com.fraud.detection.backend.model.entity.Alert;
import com.fraud.detection.backend.model.entity.AlertReview;
import com.fraud.detection.backend.repository.AlertRepository;
import com.fraud.detection.backend.repository.AlertReviewRepository;
import com.fraud.detection.backend.repository.ScoreRuleHitRepository;
import jakarta.persistence.criteria.Predicate;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class AlertService {

    private static final Set<String> VALID_ALERT_STATUSES = Set.of(
            Constant.ALERT_STATUS_NEW,
            Constant.ALERT_STATUS_REVIEWING,
            Constant.ALERT_STATUS_CLOSED
    );

    private final AlertRepository alertRepository;
    private final AlertReviewRepository alertReviewRepository;
    private final ScoreRuleHitRepository scoreRuleHitRepository;
    private final TransactionService transactionService;

    @Transactional(readOnly = true)
    public PagedResponse<AlertSummaryResponse> listAlerts(
            int page,
            int size,
            String status,
            String riskLevel,
            String search
    ) {
        int safePage = Math.max(page, 0);
        int safeSize = Math.min(Math.max(size, 1), 100);
        Pageable pageable = PageRequest.of(safePage, safeSize, Sort.by(Sort.Direction.DESC, "createdAt", "id"));

        Specification<Alert> spec = buildSpecification(status, riskLevel, search);
        Page<Alert> alertPage = alertRepository.findAll(spec, pageable);
        List<Alert> alerts = alertPage.getContent();

        if (alerts.isEmpty()) {
            return new PagedResponse<>(List.of(), safePage, safeSize, alertPage.getTotalElements(), alertPage.getTotalPages());
        }

        List<Long> alertIds = alerts.stream().map(Alert::getId).toList();
        Map<Long, AlertReviewResponse> latestReviews = new LinkedHashMap<>();
        for (AlertReview review : alertReviewRepository.findByAlertIdInOrderByReviewedAtDescIdDesc(alertIds)) {
            latestReviews.putIfAbsent(review.getAlert().getId(), transactionService.toReviewResponse(review));
        }

        List<AlertSummaryResponse> items = alerts.stream()
                .map(alert -> transactionService.toAlertSummary(alert, latestReviews.get(alert.getId())))
                .toList();

        return new PagedResponse<>(
                items,
                alertPage.getNumber(),
                alertPage.getSize(),
                alertPage.getTotalElements(),
                alertPage.getTotalPages()
        );
    }

    @Transactional(readOnly = true)
    public AlertDetailResponse getAlertDetail(Long id) {
        Alert alert = alertRepository.findWithDetailsById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy cảnh báo với ID: " + id));

        List<AlertReviewResponse> reviews = alertReviewRepository.findByAlertIdOrderByReviewedAtDesc(id)
                .stream()
                .map(transactionService::toReviewResponse)
                .toList();

        AlertReviewResponse latestReview = reviews.isEmpty() ? null : reviews.get(0);
        AlertSummaryResponse alertSummary = transactionService.toAlertSummary(alert, latestReview);

        TransactionScoreSummaryResponse scoreSummary = transactionService.toScoreSummary(
                alert.getScore(),
                scoreRuleHitRepository.findByScoreId(alert.getScore().getId())
        );

        TransactionDetailResponse transactionDetail = transactionService.getTransactionDetail(
                alert.getScore().getTxn().getId()
        );

        return new AlertDetailResponse(alertSummary, transactionDetail, scoreSummary, reviews);
    }

    @Transactional
    public AlertSummaryResponse updateAlertStatus(Long id, AlertStatusUpdateRequest request) {
        String normalized = request.status().trim().toUpperCase();
        if (!VALID_ALERT_STATUSES.contains(normalized)) {
            throw new IllegalArgumentException(
                    "Trạng thái cảnh báo không hợp lệ. Chỉ chấp nhận: MOI, DANG_XEM, DA_DONG"
            );
        }

        Alert alert = alertRepository.findWithDetailsById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy cảnh báo với ID: " + id));
        alert.setStatus(normalized);
        Alert saved = alertRepository.save(alert);

        List<AlertReview> reviews = alertReviewRepository.findByAlertIdOrderByReviewedAtDesc(id);
        AlertReviewResponse latestReview = reviews.isEmpty()
                ? null
                : transactionService.toReviewResponse(reviews.get(0));

        return transactionService.toAlertSummary(saved, latestReview);
    }

    private Specification<Alert> buildSpecification(String status, String riskLevel, String search) {
        return (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (status != null && !status.isBlank()) {
                predicates.add(cb.equal(root.get("status"), status.trim().toUpperCase()));
            }
            if (riskLevel != null && !riskLevel.isBlank()) {
                predicates.add(cb.equal(root.get("score").get("riskLevel"), riskLevel.trim().toUpperCase()));
            }
            if (search != null && !search.isBlank()) {
                String trimmed = search.trim();
                List<Predicate> searchPredicates = new ArrayList<>();
                try {
                    long numericId = Long.parseLong(trimmed);
                    searchPredicates.add(cb.equal(root.get("id"), numericId));
                    searchPredicates.add(cb.equal(root.get("score").get("txn").get("id"), numericId));
                } catch (NumberFormatException ignored) {
                }
                searchPredicates.add(cb.like(
                        cb.lower(root.get("score").get("txn").get("sourceTransactionId")),
                        "%" + trimmed.toLowerCase() + "%"
                ));
                predicates.add(cb.or(searchPredicates.toArray(Predicate[]::new)));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };
    }
}
