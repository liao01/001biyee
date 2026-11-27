-- 仅新增公开快照表，既有行程默认保持私有。
-- 默认 dry-run，显式设置 @apply_itinerary_publication_migration = 1 才执行创建。

DELIMITER $$

DROP PROCEDURE IF EXISTS apply_itinerary_publication_migration$$
CREATE PROCEDURE apply_itinerary_publication_migration()
BEGIN
    DECLARE apply_requested BOOLEAN DEFAULT COALESCE(@apply_itinerary_publication_migration, 0) = 1;
    DECLARE missing_table INT DEFAULT 0;
    DECLARE engine_difference INT DEFAULT 0;
    DECLARE column_difference INT DEFAULT 0;
    DECLARE index_difference INT DEFAULT 0;
    DECLARE foreign_key_difference INT DEFAULT 0;
    DECLARE check_difference INT DEFAULT 0;

    IF apply_requested THEN
        CREATE TABLE IF NOT EXISTS itinerary_publication (
            itinerary_id BIGINT NOT NULL,
            public_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
            published_at DATETIME(3) NOT NULL,
            public_plan JSON NOT NULL,
            PRIMARY KEY (itinerary_id),
            UNIQUE INDEX uk_itinerary_publication_public_id (public_id),
            CONSTRAINT fk_itinerary_publication_itinerary FOREIGN KEY (itinerary_id)
                REFERENCES itinerary (id) ON DELETE CASCADE ON UPDATE RESTRICT,
            CONSTRAINT chk_itinerary_publication_plan_object CHECK (JSON_TYPE(public_plan) = 'OBJECT')
        ) ENGINE = InnoDB DEFAULT CHARACTER SET = utf8mb4 COLLATE = utf8mb4_unicode_ci
          COMMENT = '负责人确认的行程公开快照';
    END IF;

    SELECT 1 - COUNT(*), COALESCE(SUM(IF(engine = 'InnoDB', 0, 1)), 0)
      INTO missing_table, engine_difference
      FROM information_schema.tables
     WHERE table_schema = DATABASE() AND table_name = 'itinerary_publication';

    SELECT 4 + COUNT(*) - 2 * COALESCE(SUM(
        is_nullable = 'NO' AND column_default IS NULL AND (
           (column_name = 'itinerary_id' AND column_type = 'bigint')
        OR (column_name = 'public_id' AND column_type = 'char(36)' AND collation_name = 'ascii_bin')
        OR (column_name = 'published_at' AND column_type = 'datetime(3)')
        OR (column_name = 'public_plan' AND column_type = 'json')
    )), 0) INTO column_difference
      FROM information_schema.columns
     WHERE table_schema = DATABASE() AND table_name = 'itinerary_publication';

    SELECT 2 + COUNT(*) - 2 * COALESCE(SUM(non_unique = 0 AND seq_in_index = 1 AND sub_part IS NULL AND (
           (index_name = 'PRIMARY' AND column_name = 'itinerary_id')
        OR (index_name = 'uk_itinerary_publication_public_id' AND column_name = 'public_id')
    )), 0) INTO index_difference
      FROM information_schema.statistics
     WHERE table_schema = DATABASE() AND table_name = 'itinerary_publication';

    SELECT 1 + COUNT(*) - 2 * COALESCE(SUM(
        f.constraint_name = 'fk_itinerary_publication_itinerary' AND f.delete_rule = 'CASCADE'
        AND f.update_rule = 'RESTRICT' AND k.column_name = 'itinerary_id'
        AND k.referenced_table_schema = DATABASE() AND k.referenced_table_name = 'itinerary'
        AND k.referenced_column_name = 'id'
    ), 0) INTO foreign_key_difference
      FROM information_schema.referential_constraints f
      JOIN information_schema.key_column_usage k
        ON k.constraint_schema = f.constraint_schema AND k.constraint_name = f.constraint_name
       AND k.table_name = f.table_name
     WHERE f.constraint_schema = DATABASE() AND f.table_name = 'itinerary_publication';

    SELECT 1 + COUNT(*) - 2 * COALESCE(SUM(
        t.constraint_name = 'chk_itinerary_publication_plan_object' AND t.enforced = 'YES'
        AND REGEXP_LIKE(
            REPLACE(REPLACE(REPLACE(REPLACE(c.check_clause, '`', ''), '_utf8mb4', ''), '_latin1', ''), CHAR(92), ''),
            "^[[:space:]]*[(]*[[:space:]]*[jJ][sS][oO][nN]_[tT][yY][pP][eE][[:space:]]*[(][[:space:]]*public_plan[[:space:]]*[)][[:space:]]*=[[:space:]]*'OBJECT'[[:space:]]*[)]*[[:space:]]*$",
            'c'
        )
    ), 0) INTO check_difference
      FROM information_schema.table_constraints t
      JOIN information_schema.check_constraints c
        ON c.constraint_schema = t.constraint_schema AND c.constraint_name = t.constraint_name
     WHERE t.constraint_schema = DATABASE() AND t.table_name = 'itinerary_publication'
       AND t.constraint_type = 'CHECK';

    SELECT 'missing_table_count' AS metric, missing_table AS value
    UNION ALL SELECT 'engine_difference_count', engine_difference
    UNION ALL SELECT 'column_difference_count', column_difference
    UNION ALL SELECT 'index_difference_count', index_difference
    UNION ALL SELECT 'foreign_key_difference_count', foreign_key_difference
    UNION ALL SELECT 'check_difference_count', check_difference;

    SET @itinerary_publication_schema_ok =
        missing_table + engine_difference + column_difference + index_difference
        + foreign_key_difference + check_difference = 0;
END$$

DELIMITER ;

CALL apply_itinerary_publication_migration();
DROP PROCEDURE apply_itinerary_publication_migration;

-- 先收尾临时过程，再在 apply 模式下将漂移报告为错误。
SET @itinerary_publication_schema_result = IF(
    COALESCE(@apply_itinerary_publication_migration, 0) = 1 AND NOT @itinerary_publication_schema_ok,
    'CALL `Unexpected itinerary publication schema`()',
    'DO 0'
);
PREPARE itinerary_publication_schema_result FROM @itinerary_publication_schema_result;
EXECUTE itinerary_publication_schema_result;
DEALLOCATE PREPARE itinerary_publication_schema_result;
