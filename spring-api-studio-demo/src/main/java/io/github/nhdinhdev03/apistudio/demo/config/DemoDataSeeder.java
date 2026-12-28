package io.github.nhdinhdev03.apistudio.demo.config;

import io.github.nhdinhdev03.apistudio.demo.entity.CustomerOrder;
import io.github.nhdinhdev03.apistudio.demo.entity.OrderItem;
import io.github.nhdinhdev03.apistudio.demo.entity.Product;
import io.github.nhdinhdev03.apistudio.demo.repository.CustomerOrderRepository;
import io.github.nhdinhdev03.apistudio.demo.repository.ProductRepository;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;

@Configuration
public class DemoDataSeeder {

    /**
     * H2 SQL alias invoked by GET /api/reports/revenue-slow so the real JDBC proxy
     * measures genuine slow query execution time inside PreparedStatement.executeQuery().
     */
    public static int studioSleep(int millis) {
        try {
            Thread.sleep(Math.min(Math.max(millis, 0), 1000));
            return millis;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return 0;
        }
    }

    private static boolean isH2(JdbcTemplate jdbcTemplate) {
        DataSource dataSource = jdbcTemplate.getDataSource();
        if (dataSource == null) {
            return false;
        }
        try (Connection conn = dataSource.getConnection()) {
            String product = conn.getMetaData().getDatabaseProductName();
            return product != null && product.toUpperCase(Locale.ROOT).contains("H2");
        } catch (SQLException e) {
            return false;
        }
    }

    @Bean
    CommandLineRunner seedDemoData(
            ProductRepository productRepo,
            CustomerOrderRepository orderRepo,
            JdbcTemplate jdbcTemplate
    ) {
        return args -> {
            if (isH2(jdbcTemplate)) {
                jdbcTemplate.execute(
                        "CREATE ALIAS IF NOT EXISTS STUDIO_SLEEP FOR '"
                                + DemoDataSeeder.class.getName() + ".studioSleep'"
                );
            }

            if (productRepo.count() == 0) {
                productRepo.saveAll(List.of(
                        new Product("KEY-MECH-75", "Nimbus 75 Mechanical Keyboard", "Keyboards", new BigDecimal("129.00"), 34),
                        new Product("KEY-CAP-PBT", "Emerald Wave PBT Keycaps", "Keyboards", new BigDecimal("49.00"), 60),
                        new Product("KEY-LOW-65", "Drift 65 Low-Profile Board", "Keyboards", new BigDecimal("149.00"), 6),
                        new Product("MOU-ERGO-PRO", "ArcLift Wireless Mouse", "Peripherals", new BigDecimal("79.50"), 42),
                        new Product("MON-4K-27", "StudioView 27 4K Monitor", "Monitors", new BigDecimal("449.00"), 5),
                        new Product("HUB-USB4-11", "DockCore USB4 11-Port Hub", "Accessories", new BigDecimal("119.00"), 28),
                        new Product("AUD-ANC-02", "Pulse Quiet ANC Headset", "Audio", new BigDecimal("199.00"), 8),
                        new Product("MIC-USB-CARD", "VoiceClear Cardioid Mic", "Audio", new BigDecimal("89.00"), 30),
                        new Product("PAD-WOOL-XL", "DeskMat Merino Felt XL", "Accessories", new BigDecimal("39.00"), 75),
                        new Product("CAM-4K-PRO", "LensPro 4K Desk Webcam", "Peripherals", new BigDecimal("169.00"), 4)
                ));
            }

            if (orderRepo.count() == 0) {
                Instant base = Instant.now().minus(6, ChronoUnit.DAYS);
                List<CustomerOrder> orders = List.of(
                        orderWithItems("ORD-2026-1001", "alex@springstudio.dev", "PAID", base, List.of(
                                new OrderItem("KEY-MECH-75", "Nimbus 75 Mechanical Keyboard", 1, new BigDecimal("129.00")),
                                new OrderItem("KEY-CAP-PBT", "Emerald Wave PBT Keycaps", 1, new BigDecimal("49.00")),
                                new OrderItem("PAD-WOOL-XL", "DeskMat Merino Felt XL", 1, new BigDecimal("39.00"))
                        )),
                        orderWithItems("ORD-2026-1002", "maya@acme.dev", "SHIPPED", base.plus(1, ChronoUnit.DAYS), List.of(
                                new OrderItem("MON-4K-27", "StudioView 27 4K Monitor", 1, new BigDecimal("449.00")),
                                new OrderItem("HUB-USB4-11", "DockCore USB4 11-Port Hub", 1, new BigDecimal("119.00")),
                                new OrderItem("MOU-ERGO-PRO", "ArcLift Wireless Mouse", 1, new BigDecimal("79.50"))
                        )),
                        orderWithItems("ORD-2026-1003", "daniel@cloudops.io", "DELIVERED", base.plus(2, ChronoUnit.DAYS), List.of(
                                new OrderItem("AUD-ANC-02", "Pulse Quiet ANC Headset", 1, new BigDecimal("199.00")),
                                new OrderItem("MIC-USB-CARD", "VoiceClear Cardioid Mic", 1, new BigDecimal("89.00")),
                                new OrderItem("PAD-WOOL-XL", "DeskMat Merino Felt XL", 2, new BigDecimal("39.00"))
                        )),
                        orderWithItems("ORD-2026-1004", "linh@devworks.vn", "PAID", base.plus(3, ChronoUnit.DAYS), List.of(
                                new OrderItem("KEY-MECH-75", "Nimbus 75 Mechanical Keyboard", 2, new BigDecimal("129.00")),
                                new OrderItem("MOU-ERGO-PRO", "ArcLift Wireless Mouse", 1, new BigDecimal("79.50")),
                                new OrderItem("KEY-CAP-PBT", "Emerald Wave PBT Keycaps", 1, new BigDecimal("49.00"))
                        )),
                        orderWithItems("ORD-2026-1005", "sam@javastack.org", "PENDING", base.plus(4, ChronoUnit.DAYS), List.of(
                                new OrderItem("HUB-USB4-11", "DockCore USB4 11-Port Hub", 1, new BigDecimal("119.00")),
                                new OrderItem("MON-4K-27", "StudioView 27 4K Monitor", 1, new BigDecimal("449.00")),
                                new OrderItem("AUD-ANC-02", "Pulse Quiet ANC Headset", 1, new BigDecimal("199.00"))
                        )),
                        orderWithItems("ORD-2026-1006", "claire@springcraft.dev", "SHIPPED", base.plus(5, ChronoUnit.DAYS), List.of(
                                new OrderItem("MIC-USB-CARD", "VoiceClear Cardioid Mic", 1, new BigDecimal("89.00")),
                                new OrderItem("PAD-WOOL-XL", "DeskMat Merino Felt XL", 1, new BigDecimal("39.00")),
                                new OrderItem("MOU-ERGO-PRO", "ArcLift Wireless Mouse", 1, new BigDecimal("79.50"))
                        ))
                );
                orderRepo.saveAll(orders);
            }
        };
    }

    private CustomerOrder orderWithItems(
            String orderNumber,
            String email,
            String status,
            Instant createdAt,
            List<OrderItem> items
    ) {
        BigDecimal total = items.stream()
                .map(i -> i.getUnitPrice().multiply(BigDecimal.valueOf(i.getQuantity())))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        CustomerOrder order = new CustomerOrder(orderNumber, email, status, total, createdAt);
        for (OrderItem item : items) {
            order.addItem(item);
        }
        return order;
    }
}
