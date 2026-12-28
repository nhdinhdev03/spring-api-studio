package io.github.nhdinhdev03.apistudio.demo.controller;

import io.github.nhdinhdev03.apistudio.demo.security.DemoJwtService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/auth")
@Tag(name = "Auth", description = "Demo JWT authentication endpoints")
public class AuthController {

    private static final String DEMO_EMAIL = "alex@springstudio.dev";
    private static final String DEMO_NAME = "Alex Rivera";
    private static final List<String> DEMO_ROLES = List.of("USER", "ARCHITECT");

    private final DemoJwtService jwtService;

    public AuthController(DemoJwtService jwtService) {
        this.jwtService = jwtService;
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

    public record AuthTokenResponse(
            String tokenType,
            String accessToken,
            String refreshToken,
            long expiresInSeconds,
            Map<String, Object> user
    ) {
    }

    @PostMapping("/login")
    @Operation(summary = "Sign in & issue JWT (auto-captured by Studio)")
    public ResponseEntity<?> login(@Valid @RequestBody LoginRequest request) {
        if (!DEMO_EMAIL.equalsIgnoreCase(request.email()) || !"studio123".equals(request.password())) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of(
                            "error", "invalid_credentials",
                            "hint", "Use demo account alex@springstudio.dev / studio123"
                    ));
        }
        String accessToken = jwtService.issueAccessToken(DEMO_EMAIL, DEMO_NAME, DEMO_ROLES);
        String refreshToken = jwtService.issueRefreshToken(DEMO_EMAIL);
        return ResponseEntity.ok(new AuthTokenResponse(
                "Bearer",
                accessToken,
                refreshToken,
                jwtService.getTtlSeconds(),
                Map.of("email", DEMO_EMAIL, "name", DEMO_NAME, "roles", DEMO_ROLES)
        ));
    }

    @PostMapping("/refresh")
    @Operation(summary = "Rotate access JWT from refresh token")
    public AuthTokenResponse refresh(@Valid @RequestBody RefreshRequest request) {
        String accessToken = jwtService.issueAccessToken(DEMO_EMAIL, DEMO_NAME, DEMO_ROLES);
        String newRefresh = jwtService.issueRefreshToken(DEMO_EMAIL);
        return new AuthTokenResponse(
                "Bearer",
                accessToken,
                newRefresh,
                jwtService.getTtlSeconds(),
                Map.of("email", DEMO_EMAIL, "name", DEMO_NAME, "roles", DEMO_ROLES)
        );
    }
}
