-- 默认 dry-run；仅显式设置 @apply_content_moderation_migration = 1 才创建缺失表。
-- 拒绝任何已存在表的结构漂移，不覆盖原始候选或审核决定。
SET @case_exists = (SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name='content_moderation_case');
SET @decision_exists = (SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name='content_moderation_decision');
SET @case_columns = (SELECT GROUP_CONCAT(CONCAT(column_name, ':', column_type, ':', is_nullable) ORDER BY ordinal_position) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='content_moderation_case');
SET @decision_columns = (SELECT GROUP_CONCAT(CONCAT(column_name, ':', column_type, ':', is_nullable) ORDER BY ordinal_position) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='content_moderation_decision');
SET @case_table = (SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name='content_moderation_case' AND table_type='BASE TABLE' AND engine='InnoDB' AND table_collation='utf8mb4_unicode_ci');
SET @decision_table = (SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name='content_moderation_decision' AND table_type='BASE TABLE' AND engine='InnoDB' AND table_collation='utf8mb4_unicode_ci');
SET @case_collations = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='content_moderation_case' AND ((column_name IN ('id','kind','target_ref','risk','state') AND collation_name='ascii_bin') OR (column_name IN ('candidate_json','risk_reason','risk_evidence') AND collation_name='utf8mb4_unicode_ci')));
SET @decision_collations = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='content_moderation_decision' AND ((column_name IN ('command_id','case_id','action') AND collation_name='ascii_bin') OR (column_name='reason' AND collation_name='utf8mb4_unicode_ci')));
SET @case_defaults = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='content_moderation_case' AND column_default IS NULL AND extra='');
SET @decision_defaults = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='content_moderation_decision' AND column_default IS NULL AND ((column_name='id' AND extra='auto_increment') OR (column_name<>'id' AND extra='')));
SET @case_indexes = (SELECT COUNT(*) FROM (SELECT index_name, non_unique, GROUP_CONCAT(IF(sub_part IS NULL AND collation='A' AND is_visible='YES',column_name,'<invalid>') ORDER BY seq_in_index) AS cols FROM information_schema.statistics WHERE table_schema=DATABASE() AND table_name='content_moderation_case' GROUP BY index_name,non_unique) s WHERE (index_name='PRIMARY' AND non_unique=0 AND cols='id') OR (index_name='idx_moderation_case_queue' AND non_unique=1 AND cols='state,created_at,id') OR (index_name='fk_moderation_case_author' AND non_unique=1 AND cols='author_member_id'));
SET @decision_indexes = (SELECT COUNT(*) FROM (SELECT index_name, non_unique, GROUP_CONCAT(IF(sub_part IS NULL AND collation='A' AND is_visible='YES',column_name,'<invalid>') ORDER BY seq_in_index) AS cols FROM information_schema.statistics WHERE table_schema=DATABASE() AND table_name='content_moderation_decision' GROUP BY index_name,non_unique) s WHERE (index_name='PRIMARY' AND non_unique=0 AND cols='id') OR (index_name='uk_moderation_decision_command' AND non_unique=0 AND cols='command_id') OR (index_name='idx_moderation_decision_case' AND non_unique=1 AND cols='case_id,id') OR (index_name='fk_moderation_decision_admin' AND non_unique=1 AND cols='admin_user_id'));
SET @case_index_total = (SELECT COUNT(DISTINCT index_name) FROM information_schema.statistics WHERE table_schema=DATABASE() AND table_name='content_moderation_case');
SET @decision_index_total = (SELECT COUNT(DISTINCT index_name) FROM information_schema.statistics WHERE table_schema=DATABASE() AND table_name='content_moderation_decision');
SET @case_fks = (SELECT COUNT(*) FROM information_schema.key_column_usage WHERE table_schema=DATABASE() AND table_name='content_moderation_case' AND constraint_name='fk_moderation_case_author' AND column_name='author_member_id' AND referenced_table_name='member' AND referenced_column_name='id' AND referenced_table_schema=DATABASE());
SET @decision_fks = (SELECT COUNT(*) FROM information_schema.key_column_usage WHERE table_schema=DATABASE() AND table_name='content_moderation_decision' AND referenced_table_schema=DATABASE() AND referenced_column_name='id' AND ((constraint_name='fk_moderation_decision_case' AND column_name='case_id' AND referenced_table_name='content_moderation_case') OR (constraint_name='fk_moderation_decision_admin' AND column_name='admin_user_id' AND referenced_table_name='user')));
SET @case_actions = (SELECT COUNT(*) FROM information_schema.referential_constraints WHERE constraint_schema=DATABASE() AND table_name='content_moderation_case' AND constraint_name='fk_moderation_case_author' AND update_rule='RESTRICT' AND delete_rule='RESTRICT');
SET @decision_actions = (SELECT COUNT(*) FROM information_schema.referential_constraints WHERE constraint_schema=DATABASE() AND table_name='content_moderation_decision' AND constraint_name IN ('fk_moderation_decision_case','fk_moderation_decision_admin') AND update_rule='RESTRICT' AND delete_rule='RESTRICT');
SET @case_constraints = (SELECT COUNT(*) FROM information_schema.table_constraints WHERE table_schema=DATABASE() AND table_name='content_moderation_case' AND enforced='YES');
SET @decision_constraints = (SELECT COUNT(*) FROM information_schema.table_constraints WHERE table_schema=DATABASE() AND table_name='content_moderation_decision' AND enforced='YES');
SET @checks = (SELECT COUNT(*) FROM information_schema.check_constraints WHERE constraint_schema=DATABASE() AND ((constraint_name = 'chk_moderation_kind' AND BINARY REPLACE(REPLACE(check_clause, CHAR(96), ''), CONCAT(CHAR(92), CHAR(39)), CHAR(39)) = BINARY CONCAT('(cast(kind as char charset binary) in (', '_utf8mb4', QUOTE('ITINERARY'), ',', '_utf8mb4', QUOTE('TRAVELOGUE'), ',', '_utf8mb4', QUOTE('POST'), ',', '_utf8mb4', QUOTE('COMMENT'), '))')) OR
    (constraint_name = 'chk_moderation_risk' AND BINARY REPLACE(REPLACE(check_clause, CHAR(96), ''), CONCAT(CHAR(92), CHAR(39)), CHAR(39)) = BINARY CONCAT('(cast(risk as char charset binary) in (', '_utf8mb4', QUOTE('LOW'), ',', '_utf8mb4', QUOTE('HIGH'), ',', '_utf8mb4', QUOTE('UNKNOWN'), '))')) OR
    (constraint_name = 'chk_moderation_state' AND BINARY REPLACE(REPLACE(check_clause, CHAR(96), ''), CONCAT(CHAR(92), CHAR(39)), CHAR(39)) = BINARY CONCAT('(cast(state as char charset binary) in (', '_utf8mb4', QUOTE('PASSED'), ',', '_utf8mb4', QUOTE('PENDING'), ',', '_utf8mb4', QUOTE('APPROVED'), ',', '_utf8mb4', QUOTE('RESTRICTED'), ',', '_utf8mb4', QUOTE('DELETED'), '))')) OR
    (constraint_name = 'chk_moderation_decision_action' AND BINARY REPLACE(REPLACE(check_clause, CHAR(96), ''), CONCAT(CHAR(92), CHAR(39)), CHAR(39)) = BINARY CONCAT('(cast(action as char charset binary) in (', '_utf8mb4', QUOTE('APPROVE'), ',', '_utf8mb4', QUOTE('RESTRICT'), ',', '_utf8mb4', QUOTE('DELETE'), '))')) OR
    (constraint_name = 'chk_moderation_version' AND BINARY REPLACE(REPLACE(check_clause, CHAR(96), ''), CONCAT(CHAR(92), CHAR(39)), CHAR(39)) = BINARY '(source_version >= 0)')));
