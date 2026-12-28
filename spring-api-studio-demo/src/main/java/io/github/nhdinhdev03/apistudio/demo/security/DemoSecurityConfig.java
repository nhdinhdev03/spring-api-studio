package io.github.nhdinhdev03.apistudio.demo.security;

import io.github.nhdinhdev03.apistudio.autoconfigure.ApiStudioProperties;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

import java.nio.charset.StandardCharsets;

@Configuration
@EnableWebSecurity
@EnableMethodSecurity
public class DemoSecurityConfig {

    private static final String PROBLEM_JSON_UTF8 = MediaType.APPLICATION_PROBLEM_JSON_VALUE + ";charset=UTF-8";

    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            DemoJwtService jwtService,
            DemoAuthService authService,
            ObjectProvider<ApiStudioProperties> studioPropertiesProvider
    ) throws Exception {
        ApiStudioProperties studioProperties = studioPropertiesProvider.getIfAvailable();
        String studioPath = studioProperties != null
                ? studioProperties.normalizedPath()
                : ApiStudioProperties.DEFAULT_PATH;

        return http
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(sm -> sm.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .exceptionHandling(ex -> ex
                        .authenticationEntryPoint((req, res, authEx) -> {
                            res.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
                            res.setCharacterEncoding(StandardCharsets.UTF_8.name());
                            res.setContentType(PROBLEM_JSON_UTF8);
                            res.getWriter().write(
                                    "{\"type\":\"https://spring-api-studio.dev/errors/unauthorized\","
                                            + "\"title\":\"Unauthorized\","
                                            + "\"status\":401,"
                                            + "\"detail\":\"Missing, expired, or revoked Bearer JWT. Call POST /api/auth/login first.\"}"
                            );
                        })
                        .accessDeniedHandler((req, res, deniedEx) -> {
                            res.setStatus(HttpServletResponse.SC_FORBIDDEN);
                            res.setCharacterEncoding(StandardCharsets.UTF_8.name());
                            res.setContentType(PROBLEM_JSON_UTF8);
                            res.getWriter().write(
                                    "{\"type\":\"https://spring-api-studio.dev/errors/forbidden\","
                                            + "\"title\":\"Forbidden\","
                                            + "\"status\":403,"
                                            + "\"detail\":\"ADMIN role required. Switch account to admin@springstudio.dev / admin123.\"}"
                            );
                        })
                )
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(
                                "/",
                                "/error",
                                studioPath,
                                studioPath + "/**",
                                "/v3/api-docs",
                                "/v3/api-docs/**",
                                "/api/auth/**"
                        ).permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/products", "/api/products/**").permitAll()
                        .anyRequest().authenticated()
                )
                .addFilterBefore(new DemoJwtAuthFilter(jwtService, authService), UsernamePasswordAuthenticationFilter.class)
                .build();
    }
}
