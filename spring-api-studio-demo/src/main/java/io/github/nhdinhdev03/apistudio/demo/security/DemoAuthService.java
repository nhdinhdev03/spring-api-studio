package io.github.nhdinhdev03.apistudio.demo.security;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * In-memory demo auth store using real BCrypt password hashes, TTL-bounded refresh tokens,
 * and a TTL-bounded revoked JWT ID (jti) map to simulate real-world login/refresh/logout flows.
 */
@Service
public class DemoAuthService {

    static final int MAX_ENTRIES = 1000;
    static final Duration DEFAULT_REFRESH_TTL = Duration.ofDays(7);
    static final Duration DEFAULT_REVOKED_JTI_TTL = Duration.ofHours(2);

    public record DemoUser(String email, String name, String passwordHash, List<String> roles) {
    }

    private record RefreshTokenEntry(String email, Instant expiresAt) {
    }

    private final Map<String, DemoUser> users = new ConcurrentHashMap<>();
    private final Map<String, RefreshTokenEntry> refreshTokens = new LinkedHashMap<>();
    private final Map<String, Instant> revokedJtis = new LinkedHashMap<>();
    private final PasswordEncoder passwordEncoder;

    public DemoAuthService(PasswordEncoder passwordEncoder) {
        this.passwordEncoder = passwordEncoder;
        register("alex@springstudio.dev", "Alex Rivera", "studio123", List.of("USER"));
        register("admin@springstudio.dev", "Taylor Chen", "admin123", List.of("USER", "ADMIN"));
    }

    private void register(String email, String name, String rawPassword, List<String> roles) {
        users.put(email.toLowerCase(Locale.ROOT), new DemoUser(email, name, passwordEncoder.encode(rawPassword), roles));
    }

    public static Optional<String> extractBearerToken(String authorizationHeader) {
        if (authorizationHeader == null) {
            return Optional.empty();
        }
        String trimmed = authorizationHeader.trim();
        if (trimmed.length() > 7 && trimmed.regionMatches(true, 0, "Bearer ", 0, 7)) {
            String token = trimmed.substring(7).trim();
            return token.isEmpty() ? Optional.empty() : Optional.of(token);
        }
        return Optional.empty();
    }

    public Optional<DemoUser> authenticate(String email, String rawPassword) {
        if (email == null || rawPassword == null) {
            return Optional.empty();
        }
        DemoUser user = users.get(email.trim().toLowerCase(Locale.ROOT));
        if (user != null && passwordEncoder.matches(rawPassword, user.passwordHash())) {
            return Optional.of(user);
        }
        return Optional.empty();
    }

    public void storeRefreshToken(String token, String email) {
        storeRefreshToken(token, email, Instant.now().plus(DEFAULT_REFRESH_TTL));
    }

    public void storeRefreshToken(String token, String email, Instant expiresAt) {
        if (token == null || token.isBlank() || email == null || email.isBlank() || expiresAt == null) {
            return;
        }
        Instant now = Instant.now();
        if (!expiresAt.isAfter(now)) {
            return;
        }
        String key = token.trim();
        String normalizedEmail = email.trim().toLowerCase(Locale.ROOT);
        synchronized (refreshTokens) {
            evictExpiredRefreshTokens(now);
            refreshTokens.remove(key);
            trimToCapacity(refreshTokens, MAX_ENTRIES - 1);
            refreshTokens.put(key, new RefreshTokenEntry(normalizedEmail, expiresAt));
        }
    }

    public Optional<DemoUser> consumeRefreshToken(String token) {
        if (token == null || token.isBlank()) {
            return Optional.empty();
        }
        Instant now = Instant.now();
        RefreshTokenEntry entry;
        synchronized (refreshTokens) {
            evictExpiredRefreshTokens(now);
            entry = refreshTokens.remove(token.trim());
        }
        if (entry == null || !entry.expiresAt().isAfter(now)) {
            return Optional.empty();
        }
        return Optional.ofNullable(users.get(entry.email()));
    }

    public void revokeRefreshToken(String token) {
        if (token == null || token.isBlank()) {
            return;
        }
        synchronized (refreshTokens) {
            refreshTokens.remove(token.trim());
        }
    }

    public void revokeAccessJti(String jti) {
        revokeAccessJti(jti, Instant.now().plus(DEFAULT_REVOKED_JTI_TTL));
    }

    public void revokeAccessJti(String jti, Instant expiresAt) {
        if (jti == null || jti.isBlank() || expiresAt == null) {
            return;
        }
        Instant now = Instant.now();
        if (!expiresAt.isAfter(now)) {
            return;
        }
        String key = jti.trim();
        synchronized (revokedJtis) {
            evictExpiredInstants(revokedJtis, now);
            revokedJtis.remove(key);
            trimToCapacity(revokedJtis, MAX_ENTRIES - 1);
            revokedJtis.put(key, expiresAt);
        }
    }

    public boolean isAccessJtiRevoked(String jti) {
        if (jti == null || jti.isBlank()) {
            return false;
        }
        Instant now = Instant.now();
        synchronized (revokedJtis) {
            evictExpiredInstants(revokedJtis, now);
            Instant expiresAt = revokedJtis.get(jti.trim());
            return expiresAt != null && expiresAt.isAfter(now);
        }
    }

    private static void evictExpiredRefreshTokens(Map<String, RefreshTokenEntry> map, Instant now) {
        map.entrySet().removeIf(e -> !e.getValue().expiresAt().isAfter(now));
    }

    private void evictExpiredRefreshTokens(Instant now) {
        evictExpiredRefreshTokens(refreshTokens, now);
    }

    private static void evictExpiredInstants(Map<String, Instant> map, Instant now) {
        map.entrySet().removeIf(e -> !e.getValue().isAfter(now));
    }

    private static <K, V> void trimToCapacity(Map<K, V> map, int maxSize) {
        Iterator<Map.Entry<K, V>> it = map.entrySet().iterator();
        while (map.size() > maxSize && it.hasNext()) {
            it.next();
            it.remove();
        }
    }
}
