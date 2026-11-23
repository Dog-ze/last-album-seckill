package com.album.last.order.timeout;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import java.time.LocalDateTime;
@Entity @Table(name = "order_timeout_dispatch") @Getter @Setter
public class TimeoutDispatch {
    @Id @Column(name = "order_id") private Long orderId;
    private boolean completed;
    @Column(name = "review_required") private boolean reviewRequired;
    private int attempts;
    @Column(name = "next_attempt_at", nullable = false) private LocalDateTime nextAttemptAt = LocalDateTime.now();
    @Column(name = "last_error", length = 1000) private String lastError;
}
