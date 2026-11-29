-- 默认只检查；设置 @apply_itinerary_execution_migration = 1 后创建缺失表。
-- 发现结构偏差时停止，绝不覆盖或删除现有记录。
SET @execution_exists = (SELECT COUNT(*) FROM information_schema.tables
    WHERE table_schema = DATABASE() AND table_name = 'itinerary_execution_record');
SET @execution_columns = (SELECT GROUP_CONCAT(CONCAT(column_name, ':', column_type, ':', is_nullable)
    ORDER BY ordinal_position) FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'itinerary_execution_record');
SET @execution_expected = 'id:bigint:NO,itinerary_id:bigint:NO,actor_member_id:bigint:NO,command_id:char(36):NO,request_hash:char(64):NO,planned_item_id:bigint:YES,place_name:varchar(200):NO,experience:varchar(2000):NO,visited_at:datetime(3):NO,expense_id:bigint:YES';
SET @execution_contract_count = (SELECT COUNT(*) FROM information_schema.table_constraints
    WHERE table_schema = DATABASE() AND table_name = 'itinerary_execution_record' AND enforced = 'YES'
      AND constraint_name IN ('PRIMARY','uk_itinerary_execution_command','uk_itinerary_execution_expense',
        'fk_execution_itinerary','fk_execution_actor','fk_execution_item','fk_execution_expense','chk_execution_request_hash'));
SET @execution_constraint_total = (SELECT COUNT(*) FROM information_schema.table_constraints
    WHERE table_schema = DATABASE() AND table_name = 'itinerary_execution_record');
SET @execution_table_contract = (SELECT COUNT(*) FROM information_schema.tables
    WHERE table_schema = DATABASE() AND table_name = 'itinerary_execution_record'
      AND table_type = 'BASE TABLE' AND engine = 'InnoDB' AND table_collation = 'utf8mb4_unicode_ci');
SET @execution_collations = (SELECT COUNT(*) FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'itinerary_execution_record'
      AND ((column_name IN ('command_id','request_hash') AND collation_name = 'ascii_bin')
        OR (column_name IN ('place_name','experience') AND collation_name = 'utf8mb4_unicode_ci')));
SET @execution_index_count = (SELECT COUNT(*) FROM (
    SELECT index_name, non_unique, GROUP_CONCAT(IF(sub_part IS NULL AND collation = 'A' AND is_visible = 'YES', column_name, '<invalid>') ORDER BY seq_in_index) AS columns_found
    FROM information_schema.statistics WHERE table_schema = DATABASE() AND table_name = 'itinerary_execution_record'
    GROUP BY index_name, non_unique
) indexes_found WHERE (index_name = 'PRIMARY' AND non_unique = 0 AND columns_found = 'id')
 OR (index_name = 'uk_itinerary_execution_command' AND non_unique = 0 AND columns_found = 'command_id')
 OR (index_name = 'uk_itinerary_execution_expense' AND non_unique = 0 AND columns_found = 'expense_id')
 OR (index_name = 'idx_itinerary_execution_itinerary_visit' AND non_unique = 1 AND columns_found = 'itinerary_id,visited_at,id'));
SET @execution_fk_count = (SELECT COUNT(*) FROM information_schema.key_column_usage
    WHERE table_schema = DATABASE() AND table_name = 'itinerary_execution_record'
      AND referenced_column_name = 'id' AND ((constraint_name = 'fk_execution_itinerary' AND column_name = 'itinerary_id' AND referenced_table_name = 'itinerary')
       OR (constraint_name = 'fk_execution_actor' AND column_name = 'actor_member_id' AND referenced_table_name = 'member')
       OR (constraint_name = 'fk_execution_item' AND column_name = 'planned_item_id' AND referenced_table_name = 'itinerary_item')
       OR (constraint_name = 'fk_execution_expense' AND column_name = 'expense_id' AND referenced_table_name = 'itinerary_expense')));
