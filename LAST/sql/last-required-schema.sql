-- LAST database supplements and legacy upgrades. Requires MySQL 8.0+.
-- Select the intended database, back up and stop application writers first.
-- Base entity tables must already exist; this is NOT a full schema dump.
-- Reruns skip valid existing objects and preserve business data.
-- Do not use mysql --force. MySQL DDL cannot be rolled back as one transaction.

DELIMITER $$
DROP PROCEDURE IF EXISTS last_apply_required_schema$$
CREATE PROCEDURE last_apply_required_schema()
BEGIN
    DECLARE v_type VARCHAR(64);
    DECLARE v_extra VARCHAR(255);
    DECLARE v_expression LONGTEXT;
    DECLARE v_columns TEXT;
    DECLARE v_non_unique INT;
    DECLARE v_prefixes INT;

    IF (SELECT COUNT(*) FROM information_schema.tables
        WHERE table_schema = DATABASE() AND table_name IN
          ('activity', 'album_order', 'seckill_request', 'order_followup_task')
          AND table_type = 'BASE TABLE') <> 4 THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Base entity tables missing; prepare the base schema before running this file';
    END IF;
    IF EXISTS (SELECT 1 FROM album_order WHERE status IN ('PENDING_PAYMENT', 'PAID')
        GROUP BY activity_id, user_id HAVING COUNT(*) > 1) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Duplicate active orders found; reconcile orders before applying the unique constraint';
    END IF;

    -- Entity-mapped columns are retained here for existing database upgrades.
    IF NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema = DATABASE()
        AND table_name = 'activity' AND column_name = 'maintenance_enabled') THEN
        ALTER TABLE activity ADD COLUMN maintenance_enabled BOOLEAN NOT NULL DEFAULT FALSE;
    END IF;
    IF NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema = DATABASE()
        AND table_name = 'activity' AND column_name = 'maintenance_reason') THEN
        ALTER TABLE activity ADD COLUMN maintenance_reason VARCHAR(500) NULL;
    END IF;
    IF NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema = DATABASE()
        AND table_name = 'activity' AND column_name = 'maintenance_updated_at') THEN
        ALTER TABLE activity ADD COLUMN maintenance_updated_at DATETIME(6) NULL;
    END IF;
    IF NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema = DATABASE()
        AND table_name = 'activity' AND column_name = 'maintenance_updated_by') THEN
        ALTER TABLE activity ADD COLUMN maintenance_updated_by BIGINT NULL;
    END IF;

    -- Preserve NULL on legacy requests: never guess reservation ownership/type.
    IF NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema = DATABASE()
        AND table_name = 'seckill_request' AND column_name = 'compensation_type') THEN
        ALTER TABLE seckill_request ADD COLUMN compensation_type VARCHAR(20) NULL;
    END IF;
    IF NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema = DATABASE()
        AND table_name = 'seckill_request' AND column_name = 'reservation_tracked') THEN
        ALTER TABLE seckill_request ADD COLUMN reservation_tracked BOOLEAN NULL;
    END IF;
    IF NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema = DATABASE()
        AND table_name = 'seckill_request' AND column_name = 'reservation_confirmed') THEN
        ALTER TABLE seckill_request ADD COLUMN reservation_confirmed BOOLEAN NULL;
    END IF;
    IF NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema = DATABASE()
        AND table_name = 'seckill_request' AND column_name = 'recovery_attempts') THEN
        ALTER TABLE seckill_request ADD COLUMN recovery_attempts INT NULL;
    END IF;
    IF NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema = DATABASE()
        AND table_name = 'seckill_request' AND column_name = 'recovery_after') THEN
        ALTER TABLE seckill_request ADD COLUMN recovery_after DATETIME(6) NULL;
    END IF;
    IF NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema = DATABASE()
        AND table_name = 'seckill_request' AND column_name = 'review_required') THEN
        ALTER TABLE seckill_request ADD COLUMN review_required BOOLEAN NULL;
    END IF;
    IF NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema = DATABASE()
        AND table_name = 'seckill_request' AND column_name = 'recovery_error') THEN
        ALTER TABLE seckill_request ADD COLUMN recovery_error VARCHAR(1000) NULL;
    END IF;
    IF NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema = DATABASE()
        AND table_name = 'order_followup_task' AND column_name = 'planning_pending') THEN
        ALTER TABLE order_followup_task ADD COLUMN planning_pending BOOLEAN NULL;
    END IF;
    IF NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema = DATABASE()
        AND table_name = 'order_followup_task' AND column_name = 'review_required') THEN
        ALTER TABLE order_followup_task ADD COLUMN review_required BOOLEAN NULL;
    END IF;

    -- Only widen an old enum if it cannot represent the current request states.
    IF EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema = DATABASE()
        AND table_name = 'seckill_request' AND column_name = 'status' AND data_type = 'enum'
        AND (LOCATE('''PROCESSING''', UPPER(column_type)) = 0
          OR LOCATE('''COMPENSATING''', UPPER(column_type)) = 0
          OR LOCATE('''SUCCESS''', UPPER(column_type)) = 0
          OR LOCATE('''FAILED''', UPPER(column_type)) = 0)) THEN
        ALTER TABLE seckill_request MODIFY COLUMN status VARCHAR(30) NOT NULL;
    END IF;

    CREATE TABLE IF NOT EXISTS order_timeout_dispatch (
        order_id BIGINT NOT NULL PRIMARY KEY,
        completed BOOLEAN NOT NULL DEFAULT FALSE,
        review_required BOOLEAN NOT NULL DEFAULT FALSE,
        attempts INT NOT NULL DEFAULT 0,
        next_attempt_at DATETIME(6) NOT NULL,
        last_error VARCHAR(1000) NULL
    ) ENGINE=InnoDB;

    -- Close/refund releases the unique slot, while historical orders remain.
    IF NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema = DATABASE()
        AND table_name = 'album_order' AND column_name = 'active_purchase_user_id') THEN
        ALTER TABLE album_order ADD COLUMN active_purchase_user_id BIGINT
        GENERATED ALWAYS AS (
            CASE WHEN status IN ('PENDING_PAYMENT', 'PAID') THEN user_id ELSE NULL END
        ) STORED;
    END IF;
    SELECT data_type, extra, generation_expression INTO v_type, v_extra, v_expression
    FROM information_schema.columns WHERE table_schema = DATABASE()
      AND table_name = 'album_order' AND column_name = 'active_purchase_user_id';
    IF v_type <> 'bigint' OR UPPER(v_extra) NOT LIKE '%STORED GENERATED%' THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'active_purchase_user_id has an incompatible definition; inspect it manually';
    END IF;
    SET v_expression = LOWER(v_expression);
    SET v_expression = REPLACE(REPLACE(REPLACE(REPLACE(v_expression,
        '_utf8mb4', ''), '_utf8mb3', ''), '_utf8', ''), '_ascii', '');
    SET v_expression = REPLACE(v_expression, CHAR(96), '');
    SET v_expression = REPLACE(v_expression, CHAR(92), '');
    SET v_expression = REGEXP_REPLACE(v_expression, '[[:space:]()]+', '');
    IF v_expression <> 'casewhenstatusin''pending_payment'',''paid''thenuser_idelsenullend' THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'active_purchase_user_id has a different expression; inspect it manually';
    END IF;

    IF NOT EXISTS (SELECT 1 FROM information_schema.statistics WHERE table_schema = DATABASE()
        AND table_name = 'album_order' AND index_name = 'uk_order_activity_active_user') THEN
        ALTER TABLE album_order ADD UNIQUE KEY uk_order_activity_active_user
            (activity_id, active_purchase_user_id);
    ELSE
        SELECT GROUP_CONCAT(column_name ORDER BY seq_in_index SEPARATOR ','), MAX(non_unique),
          SUM(sub_part IS NOT NULL) INTO v_columns, v_non_unique, v_prefixes
        FROM information_schema.statistics WHERE table_schema = DATABASE()
          AND table_name = 'album_order' AND index_name = 'uk_order_activity_active_user';
        IF v_columns IS NULL OR v_columns <> 'activity_id,active_purchase_user_id' OR v_non_unique <> 0 OR v_prefixes <> 0 THEN
            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'uk_order_activity_active_user has an incompatible definition';
        END IF;
    END IF;

    IF NOT EXISTS (SELECT 1 FROM information_schema.statistics WHERE table_schema = DATABASE()
        AND table_name = 'order_timeout_dispatch' AND index_name = 'idx_timeout_dispatch_ready') THEN
        ALTER TABLE order_timeout_dispatch ADD INDEX idx_timeout_dispatch_ready
            (completed, review_required, next_attempt_at);
    ELSE
        SELECT GROUP_CONCAT(column_name ORDER BY seq_in_index SEPARATOR ','), MAX(non_unique),
          SUM(sub_part IS NOT NULL) INTO v_columns, v_non_unique, v_prefixes
        FROM information_schema.statistics WHERE table_schema = DATABASE()
          AND table_name = 'order_timeout_dispatch' AND index_name = 'idx_timeout_dispatch_ready';
        IF v_columns IS NULL OR v_columns <> 'completed,review_required,next_attempt_at' OR v_non_unique <> 1 OR v_prefixes <> 0 THEN
            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'idx_timeout_dispatch_ready has an incompatible definition';
        END IF;
    END IF;

    IF NOT EXISTS (SELECT 1 FROM information_schema.statistics WHERE table_schema = DATABASE()
        AND table_name = 'order_followup_task' AND index_name = 'idx_followup_recovery') THEN
        ALTER TABLE order_followup_task ADD INDEX idx_followup_recovery
            (completed, review_required, planning_pending, next_retry_at);
    ELSE
        SELECT GROUP_CONCAT(column_name ORDER BY seq_in_index SEPARATOR ','), MAX(non_unique),
          SUM(sub_part IS NOT NULL) INTO v_columns, v_non_unique, v_prefixes
        FROM information_schema.statistics WHERE table_schema = DATABASE()
          AND table_name = 'order_followup_task' AND index_name = 'idx_followup_recovery';
        IF v_columns IS NULL OR v_columns <> 'completed,review_required,planning_pending,next_retry_at' OR v_non_unique <> 1 OR v_prefixes <> 0 THEN
            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'idx_followup_recovery has an incompatible definition';
        END IF;
    END IF;

    IF NOT EXISTS (SELECT 1 FROM information_schema.statistics WHERE table_schema = DATABASE()
        AND table_name = 'seckill_request' AND index_name = 'idx_request_recovery') THEN
        ALTER TABLE seckill_request ADD INDEX idx_request_recovery
            (status, review_required, recovery_after, id);
    ELSE
        SELECT GROUP_CONCAT(column_name ORDER BY seq_in_index SEPARATOR ','), MAX(non_unique),
          SUM(sub_part IS NOT NULL) INTO v_columns, v_non_unique, v_prefixes
        FROM information_schema.statistics WHERE table_schema = DATABASE()
          AND table_name = 'seckill_request' AND index_name = 'idx_request_recovery';
        IF v_columns IS NULL OR v_columns <> 'status,review_required,recovery_after,id' OR v_non_unique <> 1 OR v_prefixes <> 0 THEN
            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'idx_request_recovery has an incompatible definition';
        END IF;
    END IF;
END$$
CALL last_apply_required_schema()$$
DROP PROCEDURE last_apply_required_schema$$
DELIMITER ;

SELECT 'LAST database supplements verified/applied successfully' AS result;
