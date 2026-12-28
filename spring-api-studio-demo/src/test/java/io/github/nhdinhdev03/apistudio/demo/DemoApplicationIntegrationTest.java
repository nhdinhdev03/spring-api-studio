package io.github.nhdinhdev03.apistudio.demo;

import io.github.nhdinhdev03.apistudio.demo.controller.AuthController.AuthTokenResponse;
import io.github.nhdinhdev03.apistudio.demo.controller.OrderController;
import io.github.nhdinhdev03.apistudio.demo.controller.OrderController.OrderDto;
import io.github.nhdinhdev03.apistudio.demo.controller.ProductController.PageResponse;
import io.github.nhdinhdev03.apistudio.demo.entity.Product;
import io.github.nhdinhdev03.apistudio.model.ApiTraceRecord;
import io.github.nhdinhdev03.apistudio.model.EndpointInfo;
import io.github.nhdinhdev03.apistudio.model.SqlExplainResult;
import io.github.nhdinhdev03.apistudio.model.SqlQueryEvent;
import io.github.nhdinhdev03.apistudio.model.StudioScenario;
import io.github.nhdinhdev03.apistudio.model.TraceComparison;
import io.github.nhdinhdev03.apistudio.profiler.StudioTraceFilter;
import io.github.nhdinhdev03.apistudio.test.AssertNoNPlusOne;
import io.github.nhdinhdev03.apistudio.test.MaxSqlQueries;
import io.github.nhdinhdev03.apistudio.test.SqlProfilerExtension;
import io.github.nhdinhdev03.apistudio.test.SqlTraceAssert;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static io.github.nhdinhdev03.apistudio.test.StudioMockMvcResultMatchers.sqlTrace;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@ExtendWith(SqlProfilerExtension.class)
class DemoApplicationIntegrationTest {

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private OrderController orderController;

    private AuthTokenResponse login(String email, String password) {
        ResponseEntity<AuthTokenResponse> res = restTemplate.postForEntity(
                "/api/auth/login",
                Map.of("email", email, "password", password),
                AuthTokenResponse.class
        );
        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(res.getBody()).isNotNull();
        return res.getBody();
    }

