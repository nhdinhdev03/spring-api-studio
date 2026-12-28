package io.github.nhdinhdev03.apistudio.demo.config;

import io.github.nhdinhdev03.apistudio.model.StudioScenario;
import io.github.nhdinhdev03.apistudio.model.StudioScenario.StepAssertions;
import io.github.nhdinhdev03.apistudio.model.StudioScenario.StudioScenarioStep;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;
import java.util.Map;

/**
 * Registers 7 hands-on guided API practice labs displayed in the Studio Labs drawer.
 */
@Configuration
public class StudioScenariosConfig {

    @Bean
    StudioScenario nPlusOneLab() {
        return new StudioScenario(
                "n-plus-one-lab",
                "N+1 vs Batched vs JOIN FETCH",
                "SQL Performance",
                "Core Lab",
                "Execute all three order endpoints and compare 7 SQL → 2 SQL → 1 SQL side-by-side.",
                List.of(
                        new StudioScenarioStep(
                                "1. Login as USER",
                                "POST",
                                "/api/auth/login",
                                "{\"email\":\"alex@springstudio.dev\",\"password\":\"studio123\"}",
                                false,
                                "200 OK + JWT auto-captured",
                                new StepAssertions(200, null, null, null, null, null, null),
                                Map.of()
                        ),
                        new StudioScenarioStep(
                                "2. Run N+1 anti-pattern",
                                "GET",
                                "/api/orders/n-plus-one",
                                null,
                                true,
                                "200 OK · 7 SQL · N+1 alert on order_items",
                                new StepAssertions(200, null, true, null, null, null, null),
                                Map.of()
                        ),
                        new StudioScenarioStep(
                                "3. Run Batched IN query",
                                "GET",
                                "/api/orders/batched",
                                null,
                                true,
                                "200 OK · ≤2 SQL · optimal batched fetch",
                                new StepAssertions(200, 2, false, null, null, null, null),
                                Map.of()
                        ),
                        new StudioScenarioStep(
                                "4. Run JOIN FETCH",
                                "GET",
                                "/api/orders/optimized",
                                null,
                                true,
                                "200 OK · 1 SQL · single join query",
                                new StepAssertions(200, 1, false, null, null, null, null),
                                Map.of()
                        )
                )
        );
    }

    @Bean
    StudioScenario rbacJwtLab() {
        return new StudioScenario(
                "rbac-jwt-lab",
                "RBAC, Refresh Rotation & Revocation",
                "Security",
                "Intermediate",
                "Verify 403 Forbidden as USER, switch to ADMIN for 200 OK, rotate tokens via refresh, then revoke via logout.",
                List.of(
                        new StudioScenarioStep(
                                "1. Login as USER",
                                "POST",
                                "/api/auth/login",
                                "{\"email\":\"alex@springstudio.dev\",\"password\":\"studio123\"}",
                                false,
                                "200 OK · role: [USER]",
                                new StepAssertions(200, null, null, null, null, null, null),
                                Map.of()
                        ),
                        new StudioScenarioStep(
                                "2. Hit Admin Dashboard (USER)",
                                "GET",
                                "/api/admin/dashboard",
                                null,
                                true,
                                "403 Forbidden (ProblemDetail)",
                                new StepAssertions(403, null, null, null, null, null, null),
                                Map.of()
                        ),
                        new StudioScenarioStep(
                                "3. Switch to ADMIN",
                                "POST",
                                "/api/auth/login",
                                "{\"email\":\"admin@springstudio.dev\",\"password\":\"admin123\"}",
                                false,
                                "200 OK · role: [USER, ADMIN]",
                                new StepAssertions(200, null, null, null, null, null, null),
                                Map.of()
                        ),
                        new StudioScenarioStep(
                                "4. Hit Admin Dashboard (ADMIN)",
                                "GET",
                                "/api/admin/dashboard",
                                null,
                                true,
                                "200 OK · ≤6 SQL KPI aggregations",
                                new StepAssertions(200, 6, null, null, null, null, null),
                                Map.of()
                        ),
                        new StudioScenarioStep(
                                "5. Refresh token rotation",
                                "POST",
                                "/api/auth/refresh",
                                "{\"refreshToken\":\"{{refreshToken}}\"}",
                                false,
                                "200 OK · rotated accessToken & refreshToken",
                                new StepAssertions(200, null, null, null, null, null, null),
                                Map.of()
                        ),
                        new StudioScenarioStep(
                                "6. Logout & revoke JWT + refresh",
                                "POST",
                                "/api/auth/logout",
                                "{\"refreshToken\":\"{{refreshToken}}\"}",
                                true,
                                "200 OK · jti blacklisted & refresh revoked",
                                new StepAssertions(200, null, null, null, null, null, null),
                                Map.of()
                        ),
                        new StudioScenarioStep(
                                "7. Re-try /api/users/me",
                                "GET",
                                "/api/users/me",
                                null,
                                true,
                                "401 Unauthorized (revoked token)",
                                new StepAssertions(401, null, null, null, null, null, null),
                                Map.of()
                        )
                )
        );
    }

