package com.fraudguard.backend.audit;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;

@RestController
@RequestMapping("/api/audit")
@SecurityRequirement(name = "bearerAuth")
public class AuditActivityController {

    public record Activity(Long id, String eventType, String details, Instant createdAt) {}

    private final AuditLogRepository audit;

    public AuditActivityController(AuditLogRepository audit) {
        this.audit = audit;
    }

    @GetMapping("/recent")
    @Operation(summary = "Get recent analyst alert reviews")
    public List<Activity> recentReviews() {
        return audit.findTop5ByEventTypeOrderByCreatedAtDesc("ALERT_REVIEWED")
                .stream()
                .map(entry -> new Activity(entry.getId(), entry.getEventType(),
                        entry.getDetails(), entry.getCreatedAt()))
                .toList();
    }
}
