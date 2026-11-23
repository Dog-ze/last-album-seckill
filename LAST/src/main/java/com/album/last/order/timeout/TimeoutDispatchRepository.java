package com.album.last.order.timeout;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
import org.springframework.data.domain.Pageable;
import jakarta.persistence.LockModeType;
import java.time.LocalDateTime;
import java.util.*;
public interface TimeoutDispatchRepository extends JpaRepository<TimeoutDispatch, Long> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from TimeoutDispatch t where t.orderId = :id")
    Optional<TimeoutDispatch> lock(@Param("id") Long id);
    @Query("select t.orderId from TimeoutDispatch t where t.completed = false and t.reviewRequired = false and t.nextAttemptAt <= :now order by t.orderId")
    List<Long> ready(@Param("now") LocalDateTime now, Pageable pageable);
}
