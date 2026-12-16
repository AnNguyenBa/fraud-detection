package com.fraud.detection.backend.controller;

import com.fraud.detection.backend.model.dto.response.DashboardSummaryResponse;
import com.fraud.detection.backend.service.DashboardService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/dashboard")
@RequiredArgsConstructor
@PreAuthorize("hasAnyRole('QUAN_LY', 'NHAN_VIEN')")
public class DashboardController {

    private final DashboardService dashboardService;

    @GetMapping({"", "/summary"})
    public ResponseEntity<DashboardSummaryResponse> getSummary() {
        return ResponseEntity.ok(dashboardService.getSummary());
    }

    @GetMapping("/model-metrics")
    public ResponseEntity<Map<String, Object>> getModelMetrics() {
        return ResponseEntity.ok(dashboardService.getModelMetrics());
    }
}
