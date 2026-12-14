-- 行程成员协作迁移。
-- 默认 dry-run；显式设置 @apply_itinerary_collaboration_migration = 1 才创建或收敛空的协作表。
-- 已有非空且结构不兼容的协作表必须人工核验，脚本不会删除其数据。

DROP TEMPORARY TABLE IF EXISTS itinerary_collaboration_expected_tables;
CREATE TEMPORARY TABLE itinerary_collaboration_expected_tables (
    table_name VARCHAR(64) NOT NULL PRIMARY KEY
);
INSERT INTO itinerary_collaboration_expected_tables VALUES
    ('itinerary_collaboration_member'),
    ('itinerary_member_change'),
    ('itinerary_collaboration_command'),
    ('itinerary_collaboration_notification');

DROP TEMPORARY TABLE IF EXISTS itinerary_collaboration_expected_columns;
CREATE TEMPORARY TABLE itinerary_collaboration_expected_columns (
    table_name VARCHAR(64) NOT NULL,
    column_name VARCHAR(64) NOT NULL,
    PRIMARY KEY (table_name, column_name)
);
INSERT INTO itinerary_collaboration_expected_columns VALUES
    ('itinerary_collaboration_member', 'id'),
    ('itinerary_collaboration_member', 'itinerary_id'),
    ('itinerary_collaboration_member', 'member_id'),
    ('itinerary_collaboration_member', 'role'),
    ('itinerary_collaboration_member', 'state'),
    ('itinerary_collaboration_member', 'invited_by_member_id'),
    ('itinerary_collaboration_member', 'invited_at'),
    ('itinerary_collaboration_member', 'accepted_at'),
    ('itinerary_collaboration_member', 'created_at'),
    ('itinerary_collaboration_member', 'updated_at'),
    ('itinerary_member_change', 'id'),
    ('itinerary_member_change', 'itinerary_id'),
    ('itinerary_member_change', 'actor_member_id'),
    ('itinerary_member_change', 'target_member_id'),
    ('itinerary_member_change', 'change_type'),
    ('itinerary_member_change', 'previous_role'),
    ('itinerary_member_change', 'next_role'),
    ('itinerary_member_change', 'occurred_at'),
    ('itinerary_member_change', 'created_at'),
    ('itinerary_collaboration_command', 'id'),
    ('itinerary_collaboration_command', 'command_id'),
    ('itinerary_collaboration_command', 'actor_member_id'),
    ('itinerary_collaboration_command', 'operation'),
    ('itinerary_collaboration_command', 'itinerary_id'),
    ('itinerary_collaboration_command', 'request_hash'),
    ('itinerary_collaboration_command', 'result_member_id'),
    ('itinerary_collaboration_command', 'result_itinerary_version'),
    ('itinerary_collaboration_command', 'created_at'),
    ('itinerary_collaboration_notification', 'id'),
    ('itinerary_collaboration_notification', 'recipient_member_id'),
    ('itinerary_collaboration_notification', 'itinerary_id'),
    ('itinerary_collaboration_notification', 'change_id'),
    ('itinerary_collaboration_notification', 'notification_type'),
    ('itinerary_collaboration_notification', 'read_at'),
    ('itinerary_collaboration_notification', 'created_at');

DROP TEMPORARY TABLE IF EXISTS itinerary_collaboration_expected_indexes;
CREATE TEMPORARY TABLE itinerary_collaboration_expected_indexes (
    table_name VARCHAR(64) NOT NULL,
    index_name VARCHAR(64) NOT NULL,
    PRIMARY KEY (table_name, index_name)
);
INSERT INTO itinerary_collaboration_expected_indexes VALUES
    ('itinerary_collaboration_member', 'PRIMARY'),
    ('itinerary_collaboration_member', 'uk_itinerary_collaboration_member'),
    ('itinerary_collaboration_member', 'idx_itinerary_collaboration_member_itinerary_state'),
    ('itinerary_collaboration_member', 'idx_itinerary_collaboration_member_member_state'),
    ('itinerary_member_change', 'PRIMARY'),
    ('itinerary_member_change', 'idx_itinerary_member_change_itinerary_occurred'),
    ('itinerary_member_change', 'idx_itinerary_member_change_target_occurred'),
    ('itinerary_collaboration_command', 'PRIMARY'),
    ('itinerary_collaboration_command', 'uk_itinerary_collaboration_command'),
    ('itinerary_collaboration_command', 'idx_itinerary_collaboration_command_actor_created'),
    ('itinerary_collaboration_notification', 'PRIMARY'),
    ('itinerary_collaboration_notification', 'uk_itinerary_collaboration_notification_change'),
    ('itinerary_collaboration_notification', 'idx_itinerary_collaboration_notification_recipient');

