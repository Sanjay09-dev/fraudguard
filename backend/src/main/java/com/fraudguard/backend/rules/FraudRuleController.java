package com.fraudguard.backend.rules;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

@RestController
@RequestMapping("/api/rules")
@SecurityRequirement(name = "bearerAuth")
public class FraudRuleController {

    public record RuleResponse(String code, boolean enabled, BigDecimal weight,
                               BigDecimal thresholdValue, String description,
                               String updatedBy, Instant updatedAt) {}

    public record RuleUpdateRequest(
            @NotNull Boolean enabled,
            @NotNull @DecimalMin("0.00") @DecimalMax("1.00") BigDecimal weight,
            BigDecimal thresholdValue) {}

    public record RuleAuditResponse(Long id, String ruleCode, String changedBy,
                                    String details, Instant changedAt) {}

    private final FraudRuleService service;

    public FraudRuleController(FraudRuleService service) {
        this.service = service;
    }

    @GetMapping
    @Operation(summary = "List configurable fraud rules (ADMIN only)")
    public List<RuleResponse> list() {
        return service.listAll().stream().map(this::toResponse).toList();
    }

    @PatchMapping("/{code}")
    @Operation(summary = "Update a fraud rule configuration and record an audit entry (ADMIN only)")
    public RuleResponse update(@PathVariable String code,
                               @Valid @RequestBody RuleUpdateRequest req,
                               Authentication auth) {
        FraudRuleConfig saved = service.update(code, req.enabled(), req.weight(),
                req.thresholdValue(), auth.getName());
        return toResponse(saved);
    }

    @GetMapping("/audit")
    @Operation(summary = "List recent fraud rule configuration changes (ADMIN only)")
    public List<RuleAuditResponse> audit() {
        return service.recentAudit().stream()
                .map(a -> new RuleAuditResponse(a.getId(), a.getRuleCode(),
                        a.getChangedBy(), a.getDetails(), a.getChangedAt()))
                .toList();
    }

    private RuleResponse toResponse(FraudRuleConfig cfg) {
        return new RuleResponse(cfg.getCode(), cfg.isEnabled(), cfg.getWeight(),
                cfg.getThresholdValue(), cfg.getDescription(),
                cfg.getUpdatedBy(), cfg.getUpdatedAt());
    }
}
