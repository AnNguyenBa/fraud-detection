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
import com.fraud.detection.backend.model.entity.Txn;
import com.fraud.detection.backend.repository.AlertRepository;
import com.fraud.detection.backend.repository.AlertReviewRepository;
import com.fraud.detection.backend.repository.ScoreRuleHitRepository;
import com.fraud.detection.backend.repository.TxnRepository;
import jakarta.persistence.criteria.Predicate;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.access.AccessDeniedException;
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
    private final TxnRepository txnRepository;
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

        TransactionDetailResponse transactionDetail = transactionService.getTransactionDetailWithPreloadedAlert(
                alert.getScore().getTxn(),
                alert,
                latestReview
        );

        TransactionScoreSummaryResponse scoreSummary = transactionDetail.scoreHistory().stream()
                .filter(s -> alert.getScore().getId() != null && alert.getScore().getId().equals(s.id()))
                .findFirst()
                .orElseGet(() -> transactionService.toScoreSummary(
                        alert.getScore(),
                        scoreRuleHitRepository.findByScoreId(alert.getScore().getId())
                ));

        return new AlertDetailResponse(alertSummary, transactionDetail, scoreSummary, reviews);
    }

    @Transactional
    public AlertSummaryResponse updateAlertStatus(Long id, AlertStatusUpdateRequest request) {
        return updateAlertStatus(id, request, true);
    }

    @Transactional
    public AlertSummaryResponse updateAlertStatus(Long id, AlertStatusUpdateRequest request, boolean isChecker) {
        String normalized = request.status().trim().toUpperCase();
        if (!VALID_ALERT_STATUSES.contains(normalized)) {
            throw new IllegalArgumentException(
                    "Trạng thái cảnh báo không hợp lệ. Chỉ chấp nhận: MOI, DANG_XEM, DA_DONG"
            );
        }

        Alert alert = alertRepository.findWithDetailsById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy cảnh báo với ID: " + id));

        if (!isChecker) {
            if (Constant.ALERT_STATUS_CLOSED.equals(normalized)) {
                throw new AccessDeniedException("MAKER không có quyền duyệt hồ sơ. Chỉ CHECKER mới có quyền duyệt.");
            }
            if (!Constant.ALERT_STATUS_NEW.equals(alert.getStatus())) {
                throw new AccessDeniedException(
                        "MAKER chỉ được phép đẩy duyệt các hồ sơ đang ở trạng thái Chưa xử lý."
                );
            }
            if (!Constant.ALERT_STATUS_REVIEWING.equals(normalized)) {
                throw new AccessDeniedException(
                        "MAKER chỉ được phép chuyển hồ sơ Chưa xử lý sang Chờ duyệt."
                );
            }
        } else {
            if (Constant.ALERT_STATUS_NEW.equals(alert.getStatus())) {
                throw new AccessDeniedException(
                        "CHECKER không có quyền duyệt hoặc chuyển trạng thái hồ sơ Chưa xử lý. Hồ sơ cần được MAKER đẩy duyệt trước."
                );
            }
            if (Constant.ALERT_STATUS_CLOSED.equals(normalized)
                    && !Constant.ALERT_STATUS_REVIEWING.equals(alert.getStatus())) {
                throw new IllegalStateException(
                        "Chỉ được phép duyệt các hồ sơ đang ở trạng thái Chờ duyệt."
                );
            }
        }

        List<AlertReview> reviews = alertReviewRepository.findByAlertIdOrderByReviewedAtDesc(id);
        AlertReviewResponse latestReview = reviews.isEmpty()
                ? null
                : transactionService.toReviewResponse(reviews.get(0));

        boolean reopeningClosedAlert = Constant.ALERT_STATUS_CLOSED.equals(alert.getStatus())
                && !Constant.ALERT_STATUS_CLOSED.equals(normalized);

        alert.setStatus(normalized);
        Alert saved = alertRepository.save(alert);

        if (isChecker && Constant.ALERT_STATUS_CLOSED.equals(normalized) && latestReview != null) {
            syncLabelFromLatestReview(saved, latestReview.verdict());
        } else if (isChecker && reopeningClosedAlert) {
            clearTransactionLabel(saved);
        }

        return transactionService.toAlertSummary(saved, latestReview);
    }

    private void clearTransactionLabel(Alert alert) {
        if (txnRepository == null || alert.getScore() == null || alert.getScore().getTxn() == null) {
            return;
        }
        Txn txn = alert.getScore().getTxn();
        if (txn.getClassLabel() != null) {
            txn.setClassLabel(null);
            txnRepository.save(txn);
        }
    }

    private void syncLabelFromLatestReview(Alert alert, String verdict) {
        if (txnRepository == null || alert.getScore() == null || alert.getScore().getTxn() == null) {
            return;
        }
        Integer label = Constant.VERDICT_FRAUD.equals(verdict)
                ? 1
                : (Constant.VERDICT_NORMAL.equals(verdict) ? 0 : null);
        if (label == null) {
            return;
        }
        Txn txn = alert.getScore().getTxn();
        if (!label.equals(txn.getClassLabel())) {
            txn.setClassLabel(label);
            txnRepository.save(txn);
        }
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
