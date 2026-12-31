package com.fraud.detection.backend.controller;

import com.fraud.detection.backend.service.OracleImportRunResult;
import com.fraud.detection.backend.service.OracleImportRunService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin/oracle-source")
public class OracleImportController {

    private final OracleImportRunService runService;

    public OracleImportController(OracleImportRunService runService) {
        this.runService = runService;
    }

    @PostMapping("/import")
    @PreAuthorize("hasRole('CHECKER')")
    public OracleImportRunResult importPages(
            @RequestParam(defaultValue = "1") int maxPages
    ) {
        if (maxPages < 1 || maxPages > 100) {
            throw new IllegalArgumentException("maxPages phải nằm trong khoảng từ 1 đến 100");
        }
        return runService.runPages(maxPages);
    }
}
