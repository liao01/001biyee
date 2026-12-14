-- 默认只检查；设置 @apply_itinerary_travelogue_migration = 1 后创建缺失表。
-- 检测到结构偏差时停止，不覆盖或删除已有记录。
SET @draft_exists = (SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE() AND table_name = 'itinerary_travelogue_draft');
SET @draft_columns = (SELECT GROUP_CONCAT(CONCAT(column_name, ':', column_type, ':', is_nullable) ORDER BY ordinal_position) FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'itinerary_travelogue_draft');
SET @draft_table = (SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE() AND table_name = 'itinerary_travelogue_draft' AND table_type='BASE TABLE' AND engine='InnoDB' AND table_collation='utf8mb4_unicode_ci');
SET @draft_indexes = (SELECT COUNT(*) FROM (SELECT index_name, non_unique, GROUP_CONCAT(IF(sub_part IS NULL AND collation='A' AND is_visible='YES',column_name,'<invalid>') ORDER BY seq_in_index) AS columns_found FROM information_schema.statistics WHERE table_schema = DATABASE() AND table_name = 'itinerary_travelogue_draft' GROUP BY index_name,non_unique) x WHERE (index_name='PRIMARY' AND non_unique=0 AND columns_found='id') OR (index_name='uk_travelogue_post' AND non_unique=0 AND columns_found='post_id') OR (index_name='idx_travelogue_owner' AND non_unique=1 AND columns_found='itinerary_id,author_id,id') OR (index_name='fk_travelogue_author' AND non_unique=1 AND columns_found='author_id'));
SET @draft_index_total = (SELECT COUNT(DISTINCT index_name) FROM information_schema.statistics WHERE table_schema = DATABASE() AND table_name = 'itinerary_travelogue_draft');
SET @draft_fks = (SELECT COUNT(*) FROM information_schema.key_column_usage WHERE table_schema = DATABASE() AND table_name = 'itinerary_travelogue_draft' AND referenced_column_name='id' AND ((constraint_name='fk_travelogue_itinerary' AND column_name='itinerary_id' AND referenced_table_name='itinerary') OR (constraint_name='fk_travelogue_author' AND column_name='author_id' AND referenced_table_name='member') OR (constraint_name='fk_travelogue_post' AND column_name='post_id' AND referenced_table_name='post')));
SET @draft_actions = (SELECT COUNT(*) FROM information_schema.referential_constraints WHERE constraint_schema=DATABASE() AND table_name='itinerary_travelogue_draft' AND update_rule='RESTRICT' AND ((constraint_name='fk_travelogue_itinerary' AND delete_rule='RESTRICT') OR (constraint_name='fk_travelogue_author' AND delete_rule='RESTRICT') OR (constraint_name='fk_travelogue_post' AND delete_rule='RESTRICT')));
SET @draft_checks = (SELECT COUNT(*) FROM information_schema.check_constraints WHERE constraint_schema=DATABASE() AND ((constraint_name='chk_travelogue_version' AND BINARY REGEXP_REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(check_clause,'_ascii',''),'_utf8mb4',''),'_utf8mb3',''),CHAR(92),''),'[[:space:]()`'']','') = BINARY 'version>=1')));
SET @draft_constraints = (SELECT COUNT(*) FROM information_schema.table_constraints WHERE table_schema = DATABASE() AND table_name = 'itinerary_travelogue_draft' AND enforced='YES');
SET @draft_collations = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'itinerary_travelogue_draft' AND column_name IN ('title','content','run_id','model_name') AND collation_name='utf8mb4_unicode_ci');
SET @draft_drift = @draft_exists=1 AND (@draft_columns <> 'id:bigint:NO,itinerary_id:bigint:NO,author_id:bigint:NO,title:varchar(255):NO,content:mediumtext:NO,run_id:varchar(128):NO,model_name:varchar(128):YES,version:bigint:NO,post_id:bigint:YES' OR @draft_table<>1 OR @draft_indexes<>4 OR @draft_index_total<>4 OR @draft_fks<>3 OR @draft_actions<>3 OR @draft_constraints<>6 OR @draft_collations<>4 OR @draft_checks <> 1);
SET @source_exists = (SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE() AND table_name = 'itinerary_travelogue_source');
SET @source_columns = (SELECT GROUP_CONCAT(CONCAT(column_name, ':', column_type, ':', is_nullable) ORDER BY ordinal_position) FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'itinerary_travelogue_source');
SET @source_table = (SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE() AND table_name = 'itinerary_travelogue_source' AND table_type='BASE TABLE' AND engine='InnoDB' AND table_collation='utf8mb4_unicode_ci');
SET @source_indexes = (SELECT COUNT(*) FROM (SELECT index_name, non_unique, GROUP_CONCAT(IF(sub_part IS NULL AND collation='A' AND is_visible='YES',column_name,'<invalid>') ORDER BY seq_in_index) AS columns_found FROM information_schema.statistics WHERE table_schema = DATABASE() AND table_name = 'itinerary_travelogue_source' GROUP BY index_name,non_unique) x WHERE (index_name='PRIMARY' AND non_unique=0 AND columns_found='draft_id,visit_id') OR (index_name='fk_travelogue_source_visit' AND non_unique=1 AND columns_found='visit_id'));
SET @source_index_total = (SELECT COUNT(DISTINCT index_name) FROM information_schema.statistics WHERE table_schema = DATABASE() AND table_name = 'itinerary_travelogue_source');
SET @source_fks = (SELECT COUNT(*) FROM information_schema.key_column_usage WHERE table_schema = DATABASE() AND table_name = 'itinerary_travelogue_source' AND referenced_column_name='id' AND ((constraint_name='fk_travelogue_source_draft' AND column_name='draft_id' AND referenced_table_name='itinerary_travelogue_draft') OR (constraint_name='fk_travelogue_source_visit' AND column_name='visit_id' AND referenced_table_name='itinerary_execution_record')));
SET @source_actions = (SELECT COUNT(*) FROM information_schema.referential_constraints WHERE constraint_schema=DATABASE() AND table_name='itinerary_travelogue_source' AND update_rule='RESTRICT' AND ((constraint_name='fk_travelogue_source_draft' AND delete_rule='CASCADE') OR (constraint_name='fk_travelogue_source_visit' AND delete_rule='RESTRICT')));
SET @source_constraints = (SELECT COUNT(*) FROM information_schema.table_constraints WHERE table_schema = DATABASE() AND table_name = 'itinerary_travelogue_source' AND enforced='YES');
SET @source_collations = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'itinerary_travelogue_source' AND column_name='public_description' AND collation_name='utf8mb4_unicode_ci');
SET @source_drift = @source_exists=1 AND (@source_columns <> 'draft_id:bigint:NO,visit_id:bigint:NO,public_description:varchar(500):NO' OR @source_table<>1 OR @source_indexes<>2 OR @source_index_total<>2 OR @source_fks<>2 OR @source_actions<>2 OR @source_constraints<>3 OR @source_collations<>1);
SET @command_exists = (SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE() AND table_name = 'itinerary_travelogue_command');
SET @command_columns = (SELECT GROUP_CONCAT(CONCAT(column_name, ':', column_type, ':', is_nullable) ORDER BY ordinal_position) FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'itinerary_travelogue_command');
SET @command_table = (SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE() AND table_name = 'itinerary_travelogue_command' AND table_type='BASE TABLE' AND engine='InnoDB' AND table_collation='utf8mb4_unicode_ci');
SET @command_indexes = (SELECT COUNT(*) FROM (SELECT index_name, non_unique, GROUP_CONCAT(IF(sub_part IS NULL AND collation='A' AND is_visible='YES',column_name,'<invalid>') ORDER BY seq_in_index) AS columns_found FROM information_schema.statistics WHERE table_schema = DATABASE() AND table_name = 'itinerary_travelogue_command' GROUP BY index_name,non_unique) x WHERE (index_name='PRIMARY' AND non_unique=0 AND columns_found='command_id') OR (index_name='fk_travelogue_command_actor' AND non_unique=1 AND columns_found='actor_member_id') OR (index_name='fk_travelogue_command_itinerary' AND non_unique=1 AND columns_found='itinerary_id') OR (index_name='fk_travelogue_command_draft' AND non_unique=1 AND columns_found='draft_id') OR (index_name='fk_travelogue_command_post' AND non_unique=1 AND columns_found='post_id'));
SET @command_index_total = (SELECT COUNT(DISTINCT index_name) FROM information_schema.statistics WHERE table_schema = DATABASE() AND table_name = 'itinerary_travelogue_command');
SET @command_fks = (SELECT COUNT(*) FROM information_schema.key_column_usage WHERE table_schema = DATABASE() AND table_name = 'itinerary_travelogue_command' AND referenced_column_name='id' AND ((constraint_name='fk_travelogue_command_actor' AND column_name='actor_member_id' AND referenced_table_name='member') OR (constraint_name='fk_travelogue_command_itinerary' AND column_name='itinerary_id' AND referenced_table_name='itinerary') OR (constraint_name='fk_travelogue_command_draft' AND column_name='draft_id' AND referenced_table_name='itinerary_travelogue_draft') OR (constraint_name='fk_travelogue_command_post' AND column_name='post_id' AND referenced_table_name='post')));
SET @command_actions = (SELECT COUNT(*) FROM information_schema.referential_constraints WHERE constraint_schema=DATABASE() AND table_name='itinerary_travelogue_command' AND update_rule='RESTRICT' AND ((constraint_name='fk_travelogue_command_actor' AND delete_rule='RESTRICT') OR (constraint_name='fk_travelogue_command_itinerary' AND delete_rule='RESTRICT') OR (constraint_name='fk_travelogue_command_draft' AND delete_rule='RESTRICT') OR (constraint_name='fk_travelogue_command_post' AND delete_rule='RESTRICT')));
SET @command_checks = (SELECT COUNT(*) FROM information_schema.check_constraints WHERE constraint_schema=DATABASE() AND ((constraint_name='chk_travelogue_command_operation' AND BINARY REGEXP_REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(check_clause,'_ascii',''),'_utf8mb4',''),'_utf8mb3',''),CHAR(92),''),'[[:space:]()`'']','') = BINARY 'operationingenerate,publish,edit,cancel' AND CAST(REGEXP_SUBSTR(REPLACE(check_clause, CONCAT(CHAR(92), CHAR(39)), CHAR(39)), '''[^'']*''', 1, 1) AS CHAR CHARACTER SET utf8mb4) COLLATE utf8mb4_bin = CONVERT(QUOTE('generate') USING utf8mb4) COLLATE utf8mb4_bin AND CAST(REGEXP_SUBSTR(REPLACE(check_clause, CONCAT(CHAR(92), CHAR(39)), CHAR(39)), '''[^'']*''', 1, 2) AS CHAR CHARACTER SET utf8mb4) COLLATE utf8mb4_bin = CONVERT(QUOTE('publish') USING utf8mb4) COLLATE utf8mb4_bin AND CAST(REGEXP_SUBSTR(REPLACE(check_clause, CONCAT(CHAR(92), CHAR(39)), CHAR(39)), '''[^'']*''', 1, 3) AS CHAR CHARACTER SET utf8mb4) COLLATE utf8mb4_bin = CONVERT(QUOTE('edit') USING utf8mb4) COLLATE utf8mb4_bin AND CAST(REGEXP_SUBSTR(REPLACE(check_clause, CONCAT(CHAR(92), CHAR(39)), CHAR(39)), '''[^'']*''', 1, 4) AS CHAR CHARACTER SET utf8mb4) COLLATE utf8mb4_bin = CONVERT(QUOTE('cancel') USING utf8mb4) COLLATE utf8mb4_bin) OR (constraint_name='chk_travelogue_command_hash' AND BINARY REGEXP_REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(check_clause,'_ascii',''),'_utf8mb4',''),'_utf8mb3',''),CHAR(92),''),'[[:space:]()`'']','') = BINARY 'regexp_likerequest_hash,^[0-9a-f]{64}$' AND CAST(REGEXP_SUBSTR(REPLACE(check_clause, CONCAT(CHAR(92), CHAR(39)), CHAR(39)), '''[^'']*''', 1, 1) AS CHAR CHARACTER SET utf8mb4) COLLATE utf8mb4_bin = CONVERT(QUOTE('^[0-9a-f]{64}$') USING utf8mb4) COLLATE utf8mb4_bin)));
SET @command_constraints = (SELECT COUNT(*) FROM information_schema.table_constraints WHERE table_schema = DATABASE() AND table_name = 'itinerary_travelogue_command' AND enforced='YES');
SET @command_collations = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'itinerary_travelogue_command' AND ((column_name IN ('command_id','operation','request_hash','lease_token') AND collation_name='ascii_bin') OR (column_name IN ('result_title','result_content') AND collation_name='utf8mb4_unicode_ci')));
SET @command_drift = @command_exists=1 AND (@command_columns <> 'command_id:char(36):NO,actor_member_id:bigint:NO,itinerary_id:bigint:NO,operation:varchar(16):NO,request_hash:char(64):NO,draft_id:bigint:YES,post_id:bigint:YES,lease_token:char(36):YES,lease_until:datetime(3):YES,result_title:varchar(255):YES,result_content:mediumtext:YES,result_version:bigint:YES' OR @command_table<>1 OR @command_indexes<>5 OR @command_index_total<>5 OR @command_fks<>4 OR @command_actions<>4 OR @command_constraints<>7 OR @command_collations<>6 OR @command_checks <> 2);
SELECT (3-@draft_exists-@source_exists-@command_exists) AS missing_table_count, (@draft_drift+@source_drift+@command_drift) AS schema_drift_count;
DELIMITER $$
DROP PROCEDURE IF EXISTS apply_itinerary_travelogue_schema$$
CREATE PROCEDURE apply_itinerary_travelogue_schema()
BEGIN
  IF COALESCE(@apply_itinerary_travelogue_migration,0)=1 THEN
    IF @draft_drift OR @source_drift OR @command_drift THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='游记表结构偏差，请人工核查；没有修改数据'; END IF;
