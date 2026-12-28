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

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@SecurityRequirement(name = "bearerAuth")
public class AdminAndReportController {

    private final JdbcTemplate jdbcTemplate;
    private final ProductRepository productRepository;

    public AdminAndReportController(JdbcTemplate jdbcTemplate, ProductRepository productRepository) {
        this.jdbcTemplate = jdbcTemplate;
        this.productRepository = productRepository;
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
    @Tag(name = "Reports", description = "Slow query profiling lab")
    @Operation(summary = "Simulated slow SQL aggregation (triggers SLOW badge)")
    public Map<String, Object> slowRevenueReport(
            @RequestParam(defaultValue = "135") int delayMs
    ) {
        int clamped = Math.min(Math.max(delayMs, 20), 600);
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT status, COUNT(*) AS order_count, SUM(total_amount) AS total_revenue, STUDIO_SLEEP(?) AS simulated_ms "
                        + "FROM customer_orders GROUP BY status ORDER BY total_revenue DESC",
                clamped
        );
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("report", "revenue-by-status");
        resp.put("simulatedDbDelayMs", clamped);
        resp.put("rows", rows);
        return resp;
    }
}
