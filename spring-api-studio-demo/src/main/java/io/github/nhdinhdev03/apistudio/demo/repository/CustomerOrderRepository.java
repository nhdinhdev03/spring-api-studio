package io.github.nhdinhdev03.apistudio.demo.repository;

import io.github.nhdinhdev03.apistudio.demo.entity.CustomerOrder;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface CustomerOrderRepository extends JpaRepository<CustomerOrder, Long> {

    @Query("SELECT DISTINCT o FROM CustomerOrder o LEFT JOIN FETCH o.items ORDER BY o.id")
    List<CustomerOrder> findAllWithItems();

    @Query("SELECT o FROM CustomerOrder o LEFT JOIN FETCH o.items WHERE o.id = :id")
    Optional<CustomerOrder> findByIdWithItems(@Param("id") Long id);
}
