package io.github.nhdinhdev03.apistudio.demo.security;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Pure-JDK HS256 JWT token issuer and verifier for the demo application.
 */
@Service
public class DemoJwtService {

    private static final String HMAC_ALG = "HmacSHA256";
    private static final String EXPECTED_ALG = "HS256";
    private static final String EXPECTED_TYP = "JWT";
    private static final String ISSUER = "spring-api-studio-demo";
    private static final int REFRESH_TOKEN_BYTES = 32;
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private static final Base64.Encoder B64_ENC = Base64.getUrlEncoder().withoutPadding();
    private static final Base64.Decoder B64_DEC = Base64.getUrlDecoder();

    private final byte[] secret;
    private final long ttlSeconds;
    private final long refreshTtlSeconds;
    private final ObjectMapper objectMapper;

    public DemoJwtService(
            @Value("${demo.jwt.secret:}") String configuredSecret,
            @Value("${demo.jwt.ttl-seconds:3600}") long ttlSeconds,
            ObjectMapper objectMapper
    ) {
        if (configuredSecret != null && configuredSecret.length() >= 32) {
            this.secret = configuredSecret.getBytes(StandardCharsets.UTF_8);
        } else {
            byte[] generated = new byte[32];
            SECURE_RANDOM.nextBytes(generated);
            this.secret = generated;
        }
        this.ttlSeconds = Math.max(60L, ttlSeconds);
        this.refreshTtlSeconds = Math.max(this.ttlSeconds * 24L, 86_400L);
        this.objectMapper = objectMapper;
    }

    public String issueAccessToken(String email, String name, List<String> roles) {
        Instant now = Instant.now();
        Map<String, Object> header = new LinkedHashMap<>();
        header.put("alg", EXPECTED_ALG);
        header.put("typ", EXPECTED_TYP);

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("sub", email);
        payload.put("name", name);
        payload.put("roles", roles);
        payload.put("iss", ISSUER);
        payload.put("jti", UUID.randomUUID().toString());
        payload.put("iat", now.getEpochSecond());
        payload.put("exp", now.plusSeconds(ttlSeconds).getEpochSecond());

        try {
            String headerB64 = B64_ENC.encodeToString(objectMapper.writeValueAsBytes(header));
            String payloadB64 = B64_ENC.encodeToString(objectMapper.writeValueAsBytes(payload));
            String signingInput = headerB64 + "." + payloadB64;
            String sigB64 = B64_ENC.encodeToString(sign(signingInput));
            return signingInput + "." + sigB64;
        } catch (Exception e) {
            throw new IllegalStateException("Failed to sign demo JWT", e);
        }
    }

    public String issueRefreshToken(String email) {
        byte[] randomBytes = new byte[REFRESH_TOKEN_BYTES];
        SECURE_RANDOM.nextBytes(randomBytes);
        return "rt_" + B64_ENC.encodeToString(randomBytes);
    }

    public long getTtlSeconds() {
        return ttlSeconds;
    }

    public long getRefreshTtlSeconds() {
        return refreshTtlSeconds;
    }

    public Optional<Map<String, Object>> verifyAndParse(String token) {
        if (token == null || token.isBlank()) {
            return Optional.empty();
        }
        String[] parts = token.trim().split("\\.", -1);
        if (parts.length != 3 || parts[0].isEmpty() || parts[1].isEmpty() || parts[2].isEmpty()) {
            return Optional.empty();
        }
        try {
            String signingInput = parts[0] + "." + parts[1];
            byte[] expectedSig = sign(signingInput);
            byte[] actualSig = B64_DEC.decode(parts[2]);
            if (!MessageDigest.isEqual(expectedSig, actualSig)) {
                return Optional.empty();
            }

            Map<String, Object> header = objectMapper.readValue(
                    B64_DEC.decode(parts[0]),
                    new TypeReference<>() {}
            );
            if (!EXPECTED_ALG.equals(header.get("alg"))) {
                return Optional.empty();
            }
            if (header.containsKey("typ") && !EXPECTED_TYP.equals(header.get("typ"))) {
                return Optional.empty();
            }

            Map<String, Object> payload = objectMapper.readValue(
                    B64_DEC.decode(parts[1]),
                    new TypeReference<>() {}
            );
            if (!ISSUER.equals(payload.get("iss"))) {
                return Optional.empty();
            }
            Object expObj = payload.get("exp");
            if (!(expObj instanceof Integer || expObj instanceof Long)) {
                return Optional.empty();
            }
            long expEpochSecond = ((Number) expObj).longValue();
            if (Instant.now().getEpochSecond() >= expEpochSecond) {
                return Optional.empty();
            }
            return Optional.of(payload);
        } catch (Exception e) {
            return Optional.empty();
        }
    }

    private byte[] sign(String data) throws Exception {
        Mac mac = Mac.getInstance(HMAC_ALG);
        mac.init(new SecretKeySpec(secret, HMAC_ALG));
        return mac.doFinal(data.getBytes(StandardCharsets.UTF_8));
    }
}
