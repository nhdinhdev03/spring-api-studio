package io.github.nhdinhdev03.apistudio.demo.controller;

import io.github.nhdinhdev03.apistudio.demo.entity.CustomerOrder;
import io.github.nhdinhdev03.apistudio.demo.entity.OrderItem;
import io.github.nhdinhdev03.apistudio.demo.repository.CustomerOrderRepository;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/orders")
@Tag(name = "Orders", description = "Compare N+1 lazy loading vs optimized JOIN FETCH")
@SecurityRequirement(name = "bearerAuth")
public class OrderController {

    private final CustomerOrderRepository orderRepository;

    public OrderController(CustomerOrderRepository orderRepository) {
        this.orderRepository = orderRepository;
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
            @Schema(example = "1") @Min(1) int quantity,
            @Schema(example = "129.00") BigDecimal unitPrice
    ) {
    }

    public record CreateOrderRequest(
            @Schema(example = "alex@springstudio.dev") @Email @NotBlank String customerEmail,
            @NotEmpty List<@Valid CreateOrderItemRequest> items
    ) {
    }

    @GetMapping("/n-plus-one")
    @Transactional(readOnly = true)
    @Operation(summary = "List orders (triggers N+1 lazy loading — 7 SQL queries)")
    public List<OrderDto> listOrdersNPlusOne() {
        List<CustomerOrder> orders = orderRepository.findAll();
        return orders.stream().map(this::toDto).toList();
    }

    @GetMapping("/optimized")
    @Transactional(readOnly = true)
    @Operation(summary = "List orders (optimized JOIN FETCH — 1 SQL query)")
    public List<OrderDto> listOrdersOptimized() {
        List<CustomerOrder> orders = orderRepository.findAllWithItems();
        return orders.stream().map(this::toDto).toList();
    }

    @GetMapping("/{id}")
    @Transactional(readOnly = true)
    @Operation(summary = "Fetch a single order by ID with items")
    public ResponseEntity<OrderDto> getOrder(@PathVariable Long id) {
        return orderRepository.findByIdWithItems(id)
                .map(o -> ResponseEntity.ok(toDto(o)))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @PostMapping
    @Transactional
    @Operation(summary = "Create a new customer order")
    public ResponseEntity<OrderDto> createOrder(@Valid @RequestBody CreateOrderRequest request) {
        BigDecimal total = request.items().stream()
                .map(i -> {
                    BigDecimal price = i.unitPrice() == null ? BigDecimal.TEN : i.unitPrice();
                    return price.multiply(BigDecimal.valueOf(i.quantity()));
                })
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        String orderNumber = "ORD-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        CustomerOrder order = new CustomerOrder(orderNumber, request.customerEmail(), "PENDING", total, Instant.now());
        for (CreateOrderItemRequest itemReq : request.items()) {
            BigDecimal price = itemReq.unitPrice() == null ? BigDecimal.TEN : itemReq.unitPrice();
            order.addItem(new OrderItem(itemReq.sku(), itemReq.productName(), itemReq.quantity(), price));
        }
        CustomerOrder saved = orderRepository.save(order);
        return ResponseEntity.status(HttpStatus.CREATED).body(toDto(saved));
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
