package io.github.nhdinhdev03.apistudio.demo.controller;

import io.github.nhdinhdev03.apistudio.demo.entity.CustomerOrder;
import io.github.nhdinhdev03.apistudio.demo.entity.OrderItem;
import io.github.nhdinhdev03.apistudio.demo.repository.CustomerOrderRepository;
import io.github.nhdinhdev03.apistudio.demo.repository.OrderItemRepository;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/orders")
@Tag(name = "Orders", description = "N+1 vs Batched vs JOIN FETCH & full CRUD lifecycle")
@SecurityRequirement(name = "bearerAuth")
public class OrderController {

    private static final Map<String, Set<String>> ALLOWED_TRANSITIONS = Map.of(
            "PENDING", Set.of("PAID", "CANCELLED"),
            "PAID", Set.of("SHIPPED", "CANCELLED"),
            "SHIPPED", Set.of("DELIVERED"),
            "DELIVERED", Set.of(),
            "CANCELLED", Set.of()
    );

    private final CustomerOrderRepository orderRepository;
    private final OrderItemRepository orderItemRepository;

    public OrderController(CustomerOrderRepository orderRepository, OrderItemRepository orderItemRepository) {
        this.orderRepository = orderRepository;
        this.orderItemRepository = orderItemRepository;
    }

    public record OrderItemDto(String sku, String productName, int quantity, BigDecimal unitPrice) {
    }

    public record OrderDto(
            Long id,
            String orderNumber,
            String customerEmail,
            String status,
            BigDecimal totalAmount,
            Instant createdAt,
            List<OrderItemDto> items
    ) {
    }

    public record CreateOrderItemRequest(
            @Schema(example = "KEY-MECH-75") @NotBlank String sku,
            @Schema(example = "Nimbus 75 Mechanical Keyboard") @NotBlank String productName,
            @Schema(example = "2") @Min(1) int quantity,
            @Schema(example = "129.00") @NotNull @DecimalMin("0.01") BigDecimal unitPrice
    ) {
    }

    public record CreateOrderRequest(
            @Schema(example = "alex@springstudio.dev") @Email @NotBlank String customerEmail,
            @NotEmpty List<@Valid CreateOrderItemRequest> items
    ) {
    }

    public record UpdateOrderStatusRequest(
            @Schema(example = "PAID") @NotBlank String status
    ) {
    }

    @GetMapping("/n-plus-one")
    @Transactional(readOnly = true)
    @Operation(summary = "List orders — Lazy N+1 anti-pattern (7 SQL queries)")
    public List<OrderDto> listOrdersNPlusOne() {
        List<CustomerOrder> orders = orderRepository.findAll();
        return orders.stream().map(this::toDto).toList();
    }

    @GetMapping("/batched")
    @Transactional(readOnly = true)
    @Operation(summary = "List orders — Batched IN clause (2 SQL queries)")
    public List<OrderDto> listOrdersBatched() {
        List<CustomerOrder> orders = orderRepository.findAll();
        if (orders.isEmpty()) {
            return List.of();
        }
        List<Long> orderIds = orders.stream().map(CustomerOrder::getId).toList();
        Map<Long, List<OrderItemDto>> itemsByOrder = orderItemRepository.findByOrderIdIn(orderIds).stream()
                .collect(Collectors.groupingBy(
                        i -> i.getOrder().getId(),
                        Collectors.mapping(
                                i -> new OrderItemDto(i.getSku(), i.getProductName(), i.getQuantity(), i.getUnitPrice()),
                                Collectors.toList()
                        )
                ));
        return orders.stream()
                .map(o -> new OrderDto(
                        o.getId(),
                        o.getOrderNumber(),
                        o.getCustomerEmail(),
                        o.getStatus(),
                        o.getTotalAmount(),
                        o.getCreatedAt(),
                        itemsByOrder.getOrDefault(o.getId(), List.of())
                ))
                .toList();
    }

    @GetMapping("/optimized")
    @Transactional(readOnly = true)
    @Operation(summary = "List orders — Optimized JOIN FETCH (1 SQL query)")
    public List<OrderDto> listOrdersOptimized() {
        List<CustomerOrder> orders = orderRepository.findAllWithItems();
        return orders.stream().map(this::toDto).toList();
    }

    @GetMapping("/{id}")
    @Transactional(readOnly = true)
    @Operation(summary = "Fetch order by ID (returns RFC 7807 404 if missing)")
    public OrderDto getOrder(@PathVariable Long id) {
        CustomerOrder order = orderRepository.findByIdWithItems(id)
                .orElseThrow(() -> new NoSuchElementException("Order #" + id + " was not found."));
        return toDto(order);
    }

    @PostMapping
    @Transactional
    @Operation(summary = "Create order with Bean Validation (400 ProblemDetail on error)")
    public ResponseEntity<OrderDto> createOrder(@Valid @RequestBody CreateOrderRequest request) {
        BigDecimal total = request.items().stream()
                .map(i -> i.unitPrice().multiply(BigDecimal.valueOf(i.quantity())))
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        String orderNumber = "ORD-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(java.util.Locale.ROOT);
        CustomerOrder order = new CustomerOrder(orderNumber, request.customerEmail(), "PENDING", total, Instant.now());
        for (CreateOrderItemRequest itemReq : request.items()) {
            order.addItem(new OrderItem(itemReq.sku(), itemReq.productName(), itemReq.quantity(), itemReq.unitPrice()));
        }
        CustomerOrder saved = orderRepository.save(order);
        return ResponseEntity.status(HttpStatus.CREATED).body(toDto(saved));
    }

    @PatchMapping("/{id}/status")
    @Transactional
    @Operation(summary = "Transition order status (PENDING→PAID→SHIPPED→DELIVERED)")
    public OrderDto updateStatus(
            @PathVariable Long id,
            @Valid @RequestBody UpdateOrderStatusRequest request
    ) {
        CustomerOrder order = orderRepository.findByIdWithItems(id)
                .orElseThrow(() -> new NoSuchElementException("Order #" + id + " was not found."));
        String target = request.status().trim().toUpperCase(Locale.ROOT);
        Set<String> allowed = ALLOWED_TRANSITIONS.getOrDefault(order.getStatus(), Set.of());
        if (!allowed.contains(target)) {
            throw new IllegalStateException(
                    "Invalid status transition from '" + order.getStatus() + "' to '" + target
                            + "'. Allowed: " + (allowed.isEmpty() ? "none (terminal state)" : allowed)
            );
        }
        order.setStatus(target);
        CustomerOrder saved = orderRepository.save(order);
        return toDto(saved);
    }

    @DeleteMapping("/{id}")
    @Transactional
    @Operation(summary = "Delete an order by ID (returns 204 No Content)")
    public ResponseEntity<Void> deleteOrder(@PathVariable Long id) {
        CustomerOrder order = orderRepository.findById(id)
                .orElseThrow(() -> new NoSuchElementException("Order #" + id + " was not found."));
        orderRepository.delete(order);
        return ResponseEntity.noContent().build();
    }

    private OrderDto toDto(CustomerOrder order) {
        List<OrderItemDto> itemDtos = order.getItems().stream()
                .map(i -> new OrderItemDto(i.getSku(), i.getProductName(), i.getQuantity(), i.getUnitPrice()))
                .toList();
        return new OrderDto(
                order.getId(),
                order.getOrderNumber(),
                order.getCustomerEmail(),
                order.getStatus(),
                order.getTotalAmount(),
                order.getCreatedAt(),
                itemDtos
        );
    }
}
