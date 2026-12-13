-- 默认只统计差异。历史复制命令没有来源公开编号，不从副本推断。
DELIMITER $$
DROP PROCEDURE IF EXISTS apply_itinerary_copy_source_schema$$
CREATE PROCEDURE apply_itinerary_copy_source_schema()
BEGIN
    DECLARE missing_table INT DEFAULT 0;
    DECLARE differences INT DEFAULT 0;
    IF COALESCE(@apply_itinerary_copy_source_migration,0)=1 THEN
        CREATE TABLE IF NOT EXISTS itinerary_copy_source (
            command_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
            public_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
            PRIMARY KEY (command_id),
            CONSTRAINT fk_itinerary_copy_source_command FOREIGN KEY (command_id)
                REFERENCES itinerary_command (command_id) ON DELETE CASCADE ON UPDATE RESTRICT
        ) ENGINE=InnoDB DEFAULT CHARACTER SET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='行程复制命令的来源公开版本';
    END IF;
    SELECT 1-COUNT(*) INTO missing_table FROM information_schema.tables
      WHERE table_schema=DATABASE() AND table_name='itinerary_copy_source';
    IF missing_table=0 THEN
        SELECT
          (SELECT COUNT(*) <> 1 FROM information_schema.tables WHERE table_schema=DATABASE()
             AND table_name='itinerary_copy_source' AND table_type='BASE TABLE' AND engine='InnoDB') +
          (SELECT 2+COUNT(*)-2*COALESCE(SUM(is_nullable='NO' AND column_default IS NULL
             AND column_name IN ('command_id','public_id') AND column_type='char(36)'
             AND collation_name='ascii_bin' AND extra=''),0)
             FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='itinerary_copy_source') +
          (SELECT 1+COUNT(*)-2*COALESCE(SUM(index_name='PRIMARY' AND column_name='command_id'
             AND non_unique=0 AND seq_in_index=1 AND sub_part IS NULL),0)
             FROM information_schema.statistics WHERE table_schema=DATABASE() AND table_name='itinerary_copy_source') +
          (SELECT 1+COUNT(*)-2*COALESCE(SUM(f.constraint_name='fk_itinerary_copy_source_command'
             AND f.delete_rule='CASCADE' AND f.update_rule='RESTRICT' AND k.column_name='command_id'
             AND k.referenced_table_schema=DATABASE() AND k.referenced_table_name='itinerary_command'
             AND k.referenced_column_name='command_id'),0)
             FROM information_schema.referential_constraints f JOIN information_schema.key_column_usage k
               ON k.constraint_schema=f.constraint_schema AND k.constraint_name=f.constraint_name AND k.table_name=f.table_name
             WHERE f.constraint_schema=DATABASE() AND f.table_name='itinerary_copy_source') +
          (SELECT COUNT(*) FROM information_schema.table_constraints WHERE table_schema=DATABASE()
             AND table_name='itinerary_copy_source' AND constraint_type='CHECK')
          INTO differences;
    END IF;
    SELECT 'missing_table_count' AS metric, missing_table AS value
    UNION ALL SELECT 'schema_difference_count', differences;
    IF COALESCE(@apply_itinerary_copy_source_migration,0)=1 AND (missing_table<>0 OR differences<>0) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Unexpected copy source schema';
    END IF;
END$$
CALL apply_itinerary_copy_source_schema()$$
DROP PROCEDURE apply_itinerary_copy_source_schema$$
DELIMITER ;
