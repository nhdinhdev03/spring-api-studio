package io.github.nhdinhdev03.apistudio.demo;

import io.github.nhdinhdev03.apistudio.model.ApiTraceRecord;
import io.github.nhdinhdev03.apistudio.model.StudioScenario;
import io.github.nhdinhdev03.apistudio.model.TraceComparison;
import io.github.nhdinhdev03.apistudio.profiler.StudioTraceFilter;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class DemoApplicationIntegrationTest {

    @Autowired
    private TestRestTemplate restTemplate;

    private String login(String email, String password) {
        ResponseEntity<Map> res = restTemplate.postForEntity(
                "/api/auth/login",
                Map.of("email", email, "password", password),
                Map.class
        );
        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.OK);
        return String.valueOf(res.getBody().get("accessToken"));
    }

    @Test
    void studioScenariosAndFullRealWorldLabsWorkEndToEnd() {
        // 1. UI & 6 guided labs
        ResponseEntity<String> ui = restTemplate.getForEntity("/api-studio", String.class);
        assertThat(ui.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(ui.getBody()).contains("__SPRING_API_STUDIO_CONFIG__");

        ResponseEntity<StudioScenario[]> scenarios = restTemplate.getForEntity(
                "/api-studio/internal/scenarios", StudioScenario[].class
        );
        assertThat(scenarios.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(scenarios.getBody()).hasSize(6);

        // 2. Public paginated products
        ResponseEntity<Map> products = restTemplate.getForEntity(
                "/api/products?category=Keyboards&maxPrice=150&page=0&size=5&sort=price,asc", Map.class
        );
        assertThat(products.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat((List<?>) products.getBody().get("content")).hasSize(3);

        // 3. RBAC: USER gets 403 on admin dashboard, ADMIN gets 200
        String userJwt = login("alex@springstudio.dev", "studio123");
        HttpHeaders userHeaders = new HttpHeaders();
        userHeaders.setBearerAuth(userJwt);
        ResponseEntity<String> forbidden = restTemplate.exchange(
                "/api/admin/dashboard", HttpMethod.GET, new HttpEntity<>(userHeaders), String.class
        );
        assertThat(forbidden.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);

        String adminJwt = login("admin@springstudio.dev", "admin123");
        HttpHeaders adminHeaders = new HttpHeaders();
        adminHeaders.setBearerAuth(adminJwt);
        ResponseEntity<Map> dashboard = restTemplate.exchange(
                "/api/admin/dashboard", HttpMethod.GET, new HttpEntity<>(adminHeaders), Map.class
        );
        assertThat(dashboard.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(dashboard.getBody()).containsKey("grossRevenue").containsKey("lowStockProducts");

        // 4. N+1 (7 SQL) vs Batched (2 SQL) vs Optimized JOIN FETCH (1 SQL) + Compare
        HttpHeaders n1H = new HttpHeaders();
        n1H.setBearerAuth(userJwt);
        n1H.set(StudioTraceFilter.HEADER_TRACE, "demo-n1");
        ResponseEntity<List> n1Res = restTemplate.exchange("/api/orders/n-plus-one", HttpMethod.GET, new HttpEntity<>(n1H), List.class);
        assertThat(n1Res.getHeaders().getFirst(StudioTraceFilter.HEADER_N_PLUS_ONE)).isEqualTo("true");
        assertThat(Integer.parseInt(n1Res.getHeaders().getFirst(StudioTraceFilter.HEADER_SQL_COUNT))).isGreaterThanOrEqualTo(7);

        HttpHeaders batchH = new HttpHeaders();
        batchH.setBearerAuth(userJwt);
        batchH.set(StudioTraceFilter.HEADER_TRACE, "demo-batch");
        ResponseEntity<List> batchRes = restTemplate.exchange("/api/orders/batched", HttpMethod.GET, new HttpEntity<>(batchH), List.class);
        assertThat(batchRes.getHeaders().getFirst(StudioTraceFilter.HEADER_N_PLUS_ONE)).isEqualTo("false");
        assertThat(batchRes.getHeaders().getFirst(StudioTraceFilter.HEADER_SQL_COUNT)).isEqualTo("2");

        HttpHeaders optH = new HttpHeaders();
        optH.setBearerAuth(userJwt);
        optH.set(StudioTraceFilter.HEADER_TRACE, "demo-opt");
        ResponseEntity<List> optRes = restTemplate.exchange("/api/orders/optimized", HttpMethod.GET, new HttpEntity<>(optH), List.class);
        assertThat(optRes.getHeaders().getFirst(StudioTraceFilter.HEADER_N_PLUS_ONE)).isEqualTo("false");
        assertThat(optRes.getHeaders().getFirst(StudioTraceFilter.HEADER_SQL_COUNT)).isEqualTo("1");

        ResponseEntity<TraceComparison> cmp = restTemplate.getForEntity(
                "/api-studio/internal/traces/compare?baseline=demo-n1&candidate=demo-opt", TraceComparison.class
        );
        assertThat(cmp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(cmp.getBody().nPlusOneResolved()).isTrue();
        assertThat(cmp.getBody().sqlCountReductionPct()).isGreaterThan(80.0);

        // 5. Slow SQL report triggers SLOW flag (>100ms)
        HttpHeaders slowH = new HttpHeaders();
        slowH.setBearerAuth(userJwt);
        slowH.set(StudioTraceFilter.HEADER_TRACE, "demo-slow");
        ResponseEntity<Map> slowRes = restTemplate.exchange(
                "/api/reports/revenue-slow?delayMs=130", HttpMethod.GET, new HttpEntity<>(slowH), Map.class
        );
        assertThat(slowRes.getStatusCode()).isEqualTo(HttpStatus.OK);
        ApiTraceRecord slowTrace = restTemplate.getForObject("/api-studio/internal/traces/demo-slow", ApiTraceRecord.class);
        assertThat(slowTrace.slowQueryCount()).isGreaterThanOrEqualTo(1);
        assertThat(slowTrace.sqlQueries().get(0).parameters()).contains("130");

        // 6. RFC 7807 validation & 404 ProblemDetail
        HttpHeaders badOrderH = new HttpHeaders();
        badOrderH.setBearerAuth(userJwt);
        badOrderH.setContentType(MediaType.APPLICATION_JSON);
        ResponseEntity<Map> badOrder = restTemplate.exchange(
                "/api/orders",
                HttpMethod.POST,
                new HttpEntity<>("{\"customerEmail\":\"bad\",\"items\":[]}", badOrderH),
                Map.class
        );
        assertThat(badOrder.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(badOrder.getBody()).containsKey("errors");

        ResponseEntity<Map> missing = restTemplate.exchange(
                "/api/orders/9999", HttpMethod.GET, new HttpEntity<>(userHeaders), Map.class
        );
        assertThat(missing.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);

        // 7. Logout revokes JWT jti -> subsequent /api/users/me returns 401
        ResponseEntity<Map> logoutRes = restTemplate.exchange(
                "/api/auth/logout", HttpMethod.POST, new HttpEntity<>(userHeaders), Map.class
        );
        assertThat(logoutRes.getStatusCode()).isEqualTo(HttpStatus.OK);
        ResponseEntity<String> afterLogout = restTemplate.exchange(
                "/api/users/me", HttpMethod.GET, new HttpEntity<>(userHeaders), String.class
        );
        assertThat(afterLogout.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }
}