    private HttpHeaders bearerHeaders(String jwt) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(jwt);
        return headers;
    }

    @Test
    @AssertNoNPlusOne
    @MaxSqlQueries(value = 1, selectOnly = true)
    void optimizedOrdersEndpointPassesJunitSqlRegressionGate() {
        List<OrderDto> orders = orderController.listOrdersOptimized();
        assertThat(orders).hasSize(6);
        assertThat(orders).allSatisfy(o -> assertThat(o.items()).hasSize(3));
    }

    @Test
    @AssertNoNPlusOne
    @MaxSqlQueries(value = 2, selectOnly = true)
    void batchedOrdersEndpointPassesJunitSqlRegressionGate() {
        List<OrderDto> orders = orderController.listOrdersBatched();
        assertThat(orders).hasSize(6);
    }

    @Test
    void uiAssetsOpenApiEndpointsAndAllSevenLabsWork() {
        // Root redirect lands on Studio UI
        ResponseEntity<String> home = restTemplate.getForEntity("/", String.class);
        assertThat(home.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(home.getBody()).contains("<script id=\"studio-config\" type=\"application/json\">");

        // Studio UI & strict CSP
        ResponseEntity<String> ui = restTemplate.getForEntity("/api-studio", String.class);
        assertThat(ui.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(ui.getBody())
                .contains("<script id=\"studio-config\" type=\"application/json\">")
                .doesNotContain("__SPRING_API_STUDIO_CONFIG__");
        assertThat(ui.getHeaders().getFirst("Content-Security-Policy")).contains("script-src 'self'");
        assertThat(ui.getHeaders().getFirst("X-Content-Type-Options")).isEqualTo("nosniff");

        // OpenAPI & internal endpoints discovery
        ResponseEntity<Map<String, Object>> openApi = restTemplate.exchange(
                "/v3/api-docs", HttpMethod.GET, null, new ParameterizedTypeReference<>() {}
        );
        assertThat(openApi.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(openApi.getBody()).containsKey("openapi").containsKey("paths");

        ResponseEntity<List<EndpointInfo>> endpoints = restTemplate.exchange(
                "/api-studio/internal/endpoints", HttpMethod.GET, null, new ParameterizedTypeReference<>() {}
        );
        assertThat(endpoints.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(endpoints.getBody()).isNotEmpty();

        // 7 guided labs
        ResponseEntity<List<StudioScenario>> scenarios = restTemplate.exchange(
                "/api-studio/internal/scenarios", HttpMethod.GET, null, new ParameterizedTypeReference<>() {}
        );
        assertThat(scenarios.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(scenarios.getBody())
                .extracting(StudioScenario::id)
                .containsExactly(
                        "n-plus-one-lab",
                        "rbac-jwt-lab",
                        "slow-sql-lab",
                        "validation-errors-lab",
                        "pagination-filter-lab",
                        "crud-lifecycle-lab",
                        "duplicate-explain-lab"
                );
    }

    @Test
    void authRefreshRotationReplayProtectionAndRbacWork() {
        // Login 401
        ResponseEntity<Map<String, Object>> badLogin = restTemplate.exchange(
                "/api/auth/login",
                HttpMethod.POST,
                new HttpEntity<>(Map.of("email", "alex@springstudio.dev", "password", "wrong")),
                new ParameterizedTypeReference<>() {}
        );
        assertThat(badLogin.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);

        // Login 200 USER
        AuthTokenResponse userTokens = login("alex@springstudio.dev", "studio123");
        HttpHeaders userHeaders = bearerHeaders(userTokens.accessToken());

        // /api/users/me 200
        ResponseEntity<Map<String, Object>> me = restTemplate.exchange(
                "/api/users/me", HttpMethod.GET, new HttpEntity<>(userHeaders), new ParameterizedTypeReference<>() {}
        );
        assertThat(me.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(me.getBody()).containsEntry("email", "alex@springstudio.dev");

        // USER gets 403 on admin dashboard
        ResponseEntity<String> forbidden = restTemplate.exchange(
                "/api/admin/dashboard", HttpMethod.GET, new HttpEntity<>(userHeaders), String.class
        );
        assertThat(forbidden.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);

        // ADMIN gets 200 on admin dashboard
        AuthTokenResponse adminTokens = login("admin@springstudio.dev", "admin123");
        ResponseEntity<Map<String, Object>> dashboard = restTemplate.exchange(
                "/api/admin/dashboard", HttpMethod.GET, new HttpEntity<>(bearerHeaders(adminTokens.accessToken())),
                new ParameterizedTypeReference<>() {}
        );
        assertThat(dashboard.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(dashboard.getBody()).containsKey("grossRevenue").containsKey("lowStockProducts");

        // Refresh rotation succeeds, replay of old refresh token returns 401
        ResponseEntity<AuthTokenResponse> rotated = restTemplate.postForEntity(
                "/api/auth/refresh", Map.of("refreshToken", userTokens.refreshToken()), AuthTokenResponse.class
        );
        assertThat(rotated.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(rotated.getBody()).isNotNull();
        assertThat(rotated.getBody().refreshToken()).isNotEqualTo(userTokens.refreshToken());

        ResponseEntity<String> replay = restTemplate.postForEntity(
                "/api/auth/refresh", Map.of("refreshToken", userTokens.refreshToken()), String.class
        );
        assertThat(replay.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);

        // Logout revokes rotated access JWT + refresh token -> /api/users/me returns 401
        HttpHeaders rotatedHeaders = bearerHeaders(rotated.getBody().accessToken());
        rotatedHeaders.setContentType(MediaType.APPLICATION_JSON);
        ResponseEntity<Map<String, Object>> logoutRes = restTemplate.exchange(
                "/api/auth/logout",
                HttpMethod.POST,
                new HttpEntity<>(Map.of("refreshToken", rotated.getBody().refreshToken()), rotatedHeaders),
                new ParameterizedTypeReference<>() {}
        );
        assertThat(logoutRes.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(restTemplate.exchange("/api/users/me", HttpMethod.GET, new HttpEntity<>(rotatedHeaders), String.class)
                .getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void productsPaginationWildcardEscapingGetAndAdminCreateWork() {
        ResponseEntity<PageResponse<Product>> keyboards = restTemplate.exchange(
                "/api/products?category=Keyboards&maxPrice=150&page=0&size=5&sort=price,asc",
                HttpMethod.GET, null, new ParameterizedTypeReference<>() {}
        );
        assertThat(keyboards.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(keyboards.getBody()).isNotNull();
        assertThat(keyboards.getBody().content()).hasSize(3);

        // Wildcard escaping: '%' and '_' must match literally (zero seeded products contain them)
        ResponseEntity<PageResponse<Product>> pct = restTemplate.exchange(
                "/api/products?q=%25", HttpMethod.GET, null, new ParameterizedTypeReference<>() {}
        );
        assertThat(pct.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(pct.getBody()).isNotNull();
        assertThat(pct.getBody().content()).isEmpty();

        ResponseEntity<PageResponse<Product>> underscore = restTemplate.exchange(
                "/api/products?q=_", HttpMethod.GET, null, new ParameterizedTypeReference<>() {}
        );
        assertThat(underscore.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(underscore.getBody()).isNotNull();
        assertThat(underscore.getBody().content()).isEmpty();

        Long firstId = keyboards.getBody().content().get(0).getId();
        assertThat(restTemplate.getForEntity("/api/products/" + firstId, Product.class).getStatusCode())
                .isEqualTo(HttpStatus.OK);
        assertThat(restTemplate.exchange(
                "/api/products/999999", HttpMethod.GET, null, new ParameterizedTypeReference<Map<String, Object>>() {}
        ).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);

        // POST /api/products: 403 for USER, 201 for ADMIN, 409 on duplicate SKU
        AuthTokenResponse userTokens = login("alex@springstudio.dev", "studio123");
        AuthTokenResponse adminTokens = login("admin@springstudio.dev", "admin123");
        String sku = "SKU-IT-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(java.util.Locale.ROOT);
        Map<String, Object> createBody = Map.of(
                "sku", sku,
                "name", "Integration Test Board",
                "category", "Keyboards",
                "price", new BigDecimal("199.00"),
                "stock", 12
        );

        HttpHeaders userH = bearerHeaders(userTokens.accessToken());
        userH.setContentType(MediaType.APPLICATION_JSON);
        assertThat(restTemplate.exchange(
                "/api/products", HttpMethod.POST, new HttpEntity<>(createBody, userH), String.class
        ).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);

        HttpHeaders adminH = bearerHeaders(adminTokens.accessToken());
        adminH.setContentType(MediaType.APPLICATION_JSON);
        ResponseEntity<Product> created = restTemplate.exchange(
                "/api/products", HttpMethod.POST, new HttpEntity<>(createBody, adminH), Product.class
        );
        assertThat(created.getStatusCode()).isEqualTo(HttpStatus.CREATED);

        ResponseEntity<Map<String, Object>> duplicate = restTemplate.exchange(
                "/api/products", HttpMethod.POST, new HttpEntity<>(createBody, adminH),
                new ParameterizedTypeReference<>() {}
        );
        assertThat(duplicate.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
    }

    @Test
    void nPlusOneSlowDuplicateExplainValidationAndCrudLifecycleWorkEndToEnd() throws Exception {
        AuthTokenResponse userTokens = login("alex@springstudio.dev", "studio123");
        String jwt = userTokens.accessToken();
        HttpHeaders userHeaders = bearerHeaders(jwt);

        // MockMvc + StudioMockMvcResultMatchers self-verification
        mockMvc.perform(get("/api/orders/optimized")
                        .header("Authorization", "Bearer " + jwt)
                        .header(StudioTraceFilter.HEADER_TRACE, "demo-mvc-opt"))
                .andExpect(status().isOk())
                .andExpect(sqlTrace().noNPlusOne())
                .andExpect(sqlTrace().noDuplicateQueries())
                .andExpect(sqlTrace().maxQueries(1));

        mockMvc.perform(get("/api/orders/batched")
                        .header("Authorization", "Bearer " + jwt)
                        .header(StudioTraceFilter.HEADER_TRACE, "demo-mvc-batch"))
                .andExpect(status().isOk())
                .andExpect(sqlTrace().noNPlusOne())
                .andExpect(sqlTrace().maxQueries(2));

        // N+1 vs optimized compare via HTTP + SqlTraceAssert
        HttpHeaders n1H = bearerHeaders(jwt);
        n1H.set(StudioTraceFilter.HEADER_TRACE, "demo-n1");
        ResponseEntity<List<OrderDto>> n1Res = restTemplate.exchange(
                "/api/orders/n-plus-one", HttpMethod.GET, new HttpEntity<>(n1H), new ParameterizedTypeReference<>() {}
        );
        assertThat(n1Res.getHeaders().getFirst(StudioTraceFilter.HEADER_N_PLUS_ONE)).isEqualTo("true");
        ApiTraceRecord n1Trace = restTemplate.getForObject("/api-studio/internal/traces/demo-n1", ApiTraceRecord.class);
        assertThat(n1Trace).isNotNull();
        assertThat(n1Trace.nPlusOneDetected()).isTrue();
        assertThat(n1Trace.sqlCount()).isGreaterThanOrEqualTo(7);
        assertThat(n1Trace.sqlQueries().get(0).origin())
                .startsWith("OrderController.java:")
                .doesNotContain("ApplicationFilterChain");
        assertThat(n1Trace.sqlQueries().get(0).stackFrames())
                .noneMatch(f -> f.contains("ApplicationFilterChain"));

        HttpHeaders optH = bearerHeaders(jwt);
        optH.set(StudioTraceFilter.HEADER_TRACE, "demo-opt");
        restTemplate.exchange("/api/orders/optimized", HttpMethod.GET, new HttpEntity<>(optH),
                new ParameterizedTypeReference<List<OrderDto>>() {});
        ApiTraceRecord optTrace = restTemplate.getForObject("/api-studio/internal/traces/demo-opt", ApiTraceRecord.class);
        SqlTraceAssert.assertThat(optTrace).hasNoNPlusOne().hasQueryCountAtMost(1).hasNoDuplicateQueries();

        ResponseEntity<TraceComparison> cmp = restTemplate.getForEntity(
                "/api-studio/internal/traces/compare?baseline=demo-n1&candidate=demo-opt", TraceComparison.class
        );
        assertThat(cmp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(cmp.getBody()).isNotNull();
        assertThat(cmp.getBody().nPlusOneResolved()).isTrue();
        assertThat(cmp.getBody().nPlusOneRegressed()).isFalse();
        assertThat(cmp.getBody().sqlCountReductionPct()).isGreaterThan(80.0);

        // Duplicate queries + EXPLAIN plan
        HttpHeaders dupH = bearerHeaders(jwt);
        dupH.set(StudioTraceFilter.HEADER_TRACE, "demo-dup");
        ResponseEntity<Map<String, Object>> dupRes = restTemplate.exchange(
                "/api/reports/duplicate-queries", HttpMethod.GET, new HttpEntity<>(dupH),
                new ParameterizedTypeReference<>() {}
        );
        assertThat(dupRes.getStatusCode()).isEqualTo(HttpStatus.OK);
        ApiTraceRecord dupTrace = restTemplate.getForObject("/api-studio/internal/traces/demo-dup", ApiTraceRecord.class);
        assertThat(dupTrace).isNotNull();
        assertThat(dupTrace.duplicateQueryCount()).isGreaterThanOrEqualTo(1);
        assertThat(dupTrace.sqlQueries().get(0).origin())
                .startsWith("AdminAndReportController.java:")
                .doesNotContain("ApplicationFilterChain");

        ResponseEntity<SqlExplainResult> explainRes = restTemplate.postForEntity(
                "/api-studio/internal/traces/demo-dup/queries/1/explain", null, SqlExplainResult.class
        );
        assertThat(explainRes.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(explainRes.getBody()).isNotNull();
        assertThat(explainRes.getBody().dialect()).isEqualTo("h2");
        assertThat(explainRes.getBody().rawPlan()).isNotBlank();

        // Slow SQL single-sleep verification (< 450ms and slowQueryCount >= 1)
        HttpHeaders slowH = bearerHeaders(jwt);
        slowH.set(StudioTraceFilter.HEADER_TRACE, "demo-slow");
        long slowStartNs = System.nanoTime();
        ResponseEntity<Map<String, Object>> slowRes = restTemplate.exchange(
                "/api/reports/revenue-slow?delayMs=130", HttpMethod.GET, new HttpEntity<>(slowH),
                new ParameterizedTypeReference<>() {}
        );
        double slowElapsedMs = (System.nanoTime() - slowStartNs) / 1_000_000.0;
        assertThat(slowRes.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(slowElapsedMs).isLessThan(450.0);
        ApiTraceRecord slowTrace = restTemplate.getForObject("/api-studio/internal/traces/demo-slow", ApiTraceRecord.class);
        assertThat(slowTrace).isNotNull();
        assertThat(slowTrace.slowQueryCount()).isGreaterThanOrEqualTo(1);
        assertThat(slowTrace.sqlQueries().get(0).parameters()).contains("130");

        // RFC 7807 validation (errors map of lists) & 404 ProblemDetail
        HttpHeaders badOrderH = bearerHeaders(jwt);
        badOrderH.setContentType(MediaType.APPLICATION_JSON);
        ResponseEntity<Map<String, Object>> badOrder = restTemplate.exchange(
                "/api/orders",
                HttpMethod.POST,
                new HttpEntity<>("{\"customerEmail\":\"bad\",\"items\":[]}", badOrderH),
                new ParameterizedTypeReference<>() {}
        );
        assertThat(badOrder.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(badOrder.getBody()).containsKey("errors");
        Object rawErrors = badOrder.getBody().get("errors");
        assertThat(rawErrors).isInstanceOf(Map.class);
        Map<?, ?> errorsMap = (Map<?, ?>) rawErrors;
        assertThat(errorsMap.get("customerEmail")).isInstanceOf(List.class);
        assertThat(errorsMap.get("items")).isInstanceOf(List.class);

        ResponseEntity<Map<String, Object>> missing = restTemplate.exchange(
                "/api/orders/9999", HttpMethod.GET, new HttpEntity<>(userHeaders),
                new ParameterizedTypeReference<>() {}
        );
        assertThat(missing.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);

        // Full idempotent Lab 6 CRUD: POST 2-item batched order -> PATCH PAID -> 409 PENDING -> DELETE 204 -> GET 404
        HttpHeaders createOrderH = bearerHeaders(jwt);
        createOrderH.setContentType(MediaType.APPLICATION_JSON);
        createOrderH.set(StudioTraceFilter.HEADER_TRACE, "demo-crud-create");
        String orderPayload = "{\"customerEmail\":\"alex@springstudio.dev\",\"items\":["
                + "{\"sku\":\"KEY-MECH-75\",\"productName\":\"Nimbus 75\",\"quantity\":1,\"unitPrice\":129.00},"
                + "{\"sku\":\"PAD-WOOL-XL\",\"productName\":\"DeskMat XL\",\"quantity\":2,\"unitPrice\":39.00}"
                + "]}";
        ResponseEntity<OrderDto> createdOrder = restTemplate.exchange(
                "/api/orders", HttpMethod.POST, new HttpEntity<>(orderPayload, createOrderH), OrderDto.class
        );
        assertThat(createdOrder.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(createdOrder.getBody()).isNotNull();
        Long createdId = createdOrder.getBody().id();

        ApiTraceRecord createTrace = restTemplate.getForObject("/api-studio/internal/traces/demo-crud-create", ApiTraceRecord.class);
        assertThat(createTrace).isNotNull();
        assertThat(createTrace.sqlQueries())
                .filteredOn(q -> "INSERT".equals(q.operation()) && "order_items".equals(q.tableName()))
                .extracting(SqlQueryEvent::batchSize)
                .contains(2);

        HttpHeaders patchH = bearerHeaders(jwt);
        patchH.setContentType(MediaType.APPLICATION_JSON);
        ResponseEntity<OrderDto> paid = restTemplate.exchange(
                "/api/orders/" + createdId + "/status",
                HttpMethod.PATCH,
                new HttpEntity<>("{\"status\":\"PAID\"}", patchH),
                OrderDto.class
        );
        assertThat(paid.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(paid.getBody()).isNotNull();
        assertThat(paid.getBody().status()).isEqualTo("PAID");

        ResponseEntity<Map<String, Object>> conflict = restTemplate.exchange(
                "/api/orders/" + createdId + "/status",
                HttpMethod.PATCH,
                new HttpEntity<>("{\"status\":\"PENDING\"}", patchH),
                new ParameterizedTypeReference<>() {}
        );
        assertThat(conflict.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);

        ResponseEntity<Void> deleted = restTemplate.exchange(
                "/api/orders/" + createdId, HttpMethod.DELETE, new HttpEntity<>(userHeaders), Void.class
        );
        assertThat(deleted.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);

        ResponseEntity<Map<String, Object>> afterDelete = restTemplate.exchange(
                "/api/orders/" + createdId, HttpMethod.GET, new HttpEntity<>(userHeaders),
                new ParameterizedTypeReference<>() {}
        );
        assertThat(afterDelete.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }
}
