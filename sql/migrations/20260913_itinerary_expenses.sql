-- 行程费用、成员份额与幂等命令的结构迁移。
-- 默认 dry-run。显式 apply 仅创建缺失表或重建未写入费用事实的漂移表。

DROP TEMPORARY TABLE IF EXISTS itinerary_expense_schema_contract;
CREATE TEMPORARY TABLE itinerary_expense_schema_contract AS
    SELECT 'itinerary_expense' AS table_name,
        'id:bigint:NO,itinerary_id:bigint:NO,replaces_expense_id:bigint:YES,expense_type:varchar(16):NO,category:varchar(16):NO,visibility:varchar(16):NO,description:varchar(200):NO,amount:decimal(14,2):NO,currency:char(3):NO,paid_by_member_id:bigint:NO,created_at:datetime(3):NO' AS columns_expected,
        'PRIMARY,fk_itinerary_expense_itinerary,fk_itinerary_expense_payer,fk_itinerary_expense_predecessor,chk_itinerary_expense_type,chk_itinerary_expense_category,chk_itinerary_expense_visibility,chk_itinerary_expense_amount,chk_itinerary_expense_currency,uk_itinerary_expense_predecessor,uk_itinerary_expense_identity' AS constraints_expected,
        'idx_itinerary_expense_itinerary_created,idx_itinerary_expense_payer' AS indexes_expected
    UNION ALL SELECT 'itinerary_expense_share',
        'expense_id:bigint:NO,member_id:bigint:NO,share_amount:decimal(14,2):NO',
        'PRIMARY,fk_itinerary_expense_share_expense,fk_itinerary_expense_share_member,chk_itinerary_expense_share_amount',
        'idx_itinerary_expense_share_member'
    UNION ALL SELECT 'itinerary_expense_command',
        'command_id:char(36):NO,itinerary_id:bigint:NO,actor_member_id:bigint:NO,operation:varchar(16):NO,request_hash:char(64):NO,result_expense_id:bigint:YES,created_at:datetime(3):NO',
        'PRIMARY,fk_itinerary_expense_command_itinerary,fk_itinerary_expense_command_actor,fk_itinerary_expense_command_result,chk_itinerary_expense_command_operation,chk_itinerary_expense_command_hash',
        'idx_itinerary_expense_command_itinerary,idx_itinerary_expense_command_actor';

DROP TEMPORARY TABLE IF EXISTS itinerary_expense_check_contract;
CREATE TEMPORARY TABLE itinerary_expense_check_contract AS
    SELECT 'itinerary_expense' AS table_name, 'chk_itinerary_expense_type' AS constraint_name,
        'expense_typeinESTIMATED,ACTUAL' AS expression_expected
    UNION ALL SELECT 'itinerary_expense', 'chk_itinerary_expense_category',
        'categoryinTRANSPORT,LODGING,FOOD,ACTIVITY,SHOPPING,OTHER'
    UNION ALL SELECT 'itinerary_expense', 'chk_itinerary_expense_visibility', 'visibilityinPERSONAL,SHARED'
    UNION ALL SELECT 'itinerary_expense', 'chk_itinerary_expense_amount', 'amount>=0'
    UNION ALL SELECT 'itinerary_expense', 'chk_itinerary_expense_currency', 'regexp_likecurrency,^[A-Z]{3}$'
    UNION ALL SELECT 'itinerary_expense_share', 'chk_itinerary_expense_share_amount', 'share_amount>=0'
    UNION ALL SELECT 'itinerary_expense_command', 'chk_itinerary_expense_command_operation', 'operationinCREATE,CORRECT'
    UNION ALL SELECT 'itinerary_expense_command', 'chk_itinerary_expense_command_hash', 'regexp_likerequest_hash,^[0-9a-f]{64}$';