SET @case_drift = @case_exists=1 AND (NOT (@case_columns <=> 'id:char(36):NO,author_member_id:bigint:NO,kind:varchar(16):NO,target_ref:varchar(128):NO,source_version:bigint:NO,candidate_json:longtext:NO,risk:varchar(8):NO,risk_reason:varchar(500):NO,risk_evidence:varchar(2000):NO,state:varchar(16):NO,created_at:datetime(3):NO') OR @case_table<>1 OR @case_collations<>8 OR @case_defaults<>11 OR @case_indexes<>3 OR @case_index_total<>3 OR @case_fks<>1 OR @case_actions<>1 OR @case_constraints<>6);
SET @decision_drift = @decision_exists=1 AND (NOT (@decision_columns <=> 'id:bigint:NO,command_id:char(36):NO,case_id:char(36):NO,admin_user_id:bigint:NO,action:varchar(16):NO,reason:varchar(500):NO,created_at:datetime(3):NO') OR @decision_table<>1 OR @decision_collations<>4 OR @decision_defaults<>7 OR @decision_indexes<>4 OR @decision_index_total<>4 OR @decision_fks<>2 OR @decision_actions<>2 OR @decision_constraints<>5);
SET @expected_checks = 4*@case_exists + @decision_exists;
SET @moderation_drift = @case_drift OR @decision_drift OR (@decision_exists=1 AND @case_exists=0) OR @checks<>@expected_checks;
SELECT (1-@case_exists)+(1-@decision_exists) AS missing_table_count, @moderation_drift AS schema_drift_count, @checks AS matching_checks, @expected_checks AS expected_checks;

