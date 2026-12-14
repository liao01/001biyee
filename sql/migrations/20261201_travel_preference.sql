-- 默认为 dry-run；只创建缺失表，发现漂移时不覆盖既有偏好。
DELIMITER $$
DROP PROCEDURE IF EXISTS apply_travel_preference_migration$$
CREATE PROCEDURE apply_travel_preference_migration()
BEGIN
    DECLARE missing_table INT DEFAULT 0;
    DECLARE difference_count INT DEFAULT 0;
    IF COALESCE(@apply_travel_preference_migration, 0) = 1 THEN
        CREATE TABLE IF NOT EXISTS travel_preference (
            member_id BIGINT NOT NULL,
            preference_json JSON NOT NULL,
            PRIMARY KEY (member_id),
            CONSTRAINT fk_travel_preference_member FOREIGN KEY (member_id)
                REFERENCES member (id) ON DELETE CASCADE ON UPDATE RESTRICT,
            CONSTRAINT chk_travel_preference_object CHECK (JSON_TYPE(preference_json) = 'OBJECT')
        ) ENGINE = InnoDB DEFAULT CHARACTER SET = utf8mb4 COLLATE = utf8mb4_unicode_ci
          COMMENT = '会员明确选择的旅行偏好';
    END IF;
    SELECT 1 - COUNT(*) INTO missing_table FROM information_schema.tables
      WHERE table_schema = DATABASE() AND table_name = 'travel_preference';
    IF missing_table = 0 THEN
        SELECT
          (SELECT COUNT(*) <> 1 FROM information_schema.tables WHERE table_schema=DATABASE()
             AND table_name='travel_preference' AND table_type='BASE TABLE' AND engine='InnoDB') +
          (SELECT 2 + COUNT(*) - 2 * COALESCE(SUM(is_nullable='NO' AND column_default IS NULL AND
             ((column_name='member_id' AND column_type='bigint') OR
              (column_name='preference_json' AND column_type='json'))), 0)
             FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='travel_preference') +
          (SELECT 1 + COUNT(*) - 2 * COALESCE(SUM(index_name='PRIMARY' AND column_name='member_id'
              AND non_unique=0 AND seq_in_index=1 AND sub_part IS NULL),0)
             FROM information_schema.statistics WHERE table_schema=DATABASE() AND table_name='travel_preference') +
          (SELECT 1 + COUNT(*) - 2 * COALESCE(SUM(f.constraint_name='fk_travel_preference_member'
              AND f.delete_rule='CASCADE' AND f.update_rule='RESTRICT' AND k.column_name='member_id'
              AND k.referenced_table_schema=DATABASE() AND k.referenced_table_name='member'
              AND k.referenced_column_name='id'),0)
             FROM information_schema.referential_constraints f JOIN information_schema.key_column_usage k
               ON k.constraint_schema=f.constraint_schema AND k.constraint_name=f.constraint_name AND k.table_name=f.table_name
             WHERE f.constraint_schema=DATABASE() AND f.table_name='travel_preference') +
          (SELECT 1 + COUNT(*) - 2 * COALESCE(SUM(t.constraint_name='chk_travel_preference_object' AND t.enforced='YES'
              AND REGEXP_LIKE(REPLACE(REPLACE(REPLACE(REPLACE(c.check_clause,'`',''),'_utf8mb4',''),'_latin1',''),CHAR(92),''),
                "^[[:space:]]*[(]*[[:space:]]*[jJ][sS][oO][nN]_[tT][yY][pP][eE][[:space:]]*[(][[:space:]]*preference_json[[:space:]]*[)][[:space:]]*=[[:space:]]*'OBJECT'[[:space:]]*[)]*[[:space:]]*$", 'c')),0)
             FROM information_schema.table_constraints t JOIN information_schema.check_constraints c
               ON c.constraint_schema=t.constraint_schema AND c.constraint_name=t.constraint_name
             WHERE t.constraint_schema=DATABASE() AND t.table_name='travel_preference' AND t.constraint_type='CHECK')
          INTO difference_count;
    END IF;
    SELECT 'missing_table_count' AS metric, missing_table AS value
    UNION ALL SELECT 'schema_difference_count', difference_count;
    IF COALESCE(@apply_travel_preference_migration,0)=1 AND (missing_table<>0 OR difference_count<>0) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Unexpected travel preference schema';
    END IF;
END$$
CALL apply_travel_preference_migration()$$
DROP PROCEDURE apply_travel_preference_migration$$
DELIMITER ;