DROP TEMPORARY TABLE IF EXISTS itinerary_expense_check_literals;
CREATE TEMPORARY TABLE itinerary_expense_check_literals AS
    SELECT 'chk_itinerary_expense_type' AS constraint_name, CONCAT_WS('|', QUOTE('ESTIMATED'), QUOTE('ACTUAL')) AS literals
    UNION ALL SELECT 'chk_itinerary_expense_category', CONCAT_WS('|', QUOTE('TRANSPORT'), QUOTE('LODGING'), QUOTE('FOOD'), QUOTE('ACTIVITY'), QUOTE('SHOPPING'), QUOTE('OTHER'))
    UNION ALL SELECT 'chk_itinerary_expense_visibility', CONCAT_WS('|', QUOTE('PERSONAL'), QUOTE('SHARED'))
    UNION ALL SELECT 'chk_itinerary_expense_amount', ''
    UNION ALL SELECT 'chk_itinerary_expense_currency', QUOTE('^[A-Z]{3}$')
    UNION ALL SELECT 'chk_itinerary_expense_share_amount', ''
    UNION ALL SELECT 'chk_itinerary_expense_command_operation', CONCAT_WS('|', QUOTE('CREATE'), QUOTE('CORRECT'))
    UNION ALL SELECT 'chk_itinerary_expense_command_hash', QUOTE('^[0-9a-f]{64}$');

DROP TEMPORARY TABLE IF EXISTS itinerary_expense_index_contract;
CREATE TEMPORARY TABLE itinerary_expense_index_contract AS
    SELECT 'itinerary_expense' AS table_name, 'PRIMARY' AS index_name, 0 AS non_unique, 'id' AS columns_expected
    UNION ALL SELECT 'itinerary_expense', 'uk_itinerary_expense_predecessor', 0, 'replaces_expense_id'
    UNION ALL SELECT 'itinerary_expense', 'uk_itinerary_expense_identity', 0, 'id,itinerary_id,paid_by_member_id'
    UNION ALL SELECT 'itinerary_expense', 'idx_itinerary_expense_itinerary_created', 1, 'itinerary_id,created_at,id'
    UNION ALL SELECT 'itinerary_expense', 'idx_itinerary_expense_payer', 1, 'paid_by_member_id,itinerary_id'
    UNION ALL SELECT 'itinerary_expense_share', 'PRIMARY', 0, 'expense_id,member_id'
    UNION ALL SELECT 'itinerary_expense_share', 'idx_itinerary_expense_share_member', 1, 'member_id'
    UNION ALL SELECT 'itinerary_expense_command', 'PRIMARY', 0, 'command_id'
    UNION ALL SELECT 'itinerary_expense_command', 'idx_itinerary_expense_command_itinerary', 1, 'itinerary_id'
    UNION ALL SELECT 'itinerary_expense_command', 'idx_itinerary_expense_command_actor', 1, 'actor_member_id';

DROP TEMPORARY TABLE IF EXISTS itinerary_expense_fk_contract;
CREATE TEMPORARY TABLE itinerary_expense_fk_contract AS
    SELECT 'itinerary_expense' AS table_name, 'fk_itinerary_expense_itinerary' AS constraint_name,
        'itinerary_id' AS columns_expected, 'itinerary' AS referenced_table, 'id' AS referenced_columns,
        'NO ACTION' AS update_rule, 'NO ACTION' AS delete_rule
    UNION ALL SELECT 'itinerary_expense', 'fk_itinerary_expense_payer', 'paid_by_member_id', 'member', 'id', 'NO ACTION', 'NO ACTION'
    UNION ALL SELECT 'itinerary_expense', 'fk_itinerary_expense_predecessor', 'replaces_expense_id,itinerary_id,paid_by_member_id', 'itinerary_expense', 'id,itinerary_id,paid_by_member_id', 'NO ACTION', 'NO ACTION'
    UNION ALL SELECT 'itinerary_expense_share', 'fk_itinerary_expense_share_expense', 'expense_id', 'itinerary_expense', 'id', 'NO ACTION', 'CASCADE'
    UNION ALL SELECT 'itinerary_expense_share', 'fk_itinerary_expense_share_member', 'member_id', 'member', 'id', 'NO ACTION', 'NO ACTION'
    UNION ALL SELECT 'itinerary_expense_command', 'fk_itinerary_expense_command_itinerary', 'itinerary_id', 'itinerary', 'id', 'NO ACTION', 'NO ACTION'
    UNION ALL SELECT 'itinerary_expense_command', 'fk_itinerary_expense_command_actor', 'actor_member_id', 'member', 'id', 'NO ACTION', 'NO ACTION'
    UNION ALL SELECT 'itinerary_expense_command', 'fk_itinerary_expense_command_result', 'result_expense_id,itinerary_id,actor_member_id', 'itinerary_expense', 'id,itinerary_id,paid_by_member_id', 'NO ACTION', 'NO ACTION';

