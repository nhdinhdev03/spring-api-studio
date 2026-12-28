package io.github.nhdinhdev03.apistudio.demo.security;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * In-memory demo auth store using real BCrypt password hashes, active refresh tokens,
 * and a revoked JWT ID (jti) set to simulate real-world login/refresh/logout flows.
 */
@Service
public class DemoAuthService {

    public record DemoUser(String email, String name, String passwordHash, List<String> roles) {
    }

    private final Map<String, DemoUser> users = new ConcurrentHashMap<>();
    private final Map<String, String> refreshTokens = new ConcurrentHashMap<>();
    private final Set<String> revokedJtis = ConcurrentHashMap.newKeySet();
    private final PasswordEncoder passwordEncoder;

    public DemoAuthService(PasswordEncoder passwordEncoder) {
        this.passwordEncoder = passwordEncoder;
        register("alex@springstudio.dev", "Alex Rivera", "studio123", List.of("USER"));
        register("admin@springstudio.dev", "Taylor Chen", "admin123", List.of("USER", "ADMIN"));
    }

    private void register(String email, String name, String rawPassword, List<String> roles) {
        users.put(email.toLowerCase(), new DemoUser(email, name, passwordEncoder.encode(rawPassword), roles));
    }

    public Optional<DemoUser> authenticate(String email, String rawPassword) {
        if (email == null || rawPassword == null) {
            return Optional.empty();
        }
        DemoUser user = users.get(email.trim().toLowerCase());
        if (user != null && passwordEncoder.matches(rawPassword, user.passwordHash())) {
            return Optional.of(user);
        }
        return Optional.empty();
    }

    public void storeRefreshToken(String token, String email) {
        refreshTokens.put(token, email.toLowerCase());
    }

    public Optional<DemoUser> consumeRefreshToken(String token) {
        if (token == null || token.isBlank()) {
            return Optional.empty();
        }
        String email = refreshTokens.remove(token.trim());
        if (email == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(users.get(email));
    }

    public void revokeRefreshToken(String token) {
        if (token != null && !token.isBlank()) {
            refreshTokens.remove(token.trim());
        }
    }

    public void revokeAccessJti(String jti) {
        if (jti != null && !jti.isBlank()) {
            revokedJtis.add(jti);
        }
    }

    public boolean isAccessJtiRevoked(String jti) {
        return jti != null && revokedJtis.contains(jti);
    }
}
