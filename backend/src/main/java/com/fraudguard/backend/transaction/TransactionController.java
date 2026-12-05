package com.fraudguard.backend.transaction;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/transactions")
@SecurityRequirement(name = "bearerAuth")
public class TransactionController {

    public record CreateRequest(
            @NotNull Long accountId,
            @NotBlank @Size(max = 100) String merchant,
            @NotNull @DecimalMin("0.01") @Digits(integer = 12, fraction = 2) BigDecimal amount,
            @NotBlank @Pattern(regexp = "[A-Z]{3}") String currency,
            @NotBlank @Pattern(regexp = "[A-Z]{2}") String country,
            @Size(max = 64) String deviceId,
            @Size(max = 64) Map<String, Double> features) {}

    public record TransactionResponse(Long id, Long accountId, String merchant, BigDecimal amount,
                                      String currency, String country, String deviceId,
                                      Decision decision, String reason, BigDecimal score,
                                      BigDecimal mlScore, Instant createdAt) {}

    private final TransactionService service;
    private final TransactionRepository txns;

    public TransactionController(TransactionService service, TransactionRepository txns) {
        this.service = service;
        this.txns = txns;
    }

    @PostMapping
    @Operation(summary = "Submit a payment for fraud scoring")
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "New transaction scored"),
            @ApiResponse(responseCode = "200", description = "Idempotent replay returned"),
            @ApiResponse(responseCode = "400", description = "Invalid transaction or missing idempotency key"),
            @ApiResponse(responseCode = "404", description = "Account not found"),
            @ApiResponse(responseCode = "409", description = "Idempotency key reused for a different request")
    })
    public ResponseEntity<TransactionResponse> create(
            @Parameter(description = "Unique key used to safely retry this payment", required = true)
            @RequestHeader("Idempotency-Key") @NotBlank @Size(max = 64) String key,
            @Valid @RequestBody CreateRequest req) {

        TransactionService.Result result = service.submit(key, req.accountId(), req.merchant(),
                req.amount(), req.currency(), req.country(), req.deviceId(), req.features());

        HttpStatus status = result.created() ? HttpStatus.CREATED : HttpStatus.OK;
        return ResponseEntity.status(status).body(toResponse(result.transaction()));
    }

    @GetMapping
    @Operation(summary = "List transactions")
    @ApiResponse(responseCode = "200", description = "Page of transactions, newest first")
    public List<TransactionResponse> list(@RequestParam(required = false) Long accountId,
                                          @RequestParam(required = false) Decision decision,
                                          @RequestParam(defaultValue = "0") int page,
                                          @RequestParam(defaultValue = "20") int size) {
        int safePage = Math.max(page, 0);
        int safeSize = Math.min(Math.max(size, 1), 100);
        PageRequest paged = PageRequest.of(safePage, safeSize);

        List<Transaction> rows;
        if (accountId != null && decision != null) {
            rows = txns.findByAccountIdAndDecisionOrderByCreatedAtDesc(accountId, decision, paged);
        } else if (accountId != null) {
            rows = txns.findByAccountIdOrderByCreatedAtDesc(accountId, paged);
        } else if (decision != null) {
            rows = txns.findByDecisionOrderByCreatedAtDesc(decision, paged);
        } else {
            rows = txns.findAll(PageRequest.of(safePage, safeSize,
                    Sort.by(Sort.Direction.DESC, "createdAt"))).getContent();
        }
        return rows.stream().map(this::toResponse).toList();
    }

    private TransactionResponse toResponse(Transaction t) {
        return new TransactionResponse(t.getId(), t.getAccountId(), t.getMerchant(), t.getAmount(),
                t.getCurrency(), t.getCountry(), t.getDeviceId(), t.getDecision(),
                t.getDecisionReason(), t.getFinalScore(), t.getMlScore(), t.getCreatedAt());
    }
}