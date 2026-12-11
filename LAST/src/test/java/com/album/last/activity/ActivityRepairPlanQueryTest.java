package com.album.last.activity;

import com.album.last.order.seckill.SeckillRedisKeys;

import com.album.last.activity.service.ActivityRepairPlanService;
import com.album.last.activity.service.ActivityStockService;
import com.album.last.auth.LoginUser;
import com.album.last.order.OrderEntity;
import com.album.last.order.OrderSource;
import com.album.last.order.OrderStatus;
import com.album.last.order.followup.OrderFollowupTask;
import com.album.last.order.seckill.SeckillRequestEntity;
import com.album.last.user.UserRole;
import com.album.last.waitlist.WaitlistEntryEntity;
import org.hibernate.cfg.Configuration;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** 验证真实 JPQL、枚举过滤和只读访问；仅使用独立 H2 内存库。 */
class ActivityRepairPlanQueryTest {
    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void queriesReadActualMappedRowsWithoutChangingOrder() {
        var config = new Configuration().addAnnotatedClass(ActivityEntity.class).addAnnotatedClass(OrderEntity.class)
                .addAnnotatedClass(SeckillRequestEntity.class).addAnnotatedClass(OrderFollowupTask.class)
                .addAnnotatedClass(WaitlistEntryEntity.class)
                .setProperty("hibernate.connection.driver_class", "org.h2.Driver")
                .setProperty("hibernate.connection.url", "jdbc:h2:mem:repair_plan_" + UUID.randomUUID())
                .setProperty("hibernate.connection.username", "sa").setProperty("hibernate.connection.password", "")
                .setProperty("hibernate.hbm2ddl.auto", "create-drop");
        try (var sessions = config.buildSessionFactory()) {
            OrderEntity order = new OrderEntity();
            order.setOrderNo("REPAIR-READ-TEST"); order.setActivityId(4L); order.setUserId(12L);
            order.setMerchantId(1L); order.setAlbumId(2L); order.setQuantity(1);
            order.setUnitPrice(BigDecimal.TEN); order.setTotalAmount(BigDecimal.TEN);
            order.setStatus(OrderStatus.PAID); order.setSource(OrderSource.SECKILL);
            order.setPaymentDeadline(LocalDateTime.now().plusMinutes(15));
            try (var session = sessions.openSession()) {
                var tx = session.beginTransaction(); session.persist(order); tx.commit();
            }
            var activity = new ActivityEntity();
            activity.setId(4L); activity.setTotalStock(20); activity.setMaintenanceEnabled(true);
            var activities = mock(ActivityRepository.class);
            when(activities.findById(4L)).thenReturn(Optional.of(activity));
            var stock = mock(ActivityStockService.class);
            when(stock.getStockKey(4L)).thenReturn("stock:4"); when(stock.getPurchasedUsersKey(4L)).thenReturn("users:4");
            var redis = mock(StringRedisTemplate.class);
            when(redis.execute(any(DefaultRedisScript.class), anyList(), any(Object[].class)))
                    .thenReturn(List.of("string", "19", "set", "1", List.of("12"), List.of()));
            try (var session = sessions.openSession()) {
                session.setDefaultReadOnly(true);
                var tx = session.beginTransaction();
                var service = new ActivityRepairPlanService(new SeckillRedisKeys(false), activities, session, redis, stock);
                var plan = service.generate(new LoginUser(1L, "admin", UserRole.ADMIN), 4L);
                assertEquals("NO_CHANGE", plan.conclusion());
                assertEquals(19L, plan.stock().suggestedStock());
                assertEquals(List.of(12L), plan.qualification().expectedUserIds());
                tx.commit();
            }
            try (var session = sessions.openSession()) {
                assertEquals(OrderStatus.PAID, session.find(OrderEntity.class, order.getId()).getStatus());
                assertEquals(1L, session.createQuery("select count(o) from OrderEntity o", Long.class).getSingleResult());
            }
        }
    }
}
