package com.album.last.activity;

import org.hibernate.SessionFactory;
import org.hibernate.cfg.Configuration;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** 独立内存数据库验证交错事务，不启动应用、不连接开发数据库。 */
class ActivityMaintenancePersistenceTest {
    private static SessionFactory sessions;

    @BeforeAll
    static void openDatabase() {
        sessions = new Configuration()
                .addAnnotatedClass(ActivityEntity.class)
                .setProperty("hibernate.connection.driver_class", "org.h2.Driver")
                .setProperty("hibernate.connection.url", "jdbc:h2:mem:maintenance_" + UUID.randomUUID())
                .setProperty("hibernate.connection.username", "sa")
                .setProperty("hibernate.connection.password", "")
                .setProperty("hibernate.hbm2ddl.auto", "create-drop")
                .setProperty("hibernate.show_sql", "false")
                .buildSessionFactory();
    }

    @AfterAll
    static void closeDatabase() {
        if (sessions != null) sessions.close();
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void unrelatedSaveCannotOverwriteNewMaintenanceState(boolean enabled) {
        ActivityEntity seed = new ActivityEntity();
        seed.setMerchantId(1L);
        seed.setAlbumId(2L);
        seed.setName("原活动名称");
        seed.setPrice(new BigDecimal("10.00"));
        seed.setTotalStock(20);
        seed.setAvailableStock(20);
        seed.setPurchaseLimit(1);
        seed.setPaymentTimeoutMinutes(15);
        seed.setStatus(ActivityStatus.PUBLISHED);
        seed.setMaintenanceEnabled(!enabled);
        seed.setMaintenanceReason(enabled ? null : "旧维护原因");
        try (var session = sessions.openSession()) {
            var tx = session.beginTransaction();
            session.persist(seed);
            tx.commit();
        }

        LocalDateTime changedAt = LocalDateTime.of(2026, 11, 18, 10, 0);
        try (var oldSession = sessions.openSession(); var adminSession = sessions.openSession()) {
            var oldTransaction = oldSession.beginTransaction();
            ActivityEntity staleActivity = oldSession.find(ActivityEntity.class, seed.getId());

            var adminTransaction = adminSession.beginTransaction();
            ActivityEntity current = adminSession.find(ActivityEntity.class, seed.getId());
            current.setMaintenanceEnabled(enabled);
            current.setMaintenanceReason(enabled ? "新维护原因" : null);
            current.setMaintenanceUpdatedAt(changedAt);
            current.setMaintenanceUpdatedBy(9L);
            adminTransaction.commit();

            // 模拟先前已读取活动的业务操作，随后保存活动状态。
            staleActivity.setStatus(ActivityStatus.FINISHED);
            oldTransaction.commit();
        }

        try (var session = sessions.openSession()) {
            ActivityEntity saved = session.find(ActivityEntity.class, seed.getId());
            assertEquals(enabled, saved.isMaintenanceEnabled());
            assertEquals(enabled ? "新维护原因" : null, saved.getMaintenanceReason());
            assertEquals(9L, saved.getMaintenanceUpdatedBy());
            assertEquals(changedAt, saved.getMaintenanceUpdatedAt());
            assertEquals(ActivityStatus.FINISHED, saved.getStatus());
            assertEquals(20, saved.getTotalStock());
        }
    }
}