CREATE TABLE IF NOT EXISTS `itinerary_travelogue_draft` (
  `id` bigint NOT NULL,
  `itinerary_id` bigint NOT NULL,
  `author_id` bigint NOT NULL,
  `title` varchar(255) COLLATE utf8mb4_unicode_ci NOT NULL,
  `content` mediumtext COLLATE utf8mb4_unicode_ci NOT NULL,
  `run_id` varchar(128) COLLATE utf8mb4_unicode_ci NOT NULL,
  `model_name` varchar(128) COLLATE utf8mb4_unicode_ci NULL,
  `version` bigint NOT NULL,
  `post_id` bigint NULL,
  PRIMARY KEY (`id`),
  UNIQUE INDEX `uk_travelogue_post` (`post_id`),
  INDEX `idx_travelogue_owner` (`itinerary_id`, `author_id`, `id`),
  CONSTRAINT `fk_travelogue_itinerary` FOREIGN KEY (`itinerary_id`) REFERENCES `itinerary` (`id`) ON DELETE RESTRICT ON UPDATE RESTRICT,
  CONSTRAINT `fk_travelogue_author` FOREIGN KEY (`author_id`) REFERENCES `member` (`id`) ON DELETE RESTRICT ON UPDATE RESTRICT,
  CONSTRAINT `fk_travelogue_post` FOREIGN KEY (`post_id`) REFERENCES `post` (`id`) ON DELETE RESTRICT ON UPDATE RESTRICT,
  CONSTRAINT `chk_travelogue_version` CHECK (`version` >= 1)
) ENGINE=InnoDB DEFAULT CHARACTER SET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `itinerary_travelogue_source` (
  `draft_id` bigint NOT NULL,
  `visit_id` bigint NOT NULL,
  `public_description` varchar(500) COLLATE utf8mb4_unicode_ci NOT NULL,
  PRIMARY KEY (`draft_id`, `visit_id`),
  CONSTRAINT `fk_travelogue_source_draft` FOREIGN KEY (`draft_id`) REFERENCES `itinerary_travelogue_draft` (`id`) ON DELETE CASCADE ON UPDATE RESTRICT,
  CONSTRAINT `fk_travelogue_source_visit` FOREIGN KEY (`visit_id`) REFERENCES `itinerary_execution_record` (`id`) ON DELETE RESTRICT ON UPDATE RESTRICT
) ENGINE=InnoDB DEFAULT CHARACTER SET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `itinerary_travelogue_command` (
  `command_id` char(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  `actor_member_id` bigint NOT NULL,
  `itinerary_id` bigint NOT NULL,
  `operation` varchar(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  `request_hash` char(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  `draft_id` bigint NULL,
  `post_id` bigint NULL,
  `lease_token` char(36) CHARACTER SET ascii COLLATE ascii_bin NULL,
  `lease_until` datetime(3) NULL,
  `result_title` varchar(255) COLLATE utf8mb4_unicode_ci NULL,
  `result_content` mediumtext COLLATE utf8mb4_unicode_ci NULL,
  `result_version` bigint NULL,
  PRIMARY KEY (`command_id`),
  CONSTRAINT `fk_travelogue_command_actor` FOREIGN KEY (`actor_member_id`) REFERENCES `member` (`id`) ON DELETE RESTRICT ON UPDATE RESTRICT,
  CONSTRAINT `fk_travelogue_command_itinerary` FOREIGN KEY (`itinerary_id`) REFERENCES `itinerary` (`id`) ON DELETE RESTRICT ON UPDATE RESTRICT,
  CONSTRAINT `fk_travelogue_command_draft` FOREIGN KEY (`draft_id`) REFERENCES `itinerary_travelogue_draft` (`id`) ON DELETE RESTRICT ON UPDATE RESTRICT,
  CONSTRAINT `fk_travelogue_command_post` FOREIGN KEY (`post_id`) REFERENCES `post` (`id`) ON DELETE RESTRICT ON UPDATE RESTRICT,
  CONSTRAINT `chk_travelogue_command_operation` CHECK (`operation` IN ('generate', 'publish', 'edit', 'cancel')),
  CONSTRAINT `chk_travelogue_command_hash` CHECK (`request_hash` REGEXP '^[0-9a-f]{64}$')
) ENGINE=InnoDB DEFAULT CHARACTER SET=utf8mb4 COLLATE=utf8mb4_unicode_ci;


  END IF;
END$$
CALL apply_itinerary_travelogue_schema()$$
DROP PROCEDURE apply_itinerary_travelogue_schema$$
DELIMITER ;
