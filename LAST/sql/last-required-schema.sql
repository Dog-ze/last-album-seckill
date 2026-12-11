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

    IF NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema = DATABASE()
        AND table_name = 'seckill_request' AND column_name = 'marker_expiry_processed_at') THEN
        ALTER TABLE seckill_request ADD COLUMN marker_expiry_processed_at DATETIME(6) NULL;
    END IF;
    IF NOT EXISTS (SELECT 1 FROM information_schema.statistics WHERE table_schema = DATABASE()
        AND table_name = 'seckill_request' AND index_name = 'idx_request_marker_expiry') THEN
        CREATE INDEX idx_request_marker_expiry ON seckill_request (marker_expiry_processed_at, reservation_tracked, id);
    END IF;
    IF NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema = DATABASE()
        AND table_name = 'order_followup_task' AND column_name = 'marker_expiry_processed_at') THEN
        ALTER TABLE order_followup_task ADD COLUMN marker_expiry_processed_at DATETIME(6) NULL;
    END IF;
    IF NOT EXISTS (SELECT 1 FROM information_schema.statistics WHERE table_schema = DATABASE()
        AND table_name = 'order_followup_task' AND index_name = 'idx_followup_marker_expiry') THEN
        CREATE INDEX idx_followup_marker_expiry ON order_followup_task (marker_expiry_processed_at, completed, id);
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
        AND table_name = 'order_followup_task' AND column_name = 'planning_cause') THEN
        ALTER TABLE order_followup_task ADD COLUMN planning_cause VARCHAR(32) NULL;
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

    -- Hibernate may have created a native enum before refund notices were added.
    IF EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema = DATABASE()
        AND table_name = 'notification' AND column_name = 'type' AND data_type = 'enum') THEN
        ALTER TABLE notification MODIFY COLUMN `type` VARCHAR(50) NOT NULL;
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
    SET v_expression = REPLACE(v_expression, '_gbk', '');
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

    CREATE TABLE IF NOT EXISTS refund_request (
        id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
        order_id BIGINT NOT NULL,
        fan_id BIGINT NOT NULL,
        merchant_id BIGINT NOT NULL,
        status VARCHAR(32) NOT NULL,
        reason VARCHAR(200) NOT NULL,
        decision_reason VARCHAR(500) NULL,
        applied_at DATETIME(6) NOT NULL,
        remind_after DATETIME(6) NOT NULL,
        reminded_at DATETIME(6) NULL,
        expire_at DATETIME(6) NOT NULL,
        review_until DATETIME(6) NULL,
        decided_by_type VARCHAR(16) NULL,
        decided_by_user_id BIGINT NULL,
        decided_at DATETIME(6) NULL,
        KEY idx_refund_request_order (order_id, id),
        KEY idx_refund_request_merchant (merchant_id, status, id),
        KEY idx_refund_request_expiry (status, expire_at, id)
    ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

    CREATE TABLE IF NOT EXISTS refund_request_event (
        id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
        refund_request_id BIGINT NOT NULL,
        event_type VARCHAR(32) NOT NULL,
        event_key VARCHAR(100) NOT NULL,
        actor_type VARCHAR(16) NOT NULL,
        actor_user_id BIGINT NULL,
        note VARCHAR(500) NULL,
        created_at DATETIME(6) NOT NULL,
        UNIQUE KEY uk_refund_request_event_key (refund_request_id, event_key)
    ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

    -- A rejected request retains its slot until its appeal is resolved or expires.
    IF NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema = DATABASE()
        AND table_name = 'refund_request' AND column_name = 'active_order_id') THEN
        ALTER TABLE refund_request ADD COLUMN active_order_id BIGINT
        GENERATED ALWAYS AS (
            CASE WHEN status IN ('PENDING_MERCHANT', 'MERCHANT_REJECTED', 'PLATFORM_REVIEW')
                THEN order_id ELSE NULL END
        ) STORED;
    END IF;
    SELECT data_type, extra, generation_expression INTO v_type, v_extra, v_expression
    FROM information_schema.columns WHERE table_schema = DATABASE()
      AND table_name = 'refund_request' AND column_name = 'active_order_id';
    IF v_type <> 'bigint' OR UPPER(v_extra) NOT LIKE '%STORED GENERATED%' THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'refund_request.active_order_id has an incompatible definition';
    END IF;
    SET v_expression = LOWER(v_expression);
    SET v_expression = REPLACE(REPLACE(REPLACE(REPLACE(v_expression,
        '_utf8mb4', ''), '_utf8mb3', ''), '_utf8', ''), '_ascii', '');
    SET v_expression = REPLACE(v_expression, '_gbk', '');
    SET v_expression = REPLACE(REPLACE(v_expression, CHAR(96), ''), CHAR(92), '');
    SET v_expression = REGEXP_REPLACE(v_expression, '[[:space:]()]+', '');
    IF v_expression <> 'casewhenstatusin''pending_merchant'',''merchant_rejected'',''platform_review''thenorder_idelsenullend' THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'refund_request.active_order_id has a different expression';
    END IF;

    IF NOT EXISTS (SELECT 1 FROM information_schema.statistics WHERE table_schema = DATABASE()
        AND table_name = 'refund_request' AND index_name = 'uk_refund_request_active_order') THEN
        ALTER TABLE refund_request ADD UNIQUE KEY uk_refund_request_active_order (active_order_id);
    ELSE
        SELECT GROUP_CONCAT(column_name ORDER BY seq_in_index SEPARATOR ','), MAX(non_unique),
          SUM(sub_part IS NOT NULL) INTO v_columns, v_non_unique, v_prefixes
        FROM information_schema.statistics WHERE table_schema = DATABASE()
          AND table_name = 'refund_request' AND index_name = 'uk_refund_request_active_order';
        IF v_columns IS NULL OR v_columns <> 'active_order_id' OR v_non_unique <> 0 OR v_prefixes <> 0 THEN
            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'uk_refund_request_active_order has an incompatible definition';
        END IF;
    END IF;

    IF NOT EXISTS (SELECT 1 FROM information_schema.statistics WHERE table_schema = DATABASE()
        AND table_name = 'refund_request_event' AND index_name = 'uk_refund_request_event_key') THEN
        ALTER TABLE refund_request_event ADD UNIQUE KEY uk_refund_request_event_key (refund_request_id, event_key);
    ELSE
        SELECT GROUP_CONCAT(column_name ORDER BY seq_in_index SEPARATOR ','), MAX(non_unique),
          SUM(sub_part IS NOT NULL) INTO v_columns, v_non_unique, v_prefixes
        FROM information_schema.statistics WHERE table_schema = DATABASE()
          AND table_name = 'refund_request_event' AND index_name = 'uk_refund_request_event_key';
        IF v_columns IS NULL OR v_columns <> 'refund_request_id,event_key' OR v_non_unique <> 0 OR v_prefixes <> 0 THEN
            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'uk_refund_request_event_key has an incompatible definition';
        END IF;
    END IF;
    CREATE TABLE IF NOT EXISTS fan_platform_conversation (
        id BIGINT NOT NULL AUTO_INCREMENT,
        fan_id BIGINT NOT NULL,
        order_id BIGINT NULL,
        lookup_order_id BIGINT NULL,
        lookup_source_message_id BIGINT NULL,
        scope_key BIGINT NOT NULL,
        status VARCHAR(30) NOT NULL,
        created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
        updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
        PRIMARY KEY (id),
        UNIQUE KEY uk_fpc_fan_scope (fan_id, scope_key),
        KEY idx_fpc_fan_updated (fan_id, updated_at, id)
    ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

    IF NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema = DATABASE()
                   AND table_name = 'fan_platform_conversation' AND column_name = 'lookup_order_id') THEN
        ALTER TABLE fan_platform_conversation ADD COLUMN lookup_order_id BIGINT NULL;
    END IF;
    IF NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema = DATABASE()
                   AND table_name = 'fan_platform_conversation' AND column_name = 'lookup_source_message_id') THEN
        ALTER TABLE fan_platform_conversation ADD COLUMN lookup_source_message_id BIGINT NULL;
    END IF;

    CREATE TABLE IF NOT EXISTS fan_platform_message (
        id BIGINT NOT NULL AUTO_INCREMENT,
        conversation_id BIGINT NOT NULL,
        sender_type VARCHAR(20) NOT NULL,
        sender_id BIGINT NOT NULL,
        client_message_id VARCHAR(32) NOT NULL,
        body VARCHAR(2000) NOT NULL,
        created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
        PRIMARY KEY (id),
        UNIQUE KEY uk_fpm_sender_client (conversation_id, sender_type, sender_id, client_message_id),
        KEY idx_fpm_conversation_id (conversation_id, id)
    ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

    CREATE TABLE IF NOT EXISTS fan_platform_read_cursor (
        conversation_id BIGINT NOT NULL,
        reader_type VARCHAR(20) NOT NULL,
        reader_id BIGINT NOT NULL,
        last_read_message_id BIGINT NOT NULL,
        updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
        PRIMARY KEY (conversation_id, reader_type, reader_id)
    ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

    IF NOT EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = DATABASE()
          AND table_name = 'fan_platform_conversation'
          AND column_name = 'assigned_admin_id'
    ) THEN
        ALTER TABLE fan_platform_conversation
            ADD COLUMN assigned_admin_id BIGINT NULL AFTER status;
    END IF;
    CREATE TABLE IF NOT EXISTS fan_platform_ai_task (
        fan_message_id BIGINT NOT NULL,
        conversation_id BIGINT NOT NULL,
        status VARCHAR(16) NOT NULL,
        attempts INT NOT NULL DEFAULT 0,
        due_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
        PRIMARY KEY (fan_message_id),
        KEY idx_fpat_dispatch (status, due_at, fan_message_id),
        KEY idx_fpat_conversation (conversation_id, status, fan_message_id)
    ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
    IF NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema = DATABASE()
        AND table_name = 'refund_request' AND column_name = 'reminded_at') THEN
        ALTER TABLE refund_request ADD COLUMN reminded_at DATETIME(6) NULL AFTER remind_after;
    END IF;
    IF EXISTS (SELECT 1 FROM information_schema.tables WHERE table_schema = DATABASE()
               AND table_name = 'platform_message') THEN
        IF NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema = DATABASE()
                       AND table_name = 'platform_message' AND column_name = 'client_message_id') THEN
            ALTER TABLE platform_message ADD COLUMN client_message_id VARCHAR(32) NULL;
        END IF;
        IF NOT EXISTS (SELECT 1 FROM information_schema.statistics WHERE table_schema = DATABASE()
                       AND table_name = 'platform_message' AND index_name = 'uk_platform_message_sender_client') THEN
            ALTER TABLE platform_message ADD CONSTRAINT uk_platform_message_sender_client
                UNIQUE (conversation_id, sender_role, sender_id, client_message_id);
        END IF;
    END IF;
END$$
CALL last_apply_required_schema()$$
DROP PROCEDURE last_apply_required_schema$$
DELIMITER ;

SELECT 'LAST database supplements verified/applied successfully' AS result;


