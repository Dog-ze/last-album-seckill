package com.album.last.order;

import org.junit.jupiter.api.Test;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

/** 使用独立内存数据库验证生成列与唯一约束；不连接项目数据库。 */
class ActiveOrderConstraintTest {
    @Test
    void onlyOneActiveOrderIsAllowedAndTerminalOrdersAllowRepurchase() throws Exception {
        try (var connection = DriverManager.getConnection("jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=MySQL");
             var sql = connection.createStatement()) {
            sql.execute("CREATE TABLE album_order (id BIGINT PRIMARY KEY, activity_id BIGINT NOT NULL, user_id BIGINT NOT NULL, status VARCHAR(30) NOT NULL)");
            sql.execute("CREATE TABLE seckill_request (id BIGINT PRIMARY KEY, status VARCHAR(30) NOT NULL)");
            String migration = Files.readString(Path.of("sql/last-required-schema.sql"));
            // Test the actual constraint DDL from the unified MySQL script.
            // H2 does not implement stored procedures or MySQL's STORED keyword.
            var column = java.util.regex.Pattern.compile(
                    "(?s)ALTER TABLE album_order ADD COLUMN active_purchase_user_id.*?STORED;").matcher(migration);
            var index = java.util.regex.Pattern.compile(
                    "(?s)ALTER TABLE album_order ADD UNIQUE KEY uk_order_activity_active_user.*?;").matcher(migration);
            assertTrue(column.find(), "Generated-column DDL missing from consolidated SQL");
            assertTrue(index.find(), "Active-order unique index missing from consolidated SQL");
            for (String statement : (column.group().replace("STORED", "") + index.group()).split(";")) {
                if (!statement.isBlank()) sql.execute(statement);
            }
            sql.execute("INSERT INTO seckill_request(id,status) VALUES(1,'COMPENSATING')");
            sql.execute("INSERT INTO album_order(id,activity_id,user_id,status) VALUES(1,3,12,'PENDING_PAYMENT')");
            assertThrows(SQLException.class, () -> sql.execute("INSERT INTO album_order(id,activity_id,user_id,status) VALUES(2,3,12,'PAID')"));
            sql.execute("UPDATE album_order SET status='PAID' WHERE id=1");
            assertThrows(SQLException.class, () -> sql.execute("INSERT INTO album_order(id,activity_id,user_id,status) VALUES(3,3,12,'PENDING_PAYMENT')"));
            sql.execute("UPDATE album_order SET status='REFUNDED' WHERE id=1");
            sql.execute("INSERT INTO album_order(id,activity_id,user_id,status) VALUES(4,3,12,'PENDING_PAYMENT')");
            sql.execute("UPDATE album_order SET status='CLOSED' WHERE id=4");
            sql.execute("INSERT INTO album_order(id,activity_id,user_id,status) VALUES(5,3,12,'PENDING_PAYMENT')");
            sql.execute("INSERT INTO album_order(id,activity_id,user_id,status) VALUES(6,4,12,'PAID'),(7,3,13,'PAID')");
            try (var rows = sql.executeQuery("SELECT COUNT(*) FROM album_order")) {
                assertTrue(rows.next()); assertEquals(5, rows.getInt(1));
            }
        }
    }
}
