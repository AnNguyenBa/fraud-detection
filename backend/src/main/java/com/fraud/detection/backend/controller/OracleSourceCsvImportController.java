package com.fraud.detection.backend.controller;

import com.fraud.detection.backend.service.csvimport.OracleSourceCsvImportResult;
import com.fraud.detection.backend.service.csvimport.OracleSourceCsvImportService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin/oracle-source")
public class OracleSourceCsvImportController {

    private final OracleSourceCsvImportService importService;

    public OracleSourceCsvImportController(
            OracleSourceCsvImportService importService
    ) {
        this.importService = importService;
    }

    @PostMapping("/import-csv")
    @PreAuthorize("hasRole('CHECKER')")
    public OracleSourceCsvImportResult importCsv() {
        return importService.importCsv();
    }
}