DROP TEMPORARY TABLE IF EXISTS itinerary_expense_schema_before;
CREATE TEMPORARY TABLE itinerary_expense_schema_before AS
    SELECT expected.table_name, actual.table_name IS NULL AS missing,
        actual.table_name IS NOT NULL AND (
            actual.table_type <> 'BASE TABLE' OR actual.engine <> 'InnoDB'
            OR expected.columns_expected <> COALESCE((
                SELECT GROUP_CONCAT(CONCAT(column_name, ':', column_type, ':', is_nullable) ORDER BY ordinal_position)
                FROM information_schema.columns
                WHERE table_schema = DATABASE() AND table_name = expected.table_name
            ), '')
            OR 0 <> (
                SELECT COUNT(*) FROM information_schema.table_constraints
                WHERE table_schema = DATABASE() AND table_name = expected.table_name
                  AND FIND_IN_SET(constraint_name, expected.constraints_expected) = 0
            )
            OR 1 + CHAR_LENGTH(expected.constraints_expected) - CHAR_LENGTH(REPLACE(expected.constraints_expected, ',', ''))
                <> (SELECT COUNT(*) FROM information_schema.table_constraints
                    WHERE table_schema = DATABASE() AND table_name = expected.table_name AND enforced = 'YES')
            OR 1 + CHAR_LENGTH(expected.indexes_expected) - CHAR_LENGTH(REPLACE(expected.indexes_expected, ',', ''))
                <> (SELECT COUNT(DISTINCT index_name) FROM information_schema.statistics
                    WHERE table_schema = DATABASE() AND table_name = expected.table_name AND is_visible = 'YES'
                        AND FIND_IN_SET(index_name, expected.indexes_expected) > 0)
            OR EXISTS (
                SELECT 1 FROM information_schema.columns c
                WHERE c.table_schema = DATABASE() AND c.table_name = expected.table_name
                  AND c.character_set_name IS NOT NULL
                  AND (c.character_set_name <> IF(c.column_name = 'description', 'utf8mb4', 'ascii')
                    OR c.collation_name <> IF(c.column_name = 'description', 'utf8mb4_unicode_ci', 'ascii_bin'))
            )
            OR EXISTS (
                SELECT 1 FROM itinerary_expense_index_contract i
                WHERE i.table_name = expected.table_name AND (
                    i.columns_expected <> COALESCE((
                        SELECT GROUP_CONCAT(
                            IF(s.sub_part IS NULL AND s.collation = 'A', s.column_name, '<invalid>')
                            ORDER BY s.seq_in_index SEPARATOR ','
                        )
                        FROM information_schema.statistics s
                        WHERE s.table_schema = DATABASE() AND s.table_name = i.table_name
                          AND s.index_name = i.index_name AND s.non_unique = i.non_unique
                          AND s.is_visible = 'YES'
                    ), '')
                )
            )
            OR EXISTS (
                SELECT 1 FROM itinerary_expense_fk_contract f
                WHERE f.table_name = expected.table_name AND NOT EXISTS (
                    SELECT 1 FROM information_schema.referential_constraints rc
                    JOIN information_schema.key_column_usage k
                      ON k.constraint_schema = rc.constraint_schema AND k.table_name = rc.table_name
                     AND k.constraint_name = rc.constraint_name
                    WHERE rc.constraint_schema = DATABASE() AND rc.table_name = f.table_name
                      AND rc.constraint_name = f.constraint_name AND rc.referenced_table_name = f.referenced_table
                      AND rc.update_rule = f.update_rule AND rc.delete_rule = f.delete_rule
                    GROUP BY rc.constraint_name
                    HAVING GROUP_CONCAT(k.column_name ORDER BY k.ordinal_position SEPARATOR ',') = f.columns_expected
                       AND GROUP_CONCAT(k.referenced_column_name ORDER BY k.ordinal_position SEPARATOR ',') = f.referenced_columns
                )
            )
            OR EXISTS (
                SELECT 1 FROM itinerary_expense_check_contract check_expected
                LEFT JOIN information_schema.check_constraints actual_check
                  ON actual_check.constraint_schema = DATABASE()
                 AND actual_check.constraint_name = check_expected.constraint_name
                JOIN itinerary_expense_check_literals literal_expected
                  ON literal_expected.constraint_name = check_expected.constraint_name
                WHERE check_expected.table_name = expected.table_name
                  AND (actual_check.constraint_name IS NULL
                    OR CAST(CONCAT_WS('|',
                        REGEXP_SUBSTR(CONVERT(REPLACE(actual_check.check_clause, CONCAT(CHAR(92), CHAR(39)), CHAR(39)) USING utf8mb4), '''[^'']*''', 1, 1),
                        REGEXP_SUBSTR(CONVERT(REPLACE(actual_check.check_clause, CONCAT(CHAR(92), CHAR(39)), CHAR(39)) USING utf8mb4), '''[^'']*''', 1, 2),
                        REGEXP_SUBSTR(CONVERT(REPLACE(actual_check.check_clause, CONCAT(CHAR(92), CHAR(39)), CHAR(39)) USING utf8mb4), '''[^'']*''', 1, 3),
                        REGEXP_SUBSTR(CONVERT(REPLACE(actual_check.check_clause, CONCAT(CHAR(92), CHAR(39)), CHAR(39)) USING utf8mb4), '''[^'']*''', 1, 4),
                        REGEXP_SUBSTR(CONVERT(REPLACE(actual_check.check_clause, CONCAT(CHAR(92), CHAR(39)), CHAR(39)) USING utf8mb4), '''[^'']*''', 1, 5),
                        REGEXP_SUBSTR(CONVERT(REPLACE(actual_check.check_clause, CONCAT(CHAR(92), CHAR(39)), CHAR(39)) USING utf8mb4), '''[^'']*''', 1, 6)
                    ) AS CHAR CHARACTER SET utf8mb4) COLLATE utf8mb4_bin
                      <> CONVERT(literal_expected.literals USING utf8mb4) COLLATE utf8mb4_bin
                    OR BINARY REGEXP_REPLACE(
                        REPLACE(REPLACE(REPLACE(REPLACE(actual_check.check_clause, '_ascii', ''), '_utf8mb4', ''), '_utf8mb3', ''), CHAR(92), ''),
                        '[[:space:]()`'']', ''
                    ) <> BINARY check_expected.expression_expected)
            )
        ) AS drift
    FROM itinerary_expense_schema_contract expected
    LEFT JOIN information_schema.tables actual
      ON actual.table_schema = DATABASE() AND actual.table_name = expected.table_name;

