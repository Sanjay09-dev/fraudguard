package com.fraudguard.backend.auth;

import com.fraudguard.backend.user.Role;
import com.fraudguard.backend.user.User;
import com.fraudguard.backend.user.UserRepository;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import jakarta.servlet.http.Cookie;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.Optional;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final UserRepository users;
    private final PasswordEncoder encoder;
    private final JwtService jwt;
    private final LoginAttemptLimiter loginAttempts;
    private final RefreshTokenService refreshTokens;

    public AuthController(UserRepository users, PasswordEncoder encoder, JwtService jwt,
                          LoginAttemptLimiter loginAttempts, RefreshTokenService refreshTokens) {
        this.users = users;
        this.encoder = encoder;
        this.jwt = jwt;
        this.loginAttempts = loginAttempts;
        this.refreshTokens = refreshTokens;
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Register an analyst account")
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "Account registered"),
            @ApiResponse(responseCode = "400", description = "Invalid registration data"),
            @ApiResponse(responseCode = "409", description = "Username or email already exists")
    })
    public UserResponse register(@Valid @RequestBody RegisterRequest req) {
        if (users.existsByUsername(req.username())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Username already taken");
        }
        if (users.existsByEmail(req.email())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Email already registered");
        }
        User saved = users.save(new User(
                req.username(), req.email(), encoder.encode(req.password()), Role.ANALYST));
        return new UserResponse(saved.getId(), saved.getUsername(), saved.getEmail(), saved.getRole());
    }

    @PostMapping("/login")
    @Operation(summary = "Log in and obtain a JWT")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "JWT issued"),
            @ApiResponse(responseCode = "400", description = "Invalid login data"),
            @ApiResponse(responseCode = "401", description = "Invalid username or password"),
            @ApiResponse(responseCode = "429", description = "Too many failed attempts; see Retry-After header")
    })
    public ResponseEntity<LoginResponse> login(@Valid @RequestBody LoginRequest req,
                                               HttpServletRequest request) {
        // Use remoteAddr directly so callers cannot spoof X-Forwarded-For without a trusted proxy.
        String clientIp = request.getRemoteAddr();
        long retryAfter = loginAttempts.retryAfterSeconds(req.username(), clientIp);
        if (retryAfter > 0) {
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                    .header(HttpHeaders.RETRY_AFTER, Long.toString(retryAfter))
                    .build();
        }

        Optional<User> authenticated = users.findByUsername(req.username())
                .filter(user -> encoder.matches(req.password(), user.getPasswordHash()));
        if (authenticated.isEmpty()) {
            loginAttempts.recordFailure(req.username(), clientIp);
            throw new ResponseStatusException(
                    HttpStatus.UNAUTHORIZED, "Invalid username or password");
        }
        User user = authenticated.get();
        loginAttempts.reset(req.username());
        RefreshTokenService.Issued issued = refreshTokens.issue(user.getId());
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, issued.cookie().toString())
                .body(new LoginResponse(jwt.generate(user), "Bearer"));
    }

    @PostMapping("/refresh")
    @Operation(summary = "Rotate refresh cookie and obtain a new short-lived access JWT")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Access JWT renewed"),
            @ApiResponse(responseCode = "401", description = "Missing, expired, or revoked refresh cookie"),
            @ApiResponse(responseCode = "403", description = "Missing CSRF header")
    })
    public ResponseEntity<LoginResponse> refresh(HttpServletRequest request) {
        requireCsrfHeader(request);
        String raw = readCookie(request, RefreshTokenService.COOKIE_NAME);
        Optional<RefreshTokenService.Rotated> rotated = refreshTokens.rotate(raw);
        if (rotated.isEmpty()) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .header(HttpHeaders.SET_COOKIE, refreshTokens.clearCookie().toString())
                    .build();
        }
        RefreshTokenService.Rotated result = rotated.get();
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, result.cookie().toString())
                .body(new LoginResponse(jwt.generate(result.user()), "Bearer"));
    }

    @PostMapping("/logout")
    @Operation(summary = "Revoke the refresh token and clear the refresh cookie")
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "Session revoked"),
            @ApiResponse(responseCode = "403", description = "Missing CSRF header")
    })
    public ResponseEntity<Void> logout(HttpServletRequest request) {
        requireCsrfHeader(request);
        String raw = readCookie(request, RefreshTokenService.COOKIE_NAME);
        ResponseCookie cleared = refreshTokens.revoke(raw);
        return ResponseEntity.noContent()
                .header(HttpHeaders.SET_COOKIE, cleared.toString())
                .build();
    }

    private static void requireCsrfHeader(HttpServletRequest request) {
        String value = request.getHeader(RefreshTokenService.CSRF_HEADER);
        if (value == null || value.isBlank()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Missing CSRF protection header");
        }
    }

    private static String readCookie(HttpServletRequest request, String name) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) return null;
        for (Cookie cookie : cookies) {
            if (name.equals(cookie.getName())) {
                return cookie.getValue();
            }
        }
        return null;
    }
}