DROP TEMPORARY TABLE IF EXISTS itinerary_collaboration_expected_foreign_keys;
CREATE TEMPORARY TABLE itinerary_collaboration_expected_foreign_keys (
    table_name VARCHAR(64) NOT NULL,
    constraint_name VARCHAR(64) NOT NULL,
    PRIMARY KEY (table_name, constraint_name)
);
INSERT INTO itinerary_collaboration_expected_foreign_keys VALUES
    ('itinerary_collaboration_member', 'fk_itinerary_collaboration_member_itinerary'),
    ('itinerary_collaboration_member', 'fk_itinerary_collaboration_member_member'),
    ('itinerary_collaboration_member', 'fk_itinerary_collaboration_member_inviter'),
    ('itinerary_member_change', 'fk_itinerary_member_change_itinerary'),
    ('itinerary_member_change', 'fk_itinerary_member_change_actor'),
    ('itinerary_member_change', 'fk_itinerary_member_change_target'),
    ('itinerary_collaboration_command', 'fk_itinerary_collaboration_command_actor'),
    ('itinerary_collaboration_command', 'fk_itinerary_collaboration_command_itinerary'),
    ('itinerary_collaboration_command', 'fk_itinerary_collaboration_command_result_member'),
    ('itinerary_collaboration_notification', 'fk_itinerary_collaboration_notification_recipient'),
    ('itinerary_collaboration_notification', 'fk_itinerary_collaboration_notification_itinerary'),
    ('itinerary_collaboration_notification', 'fk_itinerary_collaboration_notification_change');

DROP TEMPORARY TABLE IF EXISTS itinerary_collaboration_expected_checks;
CREATE TEMPORARY TABLE itinerary_collaboration_expected_checks (
    constraint_name VARCHAR(64) NOT NULL PRIMARY KEY
);
INSERT INTO itinerary_collaboration_expected_checks VALUES
    ('chk_itinerary_collaboration_member_role'),
    ('chk_itinerary_collaboration_member_state'),
    ('chk_itinerary_member_change_type'),
    ('chk_itinerary_member_change_previous_role'),
    ('chk_itinerary_member_change_next_role'),
    ('chk_itinerary_collaboration_command_hash'),
    ('chk_itinerary_collaboration_notification_type');

DELIMITER $$

