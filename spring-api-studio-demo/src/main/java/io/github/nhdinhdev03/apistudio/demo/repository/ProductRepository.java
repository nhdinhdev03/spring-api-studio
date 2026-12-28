package io.github.nhdinhdev03.apistudio.demo.repository;

import io.github.nhdinhdev03.apistudio.demo.entity.Product;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.util.List;

public interface ProductRepository extends JpaRepository<Product, Long> {

    @Query("""
            SELECT p FROM Product p
            WHERE (:category IS NULL OR LOWER(p.category) = LOWER(:category))
              AND (:maxPrice IS NULL OR p.price <= :maxPrice)
            ORDER BY p.id
            """)
    List<Product> search(@Param("category") String category, @Param("maxPrice") BigDecimal maxPrice);
}
