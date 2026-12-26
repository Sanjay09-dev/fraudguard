package com.fraudguard.backend.auth;

import com.fraudguard.backend.user.Role;
import com.fraudguard.backend.user.User;
import com.fraudguard.backend.user.UserRepository;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class RefreshTokenServiceTest {

    @Test
    void issueStoresOnlySha256HashAndBuildsHttpOnlyCookie() {
        RefreshTokenRepository repo = mock(RefreshTokenRepository.class);
        UserRepository users = mock(UserRepository.class);
        when(repo.save(any())).thenAnswer(inv -> inv.getArgument(0));
        Clock clock = Clock.fixed(Instant.parse("2026-12-26T00:00:00Z"), ZoneOffset.UTC);

        RefreshTokenService service = new RefreshTokenService(repo, users, Duration.ofDays(7), true, clock);
        RefreshTokenService.Issued issued = service.issue(42L);

        ArgumentCaptor<RefreshToken> saved = ArgumentCaptor.forClass(RefreshToken.class);
        verify(repo).save(saved.capture());
        assertThat(saved.getValue().getTokenHash())
                .isEqualTo(RefreshTokenService.sha256(issued.rawToken()))
                .isNotEqualTo(issued.rawToken());
        assertThat(issued.cookie().isHttpOnly()).isTrue();
        assertThat(issued.cookie().isSecure()).isTrue();
        assertThat(issued.cookie().getSameSite()).isEqualTo("Lax");
        assertThat(issued.cookie().getPath()).isEqualTo("/api/auth");
    }

    @Test
    void rotateRevokesOldTokenAndRejectsReuse() {
        RefreshTokenRepository repo = mock(RefreshTokenRepository.class);
        UserRepository users = mock(UserRepository.class);
        Clock clock = Clock.fixed(Instant.parse("2026-12-26T00:00:00Z"), ZoneOffset.UTC);
        User user = new User("analyst", "a@example.com", "hash", Role.ANALYST);

        RefreshToken existing = new RefreshToken(7L, RefreshTokenService.sha256("raw-1"),
                clock.instant().plus(Duration.ofDays(1)));
        when(repo.findByTokenHash(RefreshTokenService.sha256("raw-1"))).thenReturn(Optional.of(existing));
        when(users.findById(7L)).thenReturn(Optional.of(user));
        when(repo.save(any())).thenAnswer(inv -> inv.getArgument(0));

        RefreshTokenService service = new RefreshTokenService(repo, users, Duration.ofDays(7), false, clock);
        Optional<RefreshTokenService.Rotated> rotated = service.rotate("raw-1");

        assertThat(rotated).isPresent();
        assertThat(existing.isRevoked()).isTrue();
        assertThat(service.rotate("raw-1")).isEmpty();
    }
}
