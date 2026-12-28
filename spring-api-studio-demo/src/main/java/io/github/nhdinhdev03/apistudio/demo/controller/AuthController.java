package io.github.nhdinhdev03.apistudio.demo.controller;

import io.github.nhdinhdev03.apistudio.demo.security.DemoAuthService;
import io.github.nhdinhdev03.apistudio.demo.security.DemoJwtService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.time.Instant;
import java.util.Map;

@RestController
@RequestMapping("/api/auth")
@Tag(name = "Auth", description = "BCrypt login, refresh rotation & JWT logout revocation")
public class AuthController {

    private final DemoJwtService jwtService;
    private final DemoAuthService authService;

    public AuthController(DemoJwtService jwtService, DemoAuthService authService) {
        this.jwtService = jwtService;
        this.authService = authService;
    }

    public record LoginRequest(
            @Schema(example = "alex@springstudio.dev") @Email @NotBlank String email,
            @Schema(example = "studio123") @NotBlank String password
    ) {
    }

    public record RefreshRequest(
            @Schema(example = "rt_sample_refresh_token") @NotBlank String refreshToken
    ) {
    }

    public record LogoutRequest(
            @Schema(example = "rt_sample_refresh_token") String refreshToken
    ) {
    }

    public record AuthTokenResponse(
            String tokenType,
            String accessToken,
            String refreshToken,
            long expiresInSeconds,
            Map<String, Object> user
    ) {
    }

    @PostMapping("/login")
    @Operation(summary = "Sign in with BCrypt account (USER or ADMIN)")
    public ResponseEntity<?> login(@Valid @RequestBody LoginRequest request) {
        var userOpt = authService.authenticate(request.email(), request.password());
        if (userOpt.isEmpty()) {
            ProblemDetail pd = ProblemDetail.forStatusAndDetail(
                    HttpStatus.UNAUTHORIZED,
                    "Invalid credentials. Try alex@springstudio.dev / studio123 (USER) or admin@springstudio.dev / admin123 (ADMIN)."
            );
            pd.setTitle("Authentication Failed");
            pd.setType(URI.create("https://spring-api-studio.dev/errors/invalid-credentials"));
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(pd);
        }
        return ResponseEntity.ok(issuePair(userOpt.get()));
    }

    @PostMapping("/refresh")
    @Operation(summary = "Rotate access JWT using a valid refresh token")
    public ResponseEntity<?> refresh(@Valid @RequestBody RefreshRequest request) {
        var userOpt = authService.consumeRefreshToken(request.refreshToken());
        if (userOpt.isEmpty()) {
            ProblemDetail pd = ProblemDetail.forStatusAndDetail(
                    HttpStatus.UNAUTHORIZED,
                    "Refresh token is invalid, expired, or already rotated."
            );
            pd.setTitle("Invalid Refresh Token");
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(pd);
        }
        return ResponseEntity.ok(issuePair(userOpt.get()));
    }

    @PostMapping("/logout")
    @Operation(summary = "Revoke current access JWT (jti) and optional refresh token")
    public ResponseEntity<Map<String, Object>> logout(
            @RequestHeader(value = "Authorization", required = false) String authHeader,
            @RequestBody(required = false) LogoutRequest body
    ) {
        boolean accessRevoked = false;
        var tokenOpt = DemoAuthService.extractBearerToken(authHeader);
        if (tokenOpt.isPresent()) {
            var parsed = jwtService.verifyAndParse(tokenOpt.get());
            if (parsed.isPresent() && parsed.get().get("jti") != null) {
                Map<String, Object> claims = parsed.get();
                Instant expiresAt = claims.get("exp") instanceof Number expNum
                        ? Instant.ofEpochSecond(expNum.longValue())
                        : Instant.now().plusSeconds(jwtService.getTtlSeconds());
                authService.revokeAccessJti(String.valueOf(claims.get("jti")), expiresAt);
                accessRevoked = true;
            }
        }
        if (body != null && body.refreshToken() != null) {
            authService.revokeRefreshToken(body.refreshToken());
        }
        return ResponseEntity.ok(Map.of(
                "status", "logged_out",
                "accessTokenRevoked", accessRevoked
        ));
    }

    private AuthTokenResponse issuePair(DemoAuthService.DemoUser user) {
        String accessToken = jwtService.issueAccessToken(user.email(), user.name(), user.roles());
        String refreshToken = jwtService.issueRefreshToken(user.email());
        authService.storeRefreshToken(
                refreshToken,
                user.email(),
                Instant.now().plusSeconds(jwtService.getRefreshTtlSeconds())
        );
        return new AuthTokenResponse(
                "Bearer",
                accessToken,
                refreshToken,
                jwtService.getTtlSeconds(),
                Map.of("email", user.email(), "name", user.name(), "roles", user.roles())
        );
    }
}