    @Bean
    StudioScenario slowSqlLab() {
        return new StudioScenario(
                "slow-sql-lab",
                "Slow SQL Detection",
                "SQL Performance",
                "Beginner",
                "Trigger a real >100ms JDBC query (sleeping once) and inspect bound parameters & SLOW badge.",
                List.of(
                        new StudioScenarioStep(
                                "1. Login first",
                                "POST",
                                "/api/auth/login",
                                "{\"email\":\"alex@springstudio.dev\",\"password\":\"studio123\"}",
                                false,
                                "200 OK + Bearer JWT",
                                new StepAssertions(200, null, null, null, null, null, null),
                                Map.of()
                        ),
                        new StudioScenarioStep(
                                "2. Slow revenue report",
                                "GET",
                                "/api/reports/revenue-slow?delayMs=135",
                                null,
                                true,
                                "200 OK · SLOW badge (>100ms, single sleep)",
                                new StepAssertions(200, null, null, true, null, 600L, null),
                                Map.of()
                        )
                )
        );
    }

    @Bean
    StudioScenario validationErrorLab() {
        return new StudioScenario(
                "validation-errors-lab",
                "Validation & RFC 7807 Errors",
                "API Contracts",
                "Beginner",
                "Test Bean Validation field errors (400) and resource missing handling (404).",
                List.of(
                        new StudioScenarioStep(
                                "1. Login first",
                                "POST",
                                "/api/auth/login",
                                "{\"email\":\"alex@springstudio.dev\",\"password\":\"studio123\"}",
                                false,
                                "200 OK + Bearer JWT",
                                new StepAssertions(200, null, null, null, null, null, null),
                                Map.of()
                        ),
                        new StudioScenarioStep(
                                "2. Invalid order payload",
                                "POST",
                                "/api/orders",
                                "{\"customerEmail\":\"not-an-email\",\"items\":[{\"sku\":\"\",\"productName\":\"\",\"quantity\":0,\"unitPrice\":-5}]}",
                                true,
                                "400 Bad Request · ProblemDetail with errors",
                                new StepAssertions(400, null, null, null, null, null, "errors"),
                                Map.of()
                        ),
                        new StudioScenarioStep(
                                "3. Missing order ID",
                                "GET",
                                "/api/orders/9999",
                                null,
                                true,
                                "404 Not Found · ProblemDetail",
                                new StepAssertions(404, null, null, null, null, null, null),
                                Map.of()
                        )
                )
        );
    }

    @Bean
    StudioScenario paginationFilterLab() {
        return new StudioScenario(
                "pagination-filter-lab",
                "Pagination, Filter & Sort",
                "Catalog",
                "Beginner",
                "Practice Criteria Specification filtering against a public catalog endpoint with zero auth required.",
                List.of(
                        new StudioScenarioStep(
                                "1. Filter Keyboards <= $150",
                                "GET",
                                "/api/products?category=Keyboards&maxPrice=150&page=0&size=5&sort=price,asc",
                                null,
                                false,
                                "200 OK · ≤3 SQL · PageResponse JSON",
                                new StepAssertions(200, 3, null, null, null, null, null),
                                Map.of()
                        ),
                        new StudioScenarioStep(
                                "2. Search by keyword '4K'",
                                "GET",
                                "/api/products?q=4K&sort=price,desc",
                                null,
                                false,
                                "200 OK · ≤3 SQL · 2 matching items",
                                new StepAssertions(200, 3, null, null, null, null, null),
                                Map.of()
                        )
                )
        );
    }

