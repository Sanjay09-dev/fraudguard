package com.fraudguard.backend.alert;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/alerts")
@SecurityRequirement(name = "bearerAuth")
public class AlertController {

    public record ResolveRequest(@NotNull AlertStatus status) {}

    private final AlertService service;

    public AlertController(AlertService service) {
        this.service = service;
    }

    @GetMapping
    @Operation(summary = "List alerts for analyst review")
    @ApiResponse(responseCode = "200", description = "Page of alerts")
    public List<AlertResponse> list(@RequestParam(required = false) AlertStatus status,
                                    @RequestParam(defaultValue = "0") int page,
                                    @RequestParam(defaultValue = "20") int size) {
        return service.list(status, page, size);
    }

    @PatchMapping("/{id}/resolve")
    @Operation(summary = "Resolve an alert")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Alert resolved"),
            @ApiResponse(responseCode = "400", description = "Invalid resolution status"),
            @ApiResponse(responseCode = "404", description = "Alert not found"),
            @ApiResponse(responseCode = "409", description = "Alert already reviewed")
    })
    public AlertResponse resolve(@PathVariable Long id,
                                 @Valid @RequestBody ResolveRequest req,
                                 Authentication auth) {
        return service.resolve(id, req.status(), auth.getName());
    }
}