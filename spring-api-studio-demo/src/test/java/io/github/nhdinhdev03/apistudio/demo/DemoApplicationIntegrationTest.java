package io.github.nhdinhdev03.apistudio.demo;

import io.github.nhdinhdev03.apistudio.model.ApiTraceRecord;
import io.github.nhdinhdev03.apistudio.profiler.StudioTraceFilter;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class DemoApplicationIntegrationTest {

    @Autowired
    private TestRestTemplate restTemplate;

    @Test
    void studioUiLoginAndNPlusOneVsOptimizedWorkEndToEnd() {
        ResponseEntity<String> ui = restTemplate.getForEntity("/api-studio", String.class);
        assertThat(ui.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(ui.getBody()).contains("__SPRING_API_STUDIO_CONFIG__");

        ResponseEntity<String> openApi = restTemplate.getForEntity("/v3/api-docs", String.class);
        assertThat(openApi.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(openApi.getBody()).contains("/api/orders/n-plus-one");

        // Unauthenticated call to protected orders returns 401
        ResponseEntity<String> unauth = restTemplate.getForEntity("/api/orders/n-plus-one", String.class);
        assertThat(unauth.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);

        // Login returns valid 3-part JWT
        ResponseEntity<Map> loginRes = restTemplate.postForEntity(
                "/api/auth/login",
                Map.of("email", "alex@springstudio.dev", "password", "studio123"),
                Map.class
        );
        assertThat(loginRes.getStatusCode()).isEqualTo(HttpStatus.OK);
        String jwt = String.valueOf(loginRes.getBody().get("accessToken"));
        assertThat(jwt.split("\\.")).hasSize(3);

        // N+1 endpoint triggers >= 7 SQL queries and N+1 alert on order_items
        HttpHeaders n1Headers = new HttpHeaders();
        n1Headers.setBearerAuth(jwt);
        n1Headers.set(StudioTraceFilter.HEADER_TRACE, "test-n1");
        ResponseEntity<List> n1Res = restTemplate.exchange(
                "/api/orders/n-plus-one", HttpMethod.GET, new HttpEntity<>(n1Headers), List.class
        );
        assertThat(n1Res.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(n1Res.getBody()).hasSize(6);
        assertThat(n1Res.getHeaders().getFirst(StudioTraceFilter.HEADER_N_PLUS_ONE)).isEqualTo("true");
        assertThat(Integer.parseInt(n1Res.getHeaders().getFirst(StudioTraceFilter.HEADER_SQL_COUNT))).isGreaterThanOrEqualTo(7);

        ResponseEntity<ApiTraceRecord> n1Trace = restTemplate.getForEntity(
                "/api-studio/internal/traces/test-n1", ApiTraceRecord.class
        );
        assertThat(n1Trace.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(n1Trace.getBody().nPlusOneDetected()).isTrue();
        assertThat(n1Trace.getBody().nPlusOneFindings())
                .anySatisfy(f -> assertThat(f.tableName()).isEqualTo("order_items"));

        // Optimized JOIN FETCH endpoint executes exactly 1 SQL query
        HttpHeaders optHeaders = new HttpHeaders();
        optHeaders.setBearerAuth(jwt);
        optHeaders.set(StudioTraceFilter.HEADER_TRACE, "test-opt");
        ResponseEntity<List> optRes = restTemplate.exchange(
                "/api/orders/optimized", HttpMethod.GET, new HttpEntity<>(optHeaders), List.class
        );
        assertThat(optRes.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(optRes.getBody()).hasSize(6);
        assertThat(optRes.getHeaders().getFirst(StudioTraceFilter.HEADER_N_PLUS_ONE)).isEqualTo("false");
        assertThat(optRes.getHeaders().getFirst(StudioTraceFilter.HEADER_SQL_COUNT)).isEqualTo("1");
    }
}
