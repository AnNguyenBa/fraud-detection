package com.fraud.detection.backend.controller;

import com.fraud.detection.backend.model.dto.request.AlertReviewCreateRequest;
import com.fraud.detection.backend.model.dto.request.AlertStatusUpdateRequest;
import com.fraud.detection.backend.model.dto.response.AlertDetailResponse;
import com.fraud.detection.backend.model.dto.response.AlertReviewResponse;
import com.fraud.detection.backend.model.dto.response.AlertSummaryResponse;
import com.fraud.detection.backend.model.dto.response.PagedResponse;
import com.fraud.detection.backend.service.AlertService;
import com.fraud.detection.backend.service.ReviewService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/alerts")
@RequiredArgsConstructor
@PreAuthorize("hasAnyRole('CHECKER', 'MAKER')")
public class AlertController {

    private final AlertService alertService;
    private final ReviewService reviewService;

    @GetMapping
    public ResponseEntity<PagedResponse<AlertSummaryResponse>> listAlerts(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String riskLevel,
            @RequestParam(required = false) String search
    ) {
        return ResponseEntity.ok(alertService.listAlerts(page, size, status, riskLevel, search));
    }

    @GetMapping("/{id}")
    public ResponseEntity<AlertDetailResponse> getAlertDetail(@PathVariable Long id) {
        return ResponseEntity.ok(alertService.getAlertDetail(id));
    }

    @PatchMapping("/{id}/status")
    public ResponseEntity<AlertSummaryResponse> patchAlertStatus(
            @PathVariable Long id,
            @Valid @RequestBody AlertStatusUpdateRequest request,
            Authentication authentication
    ) {
        return ResponseEntity.ok(alertService.updateAlertStatus(id, request, isChecker(authentication)));
    }

    @PutMapping("/{id}/status")
    public ResponseEntity<AlertSummaryResponse> putAlertStatus(
            @PathVariable Long id,
            @Valid @RequestBody AlertStatusUpdateRequest request,
            Authentication authentication
    ) {
        return ResponseEntity.ok(alertService.updateAlertStatus(id, request, isChecker(authentication)));
    }

    @GetMapping("/{id}/reviews")
    public ResponseEntity<List<AlertReviewResponse>> getAlertReviews(@PathVariable Long id) {
        return ResponseEntity.ok(reviewService.getReviewsByAlertId(id));
    }

    @PostMapping("/{id}/reviews")
    public ResponseEntity<AlertReviewResponse> addAlertReview(
            @PathVariable Long id,
            @Valid @RequestBody AlertReviewCreateRequest request,
            Authentication authentication
    ) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(reviewService.createReview(id, request, authentication.getName(), isChecker(authentication)));
    }

    private boolean isChecker(Authentication authentication) {
        return authentication != null && authentication.getAuthorities().stream()
                .anyMatch(authority -> "ROLE_CHECKER".equals(authority.getAuthority()));
    }
}