SET @execution_fk_actions = (SELECT COUNT(*) FROM information_schema.referential_constraints
    WHERE constraint_schema = DATABASE() AND table_name = 'itinerary_execution_record'
      AND constraint_name IN ('fk_execution_itinerary','fk_execution_actor','fk_execution_item','fk_execution_expense')
      AND update_rule = 'RESTRICT' AND delete_rule = 'RESTRICT');
SET @execution_check = (SELECT COUNT(*) FROM information_schema.check_constraints
    WHERE constraint_schema = DATABASE() AND constraint_name = 'chk_execution_request_hash'
      AND BINARY REGEXP_REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(check_clause, '_ascii', ''), '_utf8mb4', ''), '_utf8mb3', ''), CHAR(92), ''),
            '[[:space:]()`'']', '') = BINARY 'regexp_likerequest_hash,^[0-9a-f]{64}$'
      AND CAST(REGEXP_SUBSTR(REPLACE(check_clause, CONCAT(CHAR(92), CHAR(39)), CHAR(39)), '''[^'']*''', 1, 1) AS CHAR CHARACTER SET utf8mb4) COLLATE utf8mb4_bin
          = CONVERT(QUOTE('^[0-9a-f]{64}$') USING utf8mb4) COLLATE utf8mb4_bin);
SET @execution_drift = @execution_exists = 1 AND (@execution_columns <> @execution_expected
    OR @execution_contract_count <> 8 OR @execution_constraint_total <> 8 OR @execution_table_contract <> 1
    OR @execution_collations <> 4 OR @execution_index_count <> 4 OR @execution_fk_count <> 4
    OR @execution_fk_actions <> 4 OR @execution_check <> 1);
SELECT @execution_exists = 0 AS missing_table_count,
       @execution_drift AS schema_drift_count, @execution_contract_count AS matching_constraints,
       @execution_index_count AS matching_indexes, @execution_fk_count AS matching_foreign_keys,
       @execution_fk_actions AS matching_foreign_key_actions, @execution_check AS matching_check;

DELIMITER $$
DROP PROCEDURE IF EXISTS apply_itinerary_execution_schema$$
CREATE PROCEDURE apply_itinerary_execution_schema()
BEGIN
    IF COALESCE(@apply_itinerary_execution_migration, 0) = 1 THEN
        IF @execution_drift THEN
            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = '旅行执行表结构偏差，请人工核查；没有修改数据';
        END IF;
        CREATE TABLE IF NOT EXISTS itinerary_execution_record (
          id bigint NOT NULL,
          itinerary_id bigint NOT NULL,
          actor_member_id bigint NOT NULL,
          command_id char(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
          request_hash char(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
          planned_item_id bigint NULL,
          place_name varchar(200) COLLATE utf8mb4_unicode_ci NOT NULL,
          experience varchar(2000) COLLATE utf8mb4_unicode_ci NOT NULL,
          visited_at datetime(3) NOT NULL,
          expense_id bigint NULL,
          PRIMARY KEY (id),
          UNIQUE INDEX uk_itinerary_execution_command (command_id),
          UNIQUE INDEX uk_itinerary_execution_expense (expense_id),
          INDEX idx_itinerary_execution_itinerary_visit (itinerary_id, visited_at, id),
          CONSTRAINT fk_execution_itinerary FOREIGN KEY (itinerary_id) REFERENCES itinerary (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
          CONSTRAINT fk_execution_actor FOREIGN KEY (actor_member_id) REFERENCES member (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
          CONSTRAINT fk_execution_item FOREIGN KEY (planned_item_id) REFERENCES itinerary_item (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
          CONSTRAINT fk_execution_expense FOREIGN KEY (expense_id) REFERENCES itinerary_expense (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
          CONSTRAINT chk_execution_request_hash CHECK (request_hash REGEXP '^[0-9a-f]{64}$')
        ) ENGINE=InnoDB DEFAULT CHARACTER SET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
    END IF;
END$$
CALL apply_itinerary_execution_schema()$$
DROP PROCEDURE apply_itinerary_execution_schema$$
DELIMITER ;
