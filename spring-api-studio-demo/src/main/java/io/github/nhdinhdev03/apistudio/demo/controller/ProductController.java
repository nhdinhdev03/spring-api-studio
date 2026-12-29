package io.github.nhdinhdev03.apistudio.demo.controller;

import io.github.nhdinhdev03.apistudio.demo.entity.Product;
import io.github.nhdinhdev03.apistudio.demo.repository.ProductRepository;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;
import java.util.NoSuchElementException;

@RestController
@RequestMapping("/api/products")
@Tag(name = "Products", description = "Catalog pagination, filtering, sorting & ADMIN creation")
public class ProductController {

    private final ProductRepository productRepository;

    public ProductController(ProductRepository productRepository) {
        this.productRepository = productRepository;
    }

    public record PageResponse<T>(
            List<T> content,
            int page,
            int size,
            long totalElements,
            int totalPages,
            String sort
    ) {
    }

    public record CreateProductRequest(
            @Schema(example = "KEY-PRO-98") @NotBlank String sku,
            @Schema(example = "Aurora 98 Tactile Keyboard") @NotBlank String name,
            @Schema(example = "Keyboards") @NotBlank String category,
            @Schema(example = "189.00") @NotNull @DecimalMin("1.00") BigDecimal price,
            @Schema(example = "18") @Min(0) int stock
    ) {
    }

    @GetMapping
    @Operation(summary = "Search products with pagination, filter & sort")
    public PageResponse<Product> listProducts(
            @RequestParam(required = false) String category,
            @RequestParam(required = false) BigDecimal maxPrice,
            @RequestParam(required = false) String q,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "5") int size,
            @RequestParam(defaultValue = "price,asc") String sort
    ) {
        String cat = blankToNull(category);
        String query = blankToNull(q);
        String[] parts = sort.split(",");
        String sortField = switch (parts[0].trim()) {
            case "price", "name", "stock", "id" -> parts[0].trim();
            default -> "id";
        };
        Sort.Direction dir = (parts.length > 1 && "desc".equalsIgnoreCase(parts[1].trim()))
                ? Sort.Direction.DESC
                : Sort.Direction.ASC;
        int safePage = Math.max(0, page);
        int safeSize = Math.min(Math.max(1, size), 50);

        Page<Product> result = productRepository.search(
                cat, maxPrice, query, PageRequest.of(safePage, safeSize, Sort.by(dir, sortField))
        );
        return new PageResponse<>(
                result.getContent(),
                result.getNumber(),
                result.getSize(),
                result.getTotalElements(),
                result.getTotalPages(),
                sortField + "," + dir.name().toLowerCase(java.util.Locale.ROOT)
        );
    }

    @GetMapping("/{id}")
    @Operation(summary = "Fetch single product by ID")
    public Product getProduct(@PathVariable Long id) {
        return productRepository.findById(id)
                .orElseThrow(() -> new NoSuchElementException("Product #" + id + " was not found."));
    }

    @PostMapping
    @PreAuthorize("hasRole('ADMIN')")
    @SecurityRequirement(name = "bearerAuth")
    @Operation(summary = "Create product (ADMIN role required — 403 for USER)")
    public ResponseEntity<Product> createProduct(@Valid @RequestBody CreateProductRequest request) {
        if (productRepository.existsBySkuIgnoreCase(request.sku().trim())) {
            throw new IllegalStateException("Product SKU '" + request.sku() + "' already exists.");
        }
        Product saved = productRepository.save(new Product(
                request.sku().trim().toUpperCase(Locale.ROOT),
                request.name().trim(),
                request.category().trim(),
                request.price(),
                request.stock()
        ));
        return ResponseEntity.status(HttpStatus.CREATED).body(saved);
    }

    private String blankToNull(String s) {
        return (s == null || s.isBlank()) ? null : s.trim();
    }
}
