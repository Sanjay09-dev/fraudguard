package com.fraudguard.backend.stats;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.Parameter;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.time.Instant;

@RestController
@RequestMapping("/api/stats")
@SecurityRequirement(name = "bearerAuth")
public class StatsController {

    private final StatsService service;

    public StatsController(StatsService service) {
        this.service = service;
    }

    @GetMapping
    @Operation(summary = "Get fraud and transaction statistics")
    @ApiResponse(responseCode = "200", description = "Dashboard statistics")
    public StatsService.Stats get(
            @Parameter(description = "Inclusive UTC start instant for a filtered reporting window")
            @RequestParam(required = false) Instant from,
            @Parameter(description = "Exclusive UTC end instant for a filtered reporting window")
            @RequestParam(required = false) Instant to) {
        if (from == null && to == null) {
            return service.compute();
        }
        if (from == null || to == null || !from.isBefore(to)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Both from and to are required, and from must be before to");
        }
        if (Duration.between(from, to).compareTo(Duration.ofDays(366)) > 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "The reporting window cannot exceed 366 days");
        }
        return service.compute(from, to);
    }
}