DROP PROCEDURE IF EXISTS apply_itinerary_collaboration_migration$$
CREATE PROCEDURE apply_itinerary_collaboration_migration()
migration: BEGIN
    DECLARE incompatible_count INT DEFAULT 0;
    DECLARE nonempty_count BIGINT DEFAULT 0;
    DECLARE exists_count INT DEFAULT 0;
    DECLARE row_count BIGINT DEFAULT 0;
    DECLARE quarantine_list TEXT DEFAULT NULL;
    DECLARE restore_list TEXT DEFAULT NULL;

    IF COALESCE(@apply_itinerary_collaboration_migration, 0) <> 1 THEN
        LEAVE migration;
    END IF;

    SELECT COUNT(*) INTO incompatible_count
    FROM information_schema.columns actual
    JOIN itinerary_collaboration_expected_tables tables
      ON tables.table_name = actual.table_name
    LEFT JOIN itinerary_collaboration_expected_columns expected
      ON expected.table_name = actual.table_name
     AND expected.column_name = actual.column_name
    WHERE actual.table_schema = DATABASE() AND expected.column_name IS NULL;

    IF incompatible_count = 0 THEN
        SELECT COUNT(*) INTO incompatible_count
        FROM itinerary_collaboration_expected_columns expected
        JOIN information_schema.tables actual_table
          ON actual_table.table_schema = DATABASE()
         AND actual_table.table_name = expected.table_name
        LEFT JOIN information_schema.columns actual
          ON actual.table_schema = DATABASE()
         AND actual.table_name = expected.table_name
         AND actual.column_name = expected.column_name
        WHERE actual.column_name IS NULL;
    END IF;

    IF incompatible_count > 0 THEN
        -- 先把现有表原子改名隔离，再在隔离表上统计行数：检查与删除之间的新写入无法落到这些表上。
        -- 有数据时改回原名并停止；若中途意外失败，数据保留在 *__drift 表中，可人工改回。
        SET nonempty_count = 0;
        SELECT GROUP_CONCAT(CONCAT(table_name, ' TO ', table_name, '__drift') ORDER BY table_name),
               GROUP_CONCAT(CONCAT(table_name, '__drift TO ', table_name) ORDER BY table_name)
          INTO quarantine_list, restore_list
          FROM information_schema.tables
         WHERE table_schema = DATABASE()
           AND table_name IN ('itinerary_collaboration_member', 'itinerary_member_change', 'itinerary_collaboration_command', 'itinerary_collaboration_notification');
        IF quarantine_list IS NOT NULL THEN
            SET @itinerary_collaboration_ddl = CONCAT('RENAME TABLE ', quarantine_list);
            PREPARE itinerary_collaboration_stmt FROM @itinerary_collaboration_ddl;
            EXECUTE itinerary_collaboration_stmt;
            DEALLOCATE PREPARE itinerary_collaboration_stmt;
        SELECT COUNT(*) INTO exists_count FROM information_schema.tables
        WHERE table_schema = DATABASE() AND table_name = 'itinerary_collaboration_member__drift';
        IF exists_count = 1 THEN SELECT COUNT(*) INTO row_count FROM itinerary_collaboration_member__drift; SET nonempty_count = nonempty_count + row_count; END IF;
        SELECT COUNT(*) INTO exists_count FROM information_schema.tables
        WHERE table_schema = DATABASE() AND table_name = 'itinerary_member_change__drift';
        IF exists_count = 1 THEN SELECT COUNT(*) INTO row_count FROM itinerary_member_change__drift; SET nonempty_count = nonempty_count + row_count; END IF;
        SELECT COUNT(*) INTO exists_count FROM information_schema.tables
        WHERE table_schema = DATABASE() AND table_name = 'itinerary_collaboration_command__drift';
        IF exists_count = 1 THEN SELECT COUNT(*) INTO row_count FROM itinerary_collaboration_command__drift; SET nonempty_count = nonempty_count + row_count; END IF;
        SELECT COUNT(*) INTO exists_count FROM information_schema.tables
        WHERE table_schema = DATABASE() AND table_name = 'itinerary_collaboration_notification__drift';
        IF exists_count = 1 THEN SELECT COUNT(*) INTO row_count FROM itinerary_collaboration_notification__drift; SET nonempty_count = nonempty_count + row_count; END IF;

            IF nonempty_count > 0 THEN
                SET @itinerary_collaboration_ddl = CONCAT('RENAME TABLE ', restore_list);
                PREPARE itinerary_collaboration_stmt FROM @itinerary_collaboration_ddl;
                EXECUTE itinerary_collaboration_stmt;
                DEALLOCATE PREPARE itinerary_collaboration_stmt;
                SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'non-empty itinerary collaboration tables have incompatible columns';
            END IF;
            DROP TABLE IF EXISTS itinerary_collaboration_notification__drift;
            DROP TABLE IF EXISTS itinerary_member_change__drift;
            DROP TABLE IF EXISTS itinerary_collaboration_command__drift;
            DROP TABLE IF EXISTS itinerary_collaboration_member__drift;
        END IF;
    END IF;

    CREATE TABLE IF NOT EXISTS itinerary_collaboration_member (
        id BIGINT NOT NULL,
        itinerary_id BIGINT NOT NULL,
        member_id BIGINT NOT NULL,
        role VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
        state VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
        invited_by_member_id BIGINT NOT NULL,
        invited_at DATETIME(3) NOT NULL,
        accepted_at DATETIME(3) NULL,
        created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
        updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
        PRIMARY KEY (id),
        UNIQUE INDEX uk_itinerary_collaboration_member (itinerary_id, member_id),
        INDEX idx_itinerary_collaboration_member_itinerary_state (itinerary_id, state, id),
        INDEX idx_itinerary_collaboration_member_member_state (member_id, state, updated_at, id),
        CONSTRAINT fk_itinerary_collaboration_member_itinerary FOREIGN KEY (itinerary_id)
            REFERENCES itinerary (id) ON DELETE CASCADE ON UPDATE RESTRICT,
        CONSTRAINT fk_itinerary_collaboration_member_member FOREIGN KEY (member_id)
            REFERENCES member (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
        CONSTRAINT fk_itinerary_collaboration_member_inviter FOREIGN KEY (invited_by_member_id)
            REFERENCES member (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
        CONSTRAINT chk_itinerary_collaboration_member_role CHECK (role IN ('EDITOR', 'READER')),
        CONSTRAINT chk_itinerary_collaboration_member_state CHECK (
            state IN ('INVITED', 'ACTIVE', 'DECLINED', 'REVOKED', 'REMOVED')
        )
    ) ENGINE = InnoDB DEFAULT CHARACTER SET = utf8mb4 COLLATE = utf8mb4_unicode_ci
      COMMENT = '非负责人行程成员与邀请状态';

    CREATE TABLE IF NOT EXISTS itinerary_member_change (
        id BIGINT NOT NULL,
        itinerary_id BIGINT NOT NULL,
        actor_member_id BIGINT NOT NULL,
        target_member_id BIGINT NOT NULL,
        change_type VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
        previous_role VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NULL,
        next_role VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NULL,
        occurred_at DATETIME(3) NOT NULL,
        created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
        PRIMARY KEY (id),
        INDEX idx_itinerary_member_change_itinerary_occurred (itinerary_id, occurred_at, id),
        INDEX idx_itinerary_member_change_target_occurred (target_member_id, occurred_at, id),
        CONSTRAINT fk_itinerary_member_change_itinerary FOREIGN KEY (itinerary_id)
            REFERENCES itinerary (id) ON DELETE CASCADE ON UPDATE RESTRICT,
        CONSTRAINT fk_itinerary_member_change_actor FOREIGN KEY (actor_member_id)
            REFERENCES member (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
        CONSTRAINT fk_itinerary_member_change_target FOREIGN KEY (target_member_id)
            REFERENCES member (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
        CONSTRAINT chk_itinerary_member_change_type CHECK (
            change_type IN ('INVITED', 'ACCEPTED', 'DECLINED', 'REVOKED', 'ROLE_CHANGED', 'REMOVED', 'OWNER_TRANSFERRED')
        ),
        CONSTRAINT chk_itinerary_member_change_previous_role CHECK (
            previous_role IS NULL OR previous_role IN ('EDITOR', 'READER')
        ),
        CONSTRAINT chk_itinerary_member_change_next_role CHECK (
            next_role IS NULL OR next_role IN ('EDITOR', 'READER')
        )
    ) ENGINE = InnoDB DEFAULT CHARACTER SET = utf8mb4 COLLATE = utf8mb4_unicode_ci
      COMMENT = '不可变行程成员变更记录';

    CREATE TABLE IF NOT EXISTS itinerary_collaboration_command (
        id BIGINT NOT NULL,
        command_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
        actor_member_id BIGINT NOT NULL,
        operation VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
        itinerary_id BIGINT NOT NULL,
        request_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
        result_member_id BIGINT NULL,
        result_itinerary_version BIGINT NULL,
        created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
        PRIMARY KEY (id),
        UNIQUE INDEX uk_itinerary_collaboration_command (command_id),
        INDEX idx_itinerary_collaboration_command_actor_created (actor_member_id, created_at, id),
        CONSTRAINT fk_itinerary_collaboration_command_actor FOREIGN KEY (actor_member_id)
            REFERENCES member (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
        CONSTRAINT fk_itinerary_collaboration_command_itinerary FOREIGN KEY (itinerary_id)
            REFERENCES itinerary (id) ON DELETE CASCADE ON UPDATE RESTRICT,
        CONSTRAINT fk_itinerary_collaboration_command_result_member FOREIGN KEY (result_member_id)
            REFERENCES member (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
        CONSTRAINT chk_itinerary_collaboration_command_hash CHECK (request_hash REGEXP '^[0-9a-f]{64}$')
    ) ENGINE = InnoDB DEFAULT CHARACTER SET = utf8mb4 COLLATE = utf8mb4_unicode_ci
      COMMENT = '协作命令幂等结果';

    CREATE TABLE IF NOT EXISTS itinerary_collaboration_notification (
        id BIGINT NOT NULL,
        recipient_member_id BIGINT NOT NULL,
        itinerary_id BIGINT NOT NULL,
        change_id BIGINT NOT NULL,
        notification_type VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
        read_at DATETIME(3) NULL,
        created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
        PRIMARY KEY (id),
        UNIQUE INDEX uk_itinerary_collaboration_notification_change (change_id, recipient_member_id, notification_type),
        INDEX idx_itinerary_collaboration_notification_recipient (recipient_member_id, read_at, id),
        CONSTRAINT fk_itinerary_collaboration_notification_recipient FOREIGN KEY (recipient_member_id)
            REFERENCES member (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
        CONSTRAINT fk_itinerary_collaboration_notification_itinerary FOREIGN KEY (itinerary_id)
            REFERENCES itinerary (id) ON DELETE CASCADE ON UPDATE RESTRICT,
        CONSTRAINT fk_itinerary_collaboration_notification_change FOREIGN KEY (change_id)
            REFERENCES itinerary_member_change (id) ON DELETE CASCADE ON UPDATE RESTRICT,
        CONSTRAINT chk_itinerary_collaboration_notification_type CHECK (
            notification_type IN (
                'INVITATION_RECEIVED', 'INVITATION_ACCEPTED', 'INVITATION_DECLINED',
                'INVITATION_REVOKED', 'ROLE_CHANGED', 'MEMBER_REMOVED', 'OWNERSHIP_TRANSFERRED'
            )
        )
    ) ENGINE = InnoDB DEFAULT CHARACTER SET = utf8mb4 COLLATE = utf8mb4_unicode_ci
      COMMENT = '行程协作站内通知';
END$$

CALL apply_itinerary_collaboration_migration()$$
DROP PROCEDURE apply_itinerary_collaboration_migration$$
DELIMITER ;

SELECT 'missing_table_count' AS metric, COUNT(*) AS value
FROM itinerary_collaboration_expected_tables expected
LEFT JOIN information_schema.tables actual
  ON actual.table_schema = DATABASE() AND actual.table_name = expected.table_name
WHERE actual.table_name IS NULL;

SELECT 'missing_column_count' AS metric, COUNT(*) AS value
FROM itinerary_collaboration_expected_columns expected
LEFT JOIN information_schema.columns actual
  ON actual.table_schema = DATABASE()
 AND actual.table_name = expected.table_name
 AND actual.column_name = expected.column_name
WHERE actual.column_name IS NULL;

SELECT 'missing_index_count' AS metric, COUNT(*) AS value
FROM itinerary_collaboration_expected_indexes expected
LEFT JOIN information_schema.statistics actual
  ON actual.table_schema = DATABASE()
 AND actual.table_name = expected.table_name
 AND actual.index_name = expected.index_name
WHERE actual.index_name IS NULL;

SELECT 'missing_foreign_key_count' AS metric, COUNT(*) AS value
FROM itinerary_collaboration_expected_foreign_keys expected
LEFT JOIN information_schema.referential_constraints actual
  ON actual.constraint_schema = DATABASE()
 AND actual.table_name = expected.table_name
 AND actual.constraint_name = expected.constraint_name
WHERE actual.constraint_name IS NULL;

SELECT 'missing_check_count' AS metric, COUNT(*) AS value
FROM itinerary_collaboration_expected_checks expected
LEFT JOIN information_schema.check_constraints actual
  ON actual.constraint_schema = DATABASE()
 AND actual.constraint_name = expected.constraint_name
WHERE actual.constraint_name IS NULL;

SELECT 'legacy_column_count' AS metric, COUNT(*) AS value
FROM information_schema.columns actual
JOIN itinerary_collaboration_expected_tables tables ON tables.table_name = actual.table_name
LEFT JOIN itinerary_collaboration_expected_columns expected
  ON expected.table_name = actual.table_name
 AND expected.column_name = actual.column_name
WHERE actual.table_schema = DATABASE()
  AND expected.column_name IS NULL;

DROP TEMPORARY TABLE itinerary_collaboration_expected_checks;
DROP TEMPORARY TABLE itinerary_collaboration_expected_foreign_keys;
DROP TEMPORARY TABLE itinerary_collaboration_expected_indexes;
DROP TEMPORARY TABLE itinerary_collaboration_expected_columns;
DROP TEMPORARY TABLE itinerary_collaboration_expected_tables;
