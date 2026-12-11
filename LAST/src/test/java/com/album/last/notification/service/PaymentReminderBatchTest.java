package com.album.last.notification.service;

import com.album.last.order.OrderRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.*;

@SpringBootTest
class PaymentReminderBatchTest {
    @Autowired JdbcTemplate jdbc;
    @Autowired OrderRepository orders;
    @Autowired PaymentReminderService reminders;

    @Test
    void scansTiedDeadlinesAndRetriesOneFailureWithoutDuplicateNotifications() {
        jdbc.update("""
                insert into album_order (order_no,activity_id,user_id,merchant_id,album_id,
                    unit_price,quantity,total_amount,status,source,payment_deadline,created_at,updated_at)
                select concat('batch-remind-', x), 991000, 991000+x, 1, 1,
                    1, 1, 1, 'PENDING_PAYMENT', 'SECKILL', ?, current_timestamp, current_timestamp
                from system_range(1, 1500)
                """, LocalDateTime.now().plusMinutes(4));
        try {
            Long first = jdbc.queryForObject(
                    "select id from album_order where order_no='batch-remind-1'", Long.class);
            var flaky = mock(PaymentReminderService.class,
                    org.mockito.AdditionalAnswers.delegatesTo(reminders));
            doThrow(new IllegalStateException("First attempt failed"))
                    .doAnswer(call -> reminders.remind(first)).when(flaky).remind(first);
            var scheduler = new PaymentReminderScheduler(orders, flaky);
            scheduler.sendReminders();
            assertEquals(1499, noticeCount());
            scheduler.sendReminders();
            scheduler.sendReminders();
            assertEquals(1500, noticeCount());
            assertEquals(1500, jdbc.queryForObject("""
                    select count(distinct user_id) from notification where type='PAYMENT_REMINDER'
                    and user_id between 991001 and 992500
                    """, Integer.class));
        } finally {
            jdbc.update("delete from notification where type='PAYMENT_REMINDER' and user_id between 991001 and 992500");
            jdbc.update("delete from album_order where activity_id=991000 and order_no like 'batch-remind-%'");
        }
    }

    private int noticeCount() {
        return jdbc.queryForObject("""
                select count(*) from notification where type='PAYMENT_REMINDER'
                and user_id between 991001 and 992500
                """, Integer.class);
    }
}
