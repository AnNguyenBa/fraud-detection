package com.fraud.detection.backend.controller;

import com.fraud.detection.backend.model.dto.request.AbExperimentUpdateRequest;
import com.fraud.detection.backend.model.dto.request.ModelVersionActionRequest;
import com.fraud.detection.backend.service.ExperimentService;
import com.fraud.detection.backend.service.MlScoringClient;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/models")
@RequiredArgsConstructor
public class ModelAdminController {

    private final MlScoringClient mlScoringClient;
    private final ExperimentService experimentService;

    @GetMapping("/registry")
    @PreAuthorize("hasAnyRole('QUAN_LY', 'NHAN_VIEN')")
    public ResponseEntity<Map<String, Object>> getRegistry() {
        return ResponseEntity.ok(mlScoringClient.getRegistry());
    }

    @PostMapping("/promote")
    @PreAuthorize("hasRole('QUAN_LY')")
    public ResponseEntity<Map<String, Object>> promoteModel(
            @Valid @RequestBody ModelVersionActionRequest request
    ) {
        return ResponseEntity.ok(mlScoringClient.promoteModel(request.version(), request.reason()));
    }

    @PostMapping("/rollback")
    @PreAuthorize("hasRole('QUAN_LY')")
    public ResponseEntity<Map<String, Object>> rollbackModel(
            @RequestBody(required = false) ModelVersionActionRequest request
    ) {
        String version = request != null ? request.version() : null;
        String reason = request != null ? request.reason() : null;
        return ResponseEntity.ok(mlScoringClient.rollbackModel(version, reason));
    }

    @GetMapping("/ab-experiment")
    @PreAuthorize("hasAnyRole('QUAN_LY', 'NHAN_VIEN')")
    public ResponseEntity<Map<String, Object>> getExperimentOverview() {
        return ResponseEntity.ok(experimentService.getExperimentOverview());
    }

    @PutMapping("/ab-experiment")
    @PreAuthorize("hasRole('QUAN_LY')")
    public ResponseEntity<Map<String, Object>> updateExperiment(
            @Valid @RequestBody AbExperimentUpdateRequest request,
            Authentication authentication
    ) {
        String username = authentication != null ? authentication.getName() : "admin";
        return ResponseEntity.ok(experimentService.updateExperiment(request, username));
    }
}
