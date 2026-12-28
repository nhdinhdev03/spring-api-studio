package io.github.nhdinhdev03.apistudio.demo.config;

import io.github.nhdinhdev03.apistudio.model.StudioScenario;
import io.github.nhdinhdev03.apistudio.model.StudioScenario.StudioScenarioStep;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;

/**
 * Registers 6 hands-on guided API practice labs displayed in the Studio Labs drawer.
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
                        new StudioScenarioStep("1. Login as USER", "POST", "/api/auth/login",
                                "{\"email\":\"alex@springstudio.dev\",\"password\":\"studio123\"}", false,
                                "200 OK + JWT auto-captured"),
                        new StudioScenarioStep("2. Run N+1 anti-pattern", "GET", "/api/orders/n-plus-one",
                                null, true, "7 SQL · ⚠ N+1 alert on order_items"),
                        new StudioScenarioStep("3. Run Batched IN query", "GET", "/api/orders/batched",
                                null, true, "2 SQL · optimal batched fetch"),
                        new StudioScenarioStep("4. Run JOIN FETCH", "GET", "/api/orders/optimized",
                                null, true, "1 SQL · single join query")
                )
        );
    }

    @Bean
    StudioScenario rbacSecurityLab() {
        return new StudioScenario(
                "rbac-security-lab",
                "RBAC & JWT Revocation Flow",
                "Security",
                "Intermediate",
                "Verify 403 Forbidden as USER, switch to ADMIN for 200 OK, then revoke JWT via logout.",
                List.of(
                        new StudioScenarioStep("1. Login as USER", "POST", "/api/auth/login",
                                "{\"email\":\"alex@springstudio.dev\",\"password\":\"studio123\"}", false,
                                "200 OK · role: [USER]"),
                        new StudioScenarioStep("2. Hit Admin Dashboard", "GET", "/api/admin/dashboard",
                                null, true, "403 Forbidden (ProblemDetail)"),
                        new StudioScenarioStep("3. Switch to ADMIN", "POST", "/api/auth/login",
                                "{\"email\":\"admin@springstudio.dev\",\"password\":\"admin123\"}", false,
                                "200 OK · role: [USER, ADMIN]"),
                        new StudioScenarioStep("4. Hit Admin Dashboard", "GET", "/api/admin/dashboard",
                                null, true, "200 OK · KPI aggregations"),
                        new StudioScenarioStep("5. Logout & revoke JWT", "POST", "/api/auth/logout",
                                "{}", true, "200 OK · jti blacklisted"),
                        new StudioScenarioStep("6. Re-try /api/users/me", "GET", "/api/users/me",
                                null, true, "401 Unauthorized")
                )
        );
    }

    @Bean
    StudioScenario slowQueryLab() {
        return new StudioScenario(
                "slow-query-lab",
                "Slow SQL Detection",
                "SQL Performance",
                "Beginner",
                "Trigger a real >100ms JDBC query and inspect bound parameters & SLOW badge.",
                List.of(
                        new StudioScenarioStep("1. Login first", "POST", "/api/auth/login",
                                "{\"email\":\"alex@springstudio.dev\",\"password\":\"studio123\"}", false,
                                "200 OK + Bearer JWT"),
                        new StudioScenarioStep("2. Slow revenue report", "GET", "/api/reports/revenue-slow?delayMs=135",
                                null, true, "200 OK · ⚠ SLOW badge (>100ms)")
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
                        new StudioScenarioStep("1. Invalid order payload", "POST", "/api/orders",
                                "{\"customerEmail\":\"not-an-email\",\"items\":[{\"sku\":\"\",\"productName\":\"\",\"quantity\":0,\"unitPrice\":-5}]}",
                                true, "400 Bad Request · ProblemDetail"),
                        new StudioScenarioStep("2. Missing order ID", "GET", "/api/orders/9999",
                                null, true, "404 Not Found · ProblemDetail")
                )
        );
    }

    @Bean
    StudioScenario paginationLab() {
        return new StudioScenario(
                "pagination-lab",
                "Pagination, Filter & Sort",
                "Catalog",
                "Beginner",
                "Practice query params against a public catalog endpoint with zero auth required.",
                List.of(
                        new StudioScenarioStep("1. Filter Keyboards <= $150", "GET",
                                "/api/products?category=Keyboards&maxPrice=150&page=0&size=5&sort=price,asc",
                                null, false, "200 OK · PageResponse JSON"),
                        new StudioScenarioStep("2. Search by keyword '4K'", "GET",
                                "/api/products?q=4K&sort=price,desc",
                                null, false, "200 OK · 2 matching items")
                )
        );
    }

    @Bean
    StudioScenario crudLifecycleLab() {
        return new StudioScenario(
                "crud-lifecycle-lab",
                "Order CRUD & Status Machine",
                "Transactions",
                "Intermediate",
                "Inspect INSERT, UPDATE, and DELETE SQL statements across a full order lifecycle.",
                List.of(
                        new StudioScenarioStep("1. Create Order (INSERT)", "POST", "/api/orders",
                                "{\"customerEmail\":\"alex@springstudio.dev\",\"items\":[{\"sku\":\"KEY-MECH-75\",\"productName\":\"Nimbus 75\",\"quantity\":1,\"unitPrice\":129.00}]}",
                                true, "201 Created · INSERT SQL"),
                        new StudioScenarioStep("2. Mark Order #5 PAID", "PATCH", "/api/orders/5/status",
                                "{\"status\":\"PAID\"}", true, "200 OK · UPDATE SQL"),
                        new StudioScenarioStep("3. Invalid rollback attempt", "PATCH", "/api/orders/5/status",
                                "{\"status\":\"PENDING\"}", true, "409 Conflict · rule enforced")
                )
        );
    }
}
