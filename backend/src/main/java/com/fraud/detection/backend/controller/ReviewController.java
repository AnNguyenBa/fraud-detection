package com.fraud.detection.backend.controller;

import com.fraud.detection.backend.model.dto.request.AlertReviewCreateRequest;
import com.fraud.detection.backend.model.dto.response.AlertReviewResponse;
import com.fraud.detection.backend.service.ReviewService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/reviews")
@RequiredArgsConstructor
@PreAuthorize("hasAnyRole('CHECKER', 'MAKER')")
public class ReviewController {

    private final ReviewService reviewService;

    @GetMapping("/alert/{alertId}")
    public ResponseEntity<List<AlertReviewResponse>> getReviewsByAlert(@PathVariable Long alertId) {
        return ResponseEntity.ok(reviewService.getReviewsByAlertId(alertId));
    }

    @PostMapping("/alert/{alertId}")
    public ResponseEntity<AlertReviewResponse> createReview(
            @PathVariable Long alertId,
            @Valid @RequestBody AlertReviewCreateRequest request,
            Authentication authentication
    ) {
        boolean isChecker = authentication != null && authentication.getAuthorities().stream()
                .anyMatch(authority -> "ROLE_CHECKER".equals(authority.getAuthority()));
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(reviewService.createReview(alertId, request, authentication.getName(), isChecker));
    }
}