DELIMITER $$
DROP PROCEDURE IF EXISTS apply_content_moderation_schema$$
CREATE PROCEDURE apply_content_moderation_schema()
BEGIN
    IF COALESCE(@apply_content_moderation_migration,0)=1 THEN
        IF @moderation_drift THEN
            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = '审核表结构偏差，请人工核查；没有修改数据';
        END IF;
        CREATE TABLE IF NOT EXISTS content_moderation_case (
  id char(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  author_member_id bigint NOT NULL,
  kind varchar(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  target_ref varchar(128) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  source_version bigint NOT NULL,
  candidate_json longtext COLLATE utf8mb4_unicode_ci NOT NULL,
  risk varchar(8) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  risk_reason varchar(500) COLLATE utf8mb4_unicode_ci NOT NULL,
  risk_evidence varchar(2000) COLLATE utf8mb4_unicode_ci NOT NULL,
  state varchar(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  created_at datetime(3) NOT NULL,
  PRIMARY KEY (id),
  INDEX idx_moderation_case_queue (state, created_at, id),
  CONSTRAINT fk_moderation_case_author FOREIGN KEY (author_member_id) REFERENCES member (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
  CONSTRAINT chk_moderation_kind CHECK (BINARY kind IN ('ITINERARY', 'TRAVELOGUE', 'POST', 'COMMENT')),
  CONSTRAINT chk_moderation_version CHECK (source_version >= 0),
  CONSTRAINT chk_moderation_risk CHECK (BINARY risk IN ('LOW', 'HIGH', 'UNKNOWN')),
  CONSTRAINT chk_moderation_state CHECK (BINARY state IN ('PASSED', 'PENDING', 'APPROVED', 'RESTRICTED', 'DELETED'))
) ENGINE=InnoDB DEFAULT CHARACTER SET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
        CREATE TABLE IF NOT EXISTS content_moderation_decision (
  id bigint NOT NULL AUTO_INCREMENT,
  command_id char(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  case_id char(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  admin_user_id bigint NOT NULL,
  action varchar(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  reason varchar(500) COLLATE utf8mb4_unicode_ci NOT NULL,
  created_at datetime(3) NOT NULL,
  PRIMARY KEY (id),
  UNIQUE INDEX uk_moderation_decision_command (command_id),
  INDEX idx_moderation_decision_case (case_id, id),
  CONSTRAINT fk_moderation_decision_case FOREIGN KEY (case_id) REFERENCES content_moderation_case (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
  CONSTRAINT fk_moderation_decision_admin FOREIGN KEY (admin_user_id) REFERENCES user (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
  CONSTRAINT chk_moderation_decision_action CHECK (BINARY action IN ('APPROVE', 'RESTRICT', 'DELETE'))
) ENGINE=InnoDB DEFAULT CHARACTER SET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
    END IF;
END$$
CALL apply_content_moderation_schema()$$
DROP PROCEDURE apply_content_moderation_schema$$
DELIMITER ;
