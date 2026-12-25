package io.github.inbox.notification.mail;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

public interface CancelledOrderRepository extends JpaRepository<CancelledOrderEntity, Long> {

    @Transactional
    @Modifying
    @Query(value = """
            INSERT INTO cancelled_orders (order_id, cancelled_at)
            VALUES (:orderId, :cancelledAt)
            ON CONFLICT (order_id) DO NOTHING
            """, nativeQuery = true)
    void insertIfAbsent(Long orderId, Instant cancelledAt);
}
