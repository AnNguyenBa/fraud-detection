package com.fraud.detection.backend.controller;

import com.fraud.detection.backend.model.dto.request.TransactionCreateRequest;
import com.fraud.detection.backend.model.dto.response.PagedResponse;
import com.fraud.detection.backend.model.dto.response.TransactionDetailResponse;
import com.fraud.detection.backend.model.dto.response.TransactionScoreSummaryResponse;
import com.fraud.detection.backend.model.dto.response.TransactionSummaryResponse;
import com.fraud.detection.backend.service.TransactionService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.List;

@RestController
@RequestMapping("/api/transactions")
@RequiredArgsConstructor
@PreAuthorize("hasAnyRole('QUAN_LY', 'NHAN_VIEN')")
public class TransactionController {

    private final TransactionService transactionService;

    @PostMapping
    public ResponseEntity<TransactionDetailResponse> createTransaction(
            @Valid @RequestBody TransactionCreateRequest request
    ) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(transactionService.createTransaction(request));
    }

    @GetMapping
    public ResponseEntity<PagedResponse<TransactionSummaryResponse>> listTransactions(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(defaultValue = "id") String sortBy,
            @RequestParam(defaultValue = "desc") String sortDir,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String source,
            @RequestParam(required = false) String riskLevel,
            @RequestParam(required = false) String search,
            @RequestParam(required = false) BigDecimal minAmount,
            @RequestParam(required = false) BigDecimal maxAmount
    ) {
        return ResponseEntity.ok(
                transactionService.listTransactions(
                        page, size, sortBy, sortDir,
                        status, source, riskLevel, search, minAmount, maxAmount
                )
        );
    }

    @GetMapping("/{id}")
    public ResponseEntity<TransactionDetailResponse> getTransactionDetail(
            @PathVariable Long id
    ) {
        return ResponseEntity.ok(transactionService.getTransactionDetail(id));
    }

    @GetMapping("/{id}/scores")
    public ResponseEntity<List<TransactionScoreSummaryResponse>> getScoreHistory(
            @PathVariable Long id
    ) {
        return ResponseEntity.ok(transactionService.getScoreHistory(id));
    }

    @PostMapping("/{id}/score")
    public ResponseEntity<TransactionDetailResponse> scoreTransaction(
            @PathVariable Long id
    ) {
        return ResponseEntity.ok(transactionService.scoreExistingTransaction(id));
    }
}