SET @itinerary_expense_apply_error = NULL;
DELIMITER $$
DROP PROCEDURE IF EXISTS apply_itinerary_expense_schema$$
CREATE PROCEDURE apply_itinerary_expense_schema()
migration: BEGIN
    DECLARE changed INT DEFAULT 0;
    DECLARE has_rows BOOLEAN DEFAULT FALSE;
    DECLARE quarantine_list TEXT DEFAULT NULL;
    DECLARE restore_list TEXT DEFAULT NULL;
    DECLARE EXIT HANDLER FOR SQLEXCEPTION
        GET DIAGNOSTICS CONDITION 1 @itinerary_expense_apply_error = MESSAGE_TEXT;

    IF COALESCE(@apply_itinerary_expenses_migration, 0) <> 1 THEN
        LEAVE migration;
    END IF;

    SELECT COUNT(*) INTO changed FROM itinerary_expense_schema_before WHERE drift;
    IF changed > 0 THEN
        -- 先把现有表原子改名隔离，再在隔离表上检查是否有数据：检查与删除之间的新写入无法落到这些表上。
        -- 有数据时改回原名并停止；若中途意外失败，数据保留在 *__drift 表中，可人工改回。
        SELECT GROUP_CONCAT(CONCAT(table_name, ' TO ', table_name, '__drift') ORDER BY table_name),
               GROUP_CONCAT(CONCAT(table_name, '__drift TO ', table_name) ORDER BY table_name)
          INTO quarantine_list, restore_list
          FROM information_schema.tables
         WHERE table_schema = DATABASE()
           AND table_name IN ('itinerary_expense', 'itinerary_expense_share', 'itinerary_expense_command');
        IF quarantine_list IS NOT NULL THEN
            SET @itinerary_expense_ddl = CONCAT('RENAME TABLE ', quarantine_list);
            PREPARE itinerary_expense_stmt FROM @itinerary_expense_ddl;
            EXECUTE itinerary_expense_stmt;
            DEALLOCATE PREPARE itinerary_expense_stmt;
            IF EXISTS (SELECT 1 FROM information_schema.tables
                       WHERE table_schema = DATABASE() AND table_name = 'itinerary_expense__drift') THEN
                SET has_rows = EXISTS (SELECT 1 FROM itinerary_expense__drift);
            END IF;
            IF NOT has_rows AND EXISTS (SELECT 1 FROM information_schema.tables
                       WHERE table_schema = DATABASE() AND table_name = 'itinerary_expense_share__drift') THEN
                SET has_rows = EXISTS (SELECT 1 FROM itinerary_expense_share__drift);
            END IF;
            IF NOT has_rows AND EXISTS (SELECT 1 FROM information_schema.tables
                       WHERE table_schema = DATABASE() AND table_name = 'itinerary_expense_command__drift') THEN
                SET has_rows = EXISTS (SELECT 1 FROM itinerary_expense_command__drift);
            END IF;
            IF has_rows THEN
                SET @itinerary_expense_ddl = CONCAT('RENAME TABLE ', restore_list);
                PREPARE itinerary_expense_stmt FROM @itinerary_expense_ddl;
                EXECUTE itinerary_expense_stmt;
                DEALLOCATE PREPARE itinerary_expense_stmt;
                SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'non-empty itinerary expense schema has drift; review before migrating';
            END IF;
            DROP TABLE IF EXISTS itinerary_expense_command__drift;
            DROP TABLE IF EXISTS itinerary_expense_share__drift;
            DROP TABLE IF EXISTS itinerary_expense__drift;
        END IF;
    END IF;

    CREATE TABLE IF NOT EXISTS itinerary_expense (
        id BIGINT NOT NULL,
        itinerary_id BIGINT NOT NULL,
        replaces_expense_id BIGINT NULL,
        expense_type VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
        category VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
        visibility VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
        description VARCHAR(200) NOT NULL,
        amount DECIMAL(14,2) NOT NULL,
        currency CHAR(3) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
        paid_by_member_id BIGINT NOT NULL,
        created_at DATETIME(3) NOT NULL,
        PRIMARY KEY (id),
        UNIQUE INDEX uk_itinerary_expense_predecessor (replaces_expense_id),
        UNIQUE INDEX uk_itinerary_expense_identity (id, itinerary_id, paid_by_member_id),
        INDEX idx_itinerary_expense_itinerary_created (itinerary_id, created_at, id),
        INDEX idx_itinerary_expense_payer (paid_by_member_id, itinerary_id),
        CONSTRAINT fk_itinerary_expense_itinerary FOREIGN KEY (itinerary_id) REFERENCES itinerary (id),
        CONSTRAINT fk_itinerary_expense_payer FOREIGN KEY (paid_by_member_id) REFERENCES member (id),
        CONSTRAINT fk_itinerary_expense_predecessor FOREIGN KEY (replaces_expense_id, itinerary_id, paid_by_member_id)
            REFERENCES itinerary_expense (id, itinerary_id, paid_by_member_id),
        CONSTRAINT chk_itinerary_expense_type CHECK (expense_type IN ('ESTIMATED', 'ACTUAL')),
        CONSTRAINT chk_itinerary_expense_category CHECK (category IN ('TRANSPORT', 'LODGING', 'FOOD', 'ACTIVITY', 'SHOPPING', 'OTHER')),
        CONSTRAINT chk_itinerary_expense_visibility CHECK (visibility IN ('PERSONAL', 'SHARED')),
        CONSTRAINT chk_itinerary_expense_amount CHECK (amount >= 0),
        CONSTRAINT chk_itinerary_expense_currency CHECK (currency REGEXP '^[A-Z]{3}$')
    ) ENGINE = InnoDB DEFAULT CHARACTER SET = utf8mb4 COLLATE = utf8mb4_unicode_ci
      COMMENT = '不可覆盖的行程费用及更正链';

    CREATE TABLE IF NOT EXISTS itinerary_expense_share (
        expense_id BIGINT NOT NULL,
        member_id BIGINT NOT NULL,
        share_amount DECIMAL(14,2) NOT NULL,
        PRIMARY KEY (expense_id, member_id),
        INDEX idx_itinerary_expense_share_member (member_id),
        CONSTRAINT fk_itinerary_expense_share_expense FOREIGN KEY (expense_id)
            REFERENCES itinerary_expense (id) ON DELETE CASCADE,
        CONSTRAINT fk_itinerary_expense_share_member FOREIGN KEY (member_id) REFERENCES member (id),
        CONSTRAINT chk_itinerary_expense_share_amount CHECK (share_amount >= 0)
    ) ENGINE = InnoDB DEFAULT CHARACTER SET = utf8mb4 COLLATE = utf8mb4_unicode_ci
      COMMENT = '共同费用的不可变成员份额';

    CREATE TABLE IF NOT EXISTS itinerary_expense_command (
        command_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
        itinerary_id BIGINT NOT NULL,
        actor_member_id BIGINT NOT NULL,
        operation VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
        request_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
        result_expense_id BIGINT NULL,
        created_at DATETIME(3) NOT NULL,
        PRIMARY KEY (command_id),
        INDEX idx_itinerary_expense_command_itinerary (itinerary_id),
        INDEX idx_itinerary_expense_command_actor (actor_member_id),
        CONSTRAINT fk_itinerary_expense_command_itinerary FOREIGN KEY (itinerary_id) REFERENCES itinerary (id),
        CONSTRAINT fk_itinerary_expense_command_actor FOREIGN KEY (actor_member_id) REFERENCES member (id),
        CONSTRAINT fk_itinerary_expense_command_result FOREIGN KEY (result_expense_id, itinerary_id, actor_member_id)
            REFERENCES itinerary_expense (id, itinerary_id, paid_by_member_id),
        CONSTRAINT chk_itinerary_expense_command_operation CHECK (operation IN ('CREATE', 'CORRECT')),
        CONSTRAINT chk_itinerary_expense_command_hash CHECK (request_hash REGEXP '^[0-9a-f]{64}$')
    ) ENGINE = InnoDB DEFAULT CHARACTER SET = utf8mb4 COLLATE = utf8mb4_unicode_ci
      COMMENT = '行程费用命令幂等结果';