    @Bean
    StudioScenario crudLifecycleLab() {
        return new StudioScenario(
                "crud-lifecycle-lab",
                "Order CRUD, Batch Inserts & Status Machine",
                "Transactions",
                "Intermediate",
                "Inspect batched INSERT, UPDATE, conflict validation, and DELETE SQL across a self-cleaning order lifecycle.",
                List.of(
                        new StudioScenarioStep(
                                "1. Login first",
                                "POST",
                                "/api/auth/login",
                                "{\"email\":\"alex@springstudio.dev\",\"password\":\"studio123\"}",
                                false,
                                "200 OK + Bearer JWT",
                                new StepAssertions(200, null, null, null, null, null, null),
                                Map.of()
                        ),
                        new StudioScenarioStep(
                                "2. Create multi-item order (BATCH INSERT)",
                                "POST",
                                "/api/orders",
                                "{\"customerEmail\":\"alex@springstudio.dev\",\"items\":[{\"sku\":\"KEY-MECH-75\",\"productName\":\"Nimbus 75 Mechanical Keyboard\",\"quantity\":1,\"unitPrice\":129.00},{\"sku\":\"PAD-WOOL-XL\",\"productName\":\"DeskMat Merino Felt XL\",\"quantity\":2,\"unitPrice\":39.00}]}",
                                true,
                                "201 Created · batched INSERT SQL",
                                new StepAssertions(201, null, null, null, null, null, null),
                                Map.of("createdOrderId", "$.id")
                        ),
                        new StudioScenarioStep(
                                "3. Mark created order PAID",
                                "PATCH",
                                "/api/orders/{{createdOrderId}}/status",
                                "{\"status\":\"PAID\"}",
                                true,
                                "200 OK · UPDATE SQL",
                                new StepAssertions(200, null, null, null, null, null, null),
                                Map.of()
                        ),
                        new StudioScenarioStep(
                                "4. Invalid rollback attempt",
                                "PATCH",
                                "/api/orders/{{createdOrderId}}/status",
                                "{\"status\":\"PENDING\"}",
                                true,
                                "409 Conflict · state machine enforced",
                                new StepAssertions(409, null, null, null, null, null, null),
                                Map.of()
                        ),
                        new StudioScenarioStep(
                                "5. Delete created order",
                                "DELETE",
                                "/api/orders/{{createdOrderId}}",
                                null,
                                true,
                                "204 No Content · DELETE SQL cleanup",
                                new StepAssertions(204, null, null, null, null, null, null),
                                Map.of()
                        )
                )
        );
    }

    @Bean
    StudioScenario duplicateExplainLab() {
        return new StudioScenario(
                "duplicate-explain-lab",
                "Duplicate Exact Query & EXPLAIN Plan",
                "SQL Performance",
                "Intermediate",
                "Trigger identical repeated SELECTs to see DUP detection, then inspect the query execution plan with 1-click EXPLAIN.",
                List.of(
                        new StudioScenarioStep(
                                "1. Login first",
                                "POST",
                                "/api/auth/login",
                                "{\"email\":\"alex@springstudio.dev\",\"password\":\"studio123\"}",
                                false,
                                "200 OK + Bearer JWT",
                                new StepAssertions(200, null, null, null, null, null, null),
                                Map.of()
                        ),
                        new StudioScenarioStep(
                                "2. Duplicate query & EXPLAIN demo",
                                "GET",
                                "/api/reports/duplicate-queries",
                                null,
                                true,
                                "200 OK · DUP badge · click Run EXPLAIN",
                                new StepAssertions(200, null, null, null, true, null, null),
                                Map.of()
                        )
                )
        );
    }
}
