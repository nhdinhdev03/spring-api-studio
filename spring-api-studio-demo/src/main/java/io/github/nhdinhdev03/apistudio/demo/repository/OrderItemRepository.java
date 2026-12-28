package io.github.nhdinhdev03.apistudio.demo.repository;

import io.github.nhdinhdev03.apistudio.demo.entity.OrderItem;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

public interface OrderItemRepository extends JpaRepository<OrderItem, Long> {

    @Query("SELECT i FROM OrderItem i WHERE i.order.id IN :orderIds ORDER BY i.order.id, i.id")
    List<OrderItem> findByOrderIdIn(@Param("orderIds") Collection<Long> orderIds);
}
