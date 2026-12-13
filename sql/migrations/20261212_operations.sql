-- 默认预检，拒绝覆盖已有结构。预检全部通过后才允许创建缺表。
DELIMITER $$
DROP PROCEDURE IF EXISTS apply_operations_schema$$
CREATE PROCEDURE apply_operations_schema()
BEGIN
    DECLARE missing_count INT DEFAULT 0;
    DECLARE difference_count INT DEFAULT 0;
    DECLARE applied BOOLEAN DEFAULT FALSE;
    inspect_schema: LOOP
      WITH expected AS (
        SELECT 'ai_call_metric' AS tbl,
               'id:bigint:NO:auto_increment|capability:varchar(24):NO:|model_name:varchar(80):NO:|template_version:varchar(80):NO:|elapsed_ms:bigint:NO:|outcome:varchar(24):NO:|cost:decimal(20,8):YES:|currency:char(3):YES:|recorded_at:datetime(3):NO:' AS cols,
               'idx_ai_recorded:1:1:recorded_at|PRIMARY:0:1:id' AS keys_expected
        UNION ALL
        SELECT 'operations_task' AS tbl,
               'id:char(36):NO:|task_type:varchar(32):NO:|active_key:varchar(32):YES:|state:varchar(24):NO:|attempts:int:NO:|version:bigint:NO:|failure_code:varchar(40):YES:|available_at:datetime(3):NO:|updated_at:datetime(3):NO:' AS cols,
               'idx_operations_updated:1:1:updated_at|idx_operations_updated:1:2:id|PRIMARY:0:1:id|uq_operations_active:0:1:active_key' AS keys_expected
        UNION ALL
        SELECT 'operations_command' AS tbl,
               'command_id:char(36):NO:|task_id:char(36):NO:|admin_id:bigint:NO:|expected_version:bigint:NO:|action:varchar(16):NO:|created_at:datetime(3):NO:' AS cols,
               'idx_operations_command_task:1:1:task_id|PRIMARY:0:1:command_id' AS keys_expected
      ), actual AS (
        SELECT table_name, GROUP_CONCAT(CONCAT_WS(':',column_name,column_type,is_nullable,extra)
                ORDER BY ordinal_position SEPARATOR '|') AS cols,
               SUM(column_default IS NOT NULL OR (collation_name IS NOT NULL AND collation_name <> 'ascii_bin')) AS unexpected
          FROM information_schema.columns WHERE table_schema = DATABASE()
          GROUP BY table_name
      ), indexes_found AS (
        SELECT table_name, GROUP_CONCAT(CONCAT_WS(':', index_name, non_unique, seq_in_index, column_name, sub_part)
               ORDER BY index_name, seq_in_index SEPARATOR '|') AS keys_found
          FROM information_schema.statistics WHERE table_schema=DATABASE() GROUP BY table_name
      )
      SELECT SUM(t.table_name IS NULL),
             SUM(t.table_name IS NOT NULL AND (
                 t.table_type <> 'BASE TABLE' OR t.engine <> 'InnoDB' OR t.table_collation <> 'ascii_bin'
                 OR NOT (BINARY e.cols <=> BINARY a.cols) OR a.unexpected <> 0
                 OR NOT (BINARY e.keys_expected <=> BINARY i.keys_found)
                 OR (SELECT COUNT(*) FROM information_schema.key_column_usage k
                       WHERE k.table_schema=DATABASE() AND k.table_name=e.tbl AND k.referenced_table_name IS NOT NULL)
                        <> (e.tbl='operations_command')
                 OR (e.tbl='operations_command' AND NOT EXISTS (
                       SELECT 1 FROM information_schema.key_column_usage k JOIN information_schema.referential_constraints r
                         ON r.constraint_schema=k.table_schema AND r.table_name=k.table_name AND r.constraint_name=k.constraint_name
                       WHERE k.table_schema=DATABASE() AND k.table_name=e.tbl AND k.column_name='task_id'
                         AND k.referenced_table_schema=DATABASE() AND k.referenced_table_name='operations_task'
                         AND k.referenced_column_name='id' AND r.delete_rule IN ('RESTRICT','NO ACTION')
                         AND r.update_rule IN ('RESTRICT','NO ACTION')))))
        INTO missing_count, difference_count
        FROM expected e LEFT JOIN information_schema.tables t ON t.table_schema=DATABASE() AND t.table_name=e.tbl
        LEFT JOIN actual a ON a.table_name=e.tbl LEFT JOIN indexes_found i ON i.table_name=e.tbl;
      IF COALESCE(@apply_operations_migration,0) <> 1 THEN LEAVE inspect_schema; END IF;
      IF difference_count <> 0 OR (applied AND missing_count <> 0) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Unexpected operations schema';
      END IF;
      IF missing_count=0 THEN LEAVE inspect_schema; END IF;
      CREATE TABLE IF NOT EXISTS ai_call_metric (
          id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
          capability VARCHAR(24) NOT NULL,
          model_name VARCHAR(80) NOT NULL,
          template_version VARCHAR(80) NOT NULL,
          elapsed_ms BIGINT NOT NULL,
          outcome VARCHAR(24) NOT NULL,
          cost DECIMAL(20,8) NULL,
          currency CHAR(3) NULL,
          recorded_at DATETIME(3) NOT NULL,
          INDEX idx_ai_recorded(recorded_at)
      ) ENGINE=InnoDB DEFAULT CHARACTER SET ascii COLLATE ascii_bin;

      CREATE TABLE IF NOT EXISTS operations_task (
          id CHAR(36) NOT NULL PRIMARY KEY,
          task_type VARCHAR(32) NOT NULL,
          active_key VARCHAR(32) NULL,
          state VARCHAR(24) NOT NULL,
          attempts INT NOT NULL,
          version BIGINT NOT NULL,
          failure_code VARCHAR(40) NULL,
          available_at DATETIME(3) NOT NULL,
          updated_at DATETIME(3) NOT NULL,
          UNIQUE KEY uq_operations_active(active_key),
          INDEX idx_operations_updated(updated_at, id)
      ) ENGINE=InnoDB DEFAULT CHARACTER SET ascii COLLATE ascii_bin;

      CREATE TABLE IF NOT EXISTS operations_command (
          command_id CHAR(36) NOT NULL PRIMARY KEY,
          task_id CHAR(36) NOT NULL,
          admin_id BIGINT NOT NULL,
          expected_version BIGINT NOT NULL,
          action VARCHAR(16) NOT NULL,
          created_at DATETIME(3) NOT NULL,
          INDEX idx_operations_command_task(task_id),
          CONSTRAINT fk_operations_task FOREIGN KEY (task_id) REFERENCES operations_task (id)
      ) ENGINE=InnoDB DEFAULT CHARACTER SET ascii COLLATE ascii_bin;
      SET applied=TRUE;
    END LOOP;
    SELECT 'missing_table_count' AS metric, missing_count AS value
    UNION ALL SELECT 'schema_difference_count', difference_count;
END$$
CALL apply_operations_schema()$$
DROP PROCEDURE apply_operations_schema$$
DELIMITER ;
