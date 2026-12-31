package com.fraud.detection.backend.service;

import com.fraud.detection.backend.common.Constant;
import com.fraud.detection.backend.exception.ResourceNotFoundException;
import com.fraud.detection.backend.model.dto.request.AlertReviewCreateRequest;
import com.fraud.detection.backend.model.dto.response.AlertReviewResponse;
import com.fraud.detection.backend.model.entity.Alert;
import com.fraud.detection.backend.model.entity.AlertReview;
import com.fraud.detection.backend.model.entity.AppUser;
import com.fraud.detection.backend.model.entity.Txn;
import com.fraud.detection.backend.repository.AlertRepository;
import com.fraud.detection.backend.repository.AlertReviewRepository;
import com.fraud.detection.backend.repository.AppUserRepository;
import com.fraud.detection.backend.repository.TxnRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class ReviewService {

    private static final Set<String> VALID_VERDICTS = Set.of(
            Constant.VERDICT_FRAUD,
            Constant.VERDICT_NORMAL,
            Constant.VERDICT_NEED_MORE_INFO
    );

    private static final Set<String> VALID_ALERT_STATUSES = Set.of(
            Constant.ALERT_STATUS_NEW,
            Constant.ALERT_STATUS_REVIEWING,
            Constant.ALERT_STATUS_CLOSED
    );

    private final AlertRepository alertRepository;
    private final AlertReviewRepository alertReviewRepository;
    private final AppUserRepository appUserRepository;
    private final TxnRepository txnRepository;
    private final TransactionService transactionService;

    @Transactional(readOnly = true)
    public List<AlertReviewResponse> getReviewsByAlertId(Long alertId) {
        if (!alertRepository.existsById(alertId)) {
            throw new ResourceNotFoundException("Không tìm thấy cảnh báo với ID: " + alertId);
        }
        return alertReviewRepository.findByAlertIdOrderByReviewedAtDesc(alertId).stream()
                .map(transactionService::toReviewResponse)
                .toList();
    }

    @Transactional
    public AlertReviewResponse createReview(
            Long alertId,
            AlertReviewCreateRequest request,
            String reviewerUsername
    ) {
        return createReview(alertId, request, reviewerUsername, true);
    }

    @Transactional
    public AlertReviewResponse createReview(
            Long alertId,
            AlertReviewCreateRequest request,
            String reviewerUsername,
            boolean isChecker
    ) {
        String verdict = request.verdict().trim().toUpperCase();
        if (!VALID_VERDICTS.contains(verdict)) {
            throw new IllegalArgumentException(
                    "Kết luận rà soát không hợp lệ. Chỉ chấp nhận: GIAN_LAN, BINH_THUONG, CAN_XEM_THEM"
            );
        }

        Alert alert = alertRepository.findById(alertId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy cảnh báo với ID: " + alertId));

        if (!isChecker) {
            if (!Constant.ALERT_STATUS_NEW.equals(alert.getStatus())) {
                throw new AccessDeniedException(
                        "MAKER chỉ được phép xử lý và đẩy duyệt hồ sơ đang ở trạng thái Chưa xử lý."
                );
            }
            if (request.nextAlertStatus() != null
                    && Constant.ALERT_STATUS_CLOSED.equalsIgnoreCase(request.nextAlertStatus().trim())) {
                throw new AccessDeniedException("MAKER không có quyền duyệt hồ sơ. Chỉ CHECKER mới có quyền duyệt.");
            }
        } else {
            if (Constant.ALERT_STATUS_NEW.equals(alert.getStatus())) {
                throw new AccessDeniedException(
                        "CHECKER không có quyền duyệt hồ sơ đang ở trạng thái Chưa xử lý. Hồ sơ cần được MAKER đẩy duyệt trước."
                );
            }
        }

        AppUser reviewer = appUserRepository.findByUsername(reviewerUsername)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy người dùng: " + reviewerUsername));

        String nextStatus = isChecker
                ? resolveNextAlertStatus(verdict, request.nextAlertStatus())
                : Constant.ALERT_STATUS_REVIEWING;
        alert.setStatus(nextStatus);
        alertRepository.save(alert);

        if (isChecker && Constant.ALERT_STATUS_CLOSED.equals(nextStatus)) {
            syncTransactionGroundTruthLabel(alert, verdict);
        }

        AlertReview review = new AlertReview();
        review.setAlert(alert);
        review.setReviewer(reviewer);
        review.setVerdict(verdict);
        review.setNote(request.note());
        review.setReviewedAt(LocalDateTime.now());

        AlertReview saved = alertReviewRepository.save(review);
        return transactionService.toReviewResponse(saved);
    }

    private String resolveNextAlertStatus(String verdict, String requestedStatus) {
        if (requestedStatus != null && !requestedStatus.isBlank()) {
            String normalized = requestedStatus.trim().toUpperCase();
            if (!VALID_ALERT_STATUSES.contains(normalized)) {
                throw new IllegalArgumentException(
                        "Trạng thái cảnh báo tiếp theo không hợp lệ. Chỉ chấp nhận: MOI, DANG_XEM, DA_DONG"
                );
            }
            return normalized;
        }
        if (Constant.VERDICT_NEED_MORE_INFO.equals(verdict)) {
            return Constant.ALERT_STATUS_REVIEWING;
        }
        return Constant.ALERT_STATUS_CLOSED;
    }

    /**
     * Feedback loop: đồng bộ kết luận rà soát của cán bộ thành nhãn ground truth (CLASS_LABEL)
     * cho giao dịch gốc trong Oracle để trang Monitoring tính Precision/Recall/F1 thực tế.
     */
    private void syncTransactionGroundTruthLabel(Alert alert, String verdict) {
        if (alert.getScore() == null || alert.getScore().getTxn() == null) {
            return;
        }
        Integer label = resolveGroundTruthLabel(verdict);
        if (label == null) {
            return;
        }
        Txn txn = alert.getScore().getTxn();
        if (!label.equals(txn.getClassLabel())) {
            txn.setClassLabel(label);
            txnRepository.save(txn);
        }
    }

    private Integer resolveGroundTruthLabel(String verdict) {
        if (Constant.VERDICT_FRAUD.equals(verdict)) {
            return 1;
        }
        if (Constant.VERDICT_NORMAL.equals(verdict)) {
            return 0;
        }
        return null;
    }
}
