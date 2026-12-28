package io.github.nhdinhdev03.apistudio.demo.controller;

import io.github.nhdinhdev03.apistudio.demo.entity.Product;
import io.github.nhdinhdev03.apistudio.demo.repository.ProductRepository;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@RestController
@SecurityRequirement(name = "bearerAuth")
public class AdminAndReportController {

    private enum DbDialect {
        H2, POSTGRESQL, MYSQL, OTHER
    }

    private final JdbcTemplate jdbcTemplate;
    private final ProductRepository productRepository;
    private final DbDialect dbDialect;

    public AdminAndReportController(JdbcTemplate jdbcTemplate, ProductRepository productRepository) {
        this.jdbcTemplate = jdbcTemplate;
        this.productRepository = productRepository;
        this.dbDialect = detectDialect(jdbcTemplate.getDataSource());
    }

    private static DbDialect detectDialect(DataSource dataSource) {
        if (dataSource == null) {
            return DbDialect.OTHER;
        }
        try (Connection conn = dataSource.getConnection()) {
            String product = conn.getMetaData().getDatabaseProductName();
            if (product == null) {
                return DbDialect.OTHER;
            }
            String upper = product.toUpperCase(Locale.ROOT);
            if (upper.contains("H2")) {
                return DbDialect.H2;
            }
            if (upper.contains("POSTGRES")) {
                return DbDialect.POSTGRESQL;
            }
            if (upper.contains("MYSQL") || upper.contains("MARIADB")) {
                return DbDialect.MYSQL;
            }
            return DbDialect.OTHER;
        } catch (SQLException e) {
            return DbDialect.OTHER;
        }
    }

    @GetMapping("/api/admin/dashboard")
    @PreAuthorize("hasRole('ADMIN')")
    @Tag(name = "Admin", description = "RBAC-protected admin KPIs (ADMIN role only)")
    @Operation(summary = "Admin KPI dashboard (returns 403 for USER tokens)")
    public Map<String, Object> adminDashboard() {
        Long totalOrders = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM customer_orders", Long.class);
        BigDecimal grossRevenue = jdbcTemplate.queryForObject(
                "SELECT COALESCE(SUM(total_amount), 0) FROM customer_orders WHERE status <> 'CANCELLED'",
                BigDecimal.class
        );
        List<Map<String, Object>> byStatus = jdbcTemplate.queryForList(
                "SELECT status, COUNT(*) AS orders_count, COALESCE(SUM(total_amount), 0) AS revenue FROM customer_orders GROUP BY status ORDER BY status"
        );
        List<Product> lowStock = productRepository.findByStockLessThanOrderByStockAsc(10);

        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("totalOrders", totalOrders);
        resp.put("grossRevenue", grossRevenue);
        resp.put("ordersByStatus", byStatus);
        resp.put("lowStockProducts", lowStock);
        return resp;
    }

    @GetMapping("/api/reports/revenue-slow")
    @Tag(name = "Reports", description = "Slow and duplicate query profiling labs")
    @Operation(summary = "Simulated slow SQL aggregation sleeping once (triggers SLOW badge)")
    public Map<String, Object> slowRevenueReport(
            @RequestParam(defaultValue = "135") int delayMs
    ) {
        int clamped = Math.min(Math.max(delayMs, 20), 600);
        List<Map<String, Object>> rows = switch (dbDialect) {
            case H2 -> jdbcTemplate.queryForList(
                    "SELECT r.status, r.order_count, r.total_revenue, s.simulated_ms "
                            + "FROM (SELECT STUDIO_SLEEP(?) AS simulated_ms LIMIT 1) s "
                            + "CROSS JOIN (SELECT status, COUNT(*) AS order_count, SUM(total_amount) AS total_revenue "
                            + "FROM customer_orders GROUP BY status) r "
                            + "ORDER BY r.total_revenue DESC",
                    clamped
            );
            case POSTGRESQL -> jdbcTemplate.queryForList(
                    "WITH sleep_once AS MATERIALIZED (SELECT pg_sleep(? / 1000.0) AS slept) "
                            + "SELECT o.status, COUNT(*) AS order_count, SUM(o.total_amount) AS total_revenue "
                            + "FROM customer_orders o CROSS JOIN sleep_once "
                            + "GROUP BY o.status ORDER BY total_revenue DESC",
                    clamped
            );
            case MYSQL -> jdbcTemplate.queryForList(
                    "SELECT r.status, r.order_count, r.total_revenue, s.slept AS simulated_ms "
                            + "FROM (SELECT SLEEP(? / 1000.0) AS slept LIMIT 1) s "
                            + "CROSS JOIN (SELECT status, COUNT(*) AS order_count, SUM(total_amount) AS total_revenue "
                            + "FROM customer_orders GROUP BY status) r "
                            + "ORDER BY r.total_revenue DESC",
                    clamped
            );
            case OTHER -> jdbcTemplate.queryForList(
                    "SELECT status, COUNT(*) AS order_count, SUM(total_amount) AS total_revenue "
                            + "FROM customer_orders GROUP BY status ORDER BY total_revenue DESC"
            );
        };
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("report", "revenue-by-status");
        resp.put("dialect", dbDialect.name());
        resp.put("simulatedDbDelayMs", dbDialect == DbDialect.OTHER ? 0 : clamped);
        resp.put("rows", rows);
        return resp;
    }

    @GetMapping("/api/reports/duplicate-queries")
    @Tag(name = "Reports", description = "Slow and duplicate query profiling labs")
    @Operation(summary = "Intentional duplicate exact SELECT demo (triggers DUP badge & supports EXPLAIN)")
    public Map<String, Object> duplicateQueriesReport(
            @RequestParam(defaultValue = "Keyboards") String category
    ) {
        String safeCategory = (category == null || category.isBlank()) ? "Keyboards" : category.trim();
        String sql = "SELECT id, sku, name, category, price, stock FROM products WHERE category = ? ORDER BY price ASC";
        List<Map<String, Object>> firstPass = jdbcTemplate.queryForList(sql, safeCategory);
        List<Map<String, Object>> secondPass = jdbcTemplate.queryForList(sql, safeCategory);

        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("report", "duplicate-exact-query-demo");
        resp.put("category", safeCategory);
        resp.put("firstPassCount", firstPass.size());
        resp.put("secondPassCount", secondPass.size());
        resp.put("products", firstPass);
        resp.put("tip", "Inspect the SQL waterfall for the DUP badge, then click Run EXPLAIN on the SELECT.");
        return resp;
    }
}
