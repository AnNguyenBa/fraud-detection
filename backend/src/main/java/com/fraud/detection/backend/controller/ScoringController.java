package com.fraud.detection.backend.controller;

import com.fraud.detection.backend.model.dto.request.MlScoreRequest;
import com.fraud.detection.backend.model.dto.response.MlScoreResponse;
import com.fraud.detection.backend.service.ScoringService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/scoring")
@RequiredArgsConstructor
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
}
