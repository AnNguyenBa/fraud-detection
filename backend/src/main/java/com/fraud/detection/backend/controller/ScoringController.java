package com.fraud.detection.backend.controller;

import com.fraud.detection.backend.model.dto.request.MlScoreRequest;
import com.fraud.detection.backend.model.dto.response.MlScoreResponse;
import com.fraud.detection.backend.model.dto.response.MlScoreResult;
import com.fraud.detection.backend.service.ScoringService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/scoring")
@RequiredArgsConstructor
@PreAuthorize("hasAnyRole('CHECKER', 'MAKER')")
public class ScoringController {

    private final ScoringService scoringService;

    @PostMapping("/score")
    public ResponseEntity<MlScoreResponse> score(
            @Valid @RequestBody MlScoreRequest request
    ) {
        return ResponseEntity.ok(
                scoringService.score(request)
        );
    }

    @PostMapping("/transactions/{txnId}")
    public ResponseEntity<MlScoreResult> scoreExistingTransaction(@PathVariable Long txnId) {
        return ResponseEntity.ok(scoringService.scoreExistingTransaction(txnId));
    }

    @GetMapping("/metrics")
    public ResponseEntity<Map<String, Object>> getModelMetrics() {
        return ResponseEntity.ok(scoringService.getModelMetrics());
    }
}