END$$
CALL apply_itinerary_expense_schema()$$
DROP PROCEDURE apply_itinerary_expense_schema$$

DROP PROCEDURE IF EXISTS verify_itinerary_expense_schema$$
CREATE PROCEDURE verify_itinerary_expense_schema()
BEGIN
    IF @itinerary_expense_apply_error IS NOT NULL THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = @itinerary_expense_apply_error;
    END IF;
END$$
CALL verify_itinerary_expense_schema()$$
DROP PROCEDURE verify_itinerary_expense_schema$$
DELIMITER ;

SELECT 'missing_table_count' AS metric, COUNT(*) AS value
FROM itinerary_expense_schema_contract expected
LEFT JOIN information_schema.tables actual
    ON actual.table_schema = DATABASE() AND actual.table_name = expected.table_name
WHERE actual.table_name IS NULL;

SELECT 'schema_drift_before_count' AS metric, COUNT(*) AS value
FROM itinerary_expense_schema_before WHERE drift;

SELECT table_name, missing, drift FROM itinerary_expense_schema_before ORDER BY table_name;

DROP TEMPORARY TABLE itinerary_expense_schema_before;
DROP TEMPORARY TABLE itinerary_expense_fk_contract;
DROP TEMPORARY TABLE itinerary_expense_index_contract;
DROP TEMPORARY TABLE itinerary_expense_check_contract;
DROP TEMPORARY TABLE itinerary_expense_check_literals;
DROP TEMPORARY TABLE itinerary_expense_schema_contract;
