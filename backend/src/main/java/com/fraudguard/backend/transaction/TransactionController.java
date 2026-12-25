package com.fraudguard.backend.transaction;

import jakarta.persistence.criteria.Predicate;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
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
                                          @Parameter(description = "Search transaction/account IDs, merchant, country, or device")
                                          @RequestParam(required = false) String search,
                                          @Parameter(description = "Inclusive UTC start instant")
                                          @RequestParam(required = false) Instant from,
                                          @Parameter(description = "Exclusive UTC end instant")
                                          @RequestParam(required = false) Instant to,
                                          @RequestParam(defaultValue = "0") int page,
                                          @RequestParam(defaultValue = "20") int size) {
        int safePage = Math.max(page, 0);
        int safeSize = Math.min(Math.max(size, 1), 100);
        String term = search == null ? "" : search.strip();
        if (term.length() > 100) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Search text cannot exceed 100 characters");
        }
        validateWindow(from, to);

        List<Transaction> rows = txns.findAll(
                buildFilterSpec(term, accountId, decision, from, to),
                PageRequest.of(safePage, safeSize, Sort.by(Sort.Direction.DESC, "createdAt"))
        ).getContent();
        return rows.stream().map(this::toResponse).toList();
    }

    private Specification<Transaction> buildFilterSpec(String term, Long accountId, Decision decision,
                                                       Instant from, Instant to) {
        return (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (from != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.get("createdAt"), from));
            }
            if (to != null) {
                predicates.add(cb.lessThan(root.get("createdAt"), to));
            }
            if (decision != null) {
                predicates.add(cb.equal(root.get("decision"), decision));
            }
            if (accountId != null) {
                predicates.add(cb.equal(root.get("accountId"), accountId));
            }
            if (!term.isEmpty()) {
                String pattern = "%" + escapeLike(term.toLowerCase(Locale.ROOT)) + "%";
                List<Predicate> searchMatches = new ArrayList<>();
                Long numeric = numericSearch(term);
                if (numeric != null) {
                    searchMatches.add(cb.equal(root.get("id"), numeric));
                    searchMatches.add(cb.equal(root.get("accountId"), numeric));
                }
                searchMatches.add(cb.like(cb.lower(root.get("merchant")), pattern, '\\'));
                searchMatches.add(cb.like(cb.lower(root.get("country")), pattern, '\\'));
                searchMatches.add(cb.and(
                        cb.isNotNull(root.get("deviceId")),
                        cb.like(cb.lower(root.get("deviceId")), pattern, '\\')
                ));
                predicates.add(cb.or(searchMatches.toArray(Predicate[]::new)));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };
    }

    private static String escapeLike(String value) {
        return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    private void validateWindow(Instant from, Instant to) {
        if (from == null && to == null) return;
        if (from == null || to == null || !from.isBefore(to)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Both from and to are required, and from must be before to");
        }
        if (Duration.between(from, to).compareTo(Duration.ofDays(366)) > 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "The reporting window cannot exceed 366 days");
        }
    }

    private Long numericSearch(String term) {
        if (!term.matches("\\d+")) return null;
        try {
            return Long.valueOf(term);
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private TransactionResponse toResponse(Transaction t) {
        return new TransactionResponse(t.getId(), t.getAccountId(), t.getMerchant(), t.getAmount(),
                t.getCurrency(), t.getCountry(), t.getDeviceId(), t.getDecision(),
                t.getDecisionReason(), t.getFinalScore(), t.getMlScore(), t.getCreatedAt());
    }
}