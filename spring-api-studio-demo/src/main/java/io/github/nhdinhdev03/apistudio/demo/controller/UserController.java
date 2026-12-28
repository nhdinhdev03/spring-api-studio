package io.github.nhdinhdev03.apistudio.demo.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/users")
@Tag(name = "Users", description = "Protected user profile endpoint")
@SecurityRequirement(name = "bearerAuth")
public class UserController {

    @GetMapping("/me")
    @Operation(summary = "Inspect authenticated user claims")
    public Map<String, Object> me(Authentication authentication) {
        @SuppressWarnings("unchecked")
        Map<String, Object> claims = authentication.getCredentials() instanceof Map<?, ?> m
                ? (Map<String, Object>) m
                : Map.of();

        Map<String, Object> profile = new LinkedHashMap<>();
        profile.put("email", authentication.getName());
        profile.put("name", claims.getOrDefault("name", authentication.getName()));
        profile.put("roles", claims.getOrDefault("roles", authentication.getAuthorities()));
        profile.put("issuer", claims.getOrDefault("iss", "spring-api-studio-demo"));
        profile.put("authenticated", true);
        return profile;
    }
}
