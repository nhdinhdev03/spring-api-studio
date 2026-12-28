package io.github.nhdinhdev03.apistudio.demo.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Collection;
import java.util.List;

public class DemoJwtAuthFilter extends OncePerRequestFilter {

    private final DemoJwtService jwtService;
    private final DemoAuthService authService;

    public DemoJwtAuthFilter(DemoJwtService jwtService, DemoAuthService authService) {
        this.jwtService = jwtService;
        this.authService = authService;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        String header = request.getHeader("Authorization");
        if (header != null && header.startsWith("Bearer ")) {
            String token = header.substring(7).trim();
            jwtService.verifyAndParse(token).ifPresent(claims -> {
                String jti = claims.get("jti") == null ? null : String.valueOf(claims.get("jti"));
                if (!authService.isAccessJtiRevoked(jti)) {
                    String subject = String.valueOf(claims.getOrDefault("sub", "user"));
                    List<SimpleGrantedAuthority> authorities = extractAuthorities(claims.get("roles"));
                    var auth = new UsernamePasswordAuthenticationToken(subject, claims, authorities);
                    SecurityContextHolder.getContext().setAuthentication(auth);
                }
            });
        }
        filterChain.doFilter(request, response);
    }

    private List<SimpleGrantedAuthority> extractAuthorities(Object rolesObj) {
        if (rolesObj instanceof Collection<?> col) {
            return col.stream()
                    .map(r -> new SimpleGrantedAuthority("ROLE_" + String.valueOf(r)))
                    .toList();
        }
        return List.of(new SimpleGrantedAuthority("ROLE_USER"));
    }
}
