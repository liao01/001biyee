-- 只补齐缺失表，检测到已有表的结构偏差时拒绝覆盖。
SET @request_exists = (SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name='content_governance_request');
SET @request_valid = (SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE()
  AND table_name='content_governance_request' AND engine='InnoDB' AND table_collation='utf8mb4_unicode_ci')
  AND (SELECT GROUP_CONCAT(CONCAT_WS(':',column_name,column_type,is_nullable,COALESCE(collation_name,'-')) ORDER BY ordinal_position)
       FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='content_governance_request'
       AND column_default IS NULL AND extra='') = 'command_id:char(36):NO:ascii_bin,case_id:char(36):NO:ascii_bin,reporter_id:bigint:YES:-,appealed_command_id:char(36):YES:ascii_bin,public_ref:varchar(64):NO:ascii_bin,reason:varchar(500):NO:utf8mb4_unicode_ci,created_at:datetime(3):NO:-,public_round:int:NO:-'
  AND (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='content_governance_request')=8
  AND (SELECT GROUP_CONCAT(CONCAT_WS(':',index_name,non_unique,cols) ORDER BY index_name SEPARATOR ';')
       FROM (SELECT index_name,non_unique,GROUP_CONCAT(IF(sub_part IS NULL AND is_visible='YES' AND collation='A',column_name,'?') ORDER BY seq_in_index) cols
             FROM information_schema.statistics WHERE table_schema=DATABASE() AND table_name='content_governance_request' GROUP BY index_name,non_unique) s)
       = 'idx_governance_case:1:case_id,created_at;idx_governance_reporter:1:reporter_id,created_at;idx_governance_request_queue:1:created_at,command_id;PRIMARY:0:command_id;uk_governance_appeal:0:appealed_command_id;uk_governance_report:0:case_id,reporter_id,public_round'
  AND (SELECT GROUP_CONCAT(CONCAT_WS(':',k.column_name,k.referenced_table_name,k.referenced_column_name) ORDER BY k.constraint_name)
       FROM information_schema.key_column_usage k JOIN information_schema.referential_constraints r
       ON r.constraint_schema=k.table_schema AND r.constraint_name=k.constraint_name AND r.table_name=k.table_name
       WHERE k.table_schema=DATABASE() AND k.table_name='content_governance_request' AND k.referenced_table_schema=DATABASE()
       AND r.update_rule='RESTRICT' AND r.delete_rule='RESTRICT') = 'case_id:content_moderation_case:id,appealed_command_id:content_moderation_decision:command_id,reporter_id:member:id'
  AND (SELECT COUNT(*) FROM information_schema.table_constraints WHERE table_schema=DATABASE() AND table_name='content_governance_request' AND enforced='YES')=7
  AND (SELECT COUNT(*) FROM information_schema.check_constraints WHERE constraint_schema=DATABASE()
       AND constraint_name='chk_governance_request'
       AND BINARY REPLACE(REPLACE(check_clause, CHAR(96), ''), CONCAT(CHAR(92), CHAR(39)), CHAR(39)) = BINARY '((reporter_id is null) <> (appealed_command_id is null))')=1;
SET @resolution_exists = (SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name='content_governance_resolution');
SET @resolution_valid = (SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE()
  AND table_name='content_governance_resolution' AND engine='InnoDB' AND table_collation='utf8mb4_unicode_ci')
  AND (SELECT GROUP_CONCAT(CONCAT_WS(':',column_name,column_type,is_nullable,COALESCE(collation_name,'-')) ORDER BY ordinal_position)
       FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='content_governance_resolution'
       AND column_default IS NULL AND extra='') = 'command_id:char(36):NO:ascii_bin,request_id:char(36):NO:ascii_bin,admin_id:bigint:NO:-,outcome:varchar(16):NO:ascii_bin,reason:varchar(500):NO:utf8mb4_unicode_ci,created_at:datetime(3):NO:-'
  AND (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='content_governance_resolution')=6
  AND (SELECT GROUP_CONCAT(CONCAT_WS(':',index_name,non_unique,cols) ORDER BY index_name SEPARATOR ';')
       FROM (SELECT index_name,non_unique,GROUP_CONCAT(IF(sub_part IS NULL AND is_visible='YES' AND collation='A',column_name,'?') ORDER BY seq_in_index) cols
             FROM information_schema.statistics WHERE table_schema=DATABASE() AND table_name='content_governance_resolution' GROUP BY index_name,non_unique) s)
       = 'idx_governance_reviewer:1:admin_id;PRIMARY:0:command_id;uk_governance_resolution:0:request_id'
  AND (SELECT GROUP_CONCAT(CONCAT_WS(':',k.column_name,k.referenced_table_name,k.referenced_column_name) ORDER BY k.constraint_name)
       FROM information_schema.key_column_usage k JOIN information_schema.referential_constraints r
       ON r.constraint_schema=k.table_schema AND r.constraint_name=k.constraint_name AND r.table_name=k.table_name
       WHERE k.table_schema=DATABASE() AND k.table_name='content_governance_resolution' AND k.referenced_table_schema=DATABASE()
       AND r.update_rule='RESTRICT' AND r.delete_rule='RESTRICT') = 'request_id:content_governance_request:command_id,admin_id:user:id'
  AND (SELECT COUNT(*) FROM information_schema.table_constraints WHERE table_schema=DATABASE() AND table_name='content_governance_resolution' AND enforced='YES')=5
  AND (SELECT COUNT(*) FROM information_schema.check_constraints WHERE constraint_schema=DATABASE()
       AND constraint_name='chk_governance_outcome'
       AND BINARY REPLACE(REPLACE(check_clause, CHAR(96), ''), CONCAT(CHAR(92), CHAR(39)), CHAR(39)) = BINARY CONCAT('(cast(outcome as char charset binary) in (', '_utf8mb4', QUOTE('DISMISS'), ',_utf8mb4', QUOTE('RESTRICT'), ',_utf8mb4', QUOTE('DELETE'), ',_utf8mb4', QUOTE('UPHOLD'), ',_utf8mb4', QUOTE('OVERTURN'), '))'))=1;
SET @drift = (@request_exists AND NOT COALESCE(@request_valid,0)) + (@resolution_exists AND NOT COALESCE(@resolution_valid AND @request_exists,0));
SELECT 2-@request_exists-@resolution_exists AS missing_table_count, @drift AS schema_drift_count;

DELIMITER $$
DROP PROCEDURE IF EXISTS apply_content_governance_schema$$
CREATE PROCEDURE apply_content_governance_schema()
BEGIN
  IF COALESCE(@apply_content_governance_migration,0)=1 THEN
    IF @drift <> 0 THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Unexpected content governance schema'; END IF;
CREATE TABLE IF NOT EXISTS content_governance_request (
  command_id char(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  case_id char(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  reporter_id bigint NULL,
  appealed_command_id char(36) CHARACTER SET ascii COLLATE ascii_bin NULL,
  public_ref varchar(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  reason varchar(500) NOT NULL,
  created_at datetime(3) NOT NULL,
  public_round int NOT NULL COMMENT '提交时内容的公开轮次；内容恢复公开后同一会员可再举报一次',
  PRIMARY KEY (command_id),
  UNIQUE INDEX uk_governance_report (case_id, reporter_id, public_round),
  UNIQUE INDEX uk_governance_appeal (appealed_command_id),
  INDEX idx_governance_request_queue (created_at, command_id),
  INDEX idx_governance_reporter (reporter_id, created_at),
  INDEX idx_governance_case (case_id, created_at),
  CONSTRAINT fk_governance_case FOREIGN KEY (case_id) REFERENCES content_moderation_case (id) ON UPDATE RESTRICT ON DELETE RESTRICT,
  CONSTRAINT fk_governance_reporter FOREIGN KEY (reporter_id) REFERENCES member (id) ON UPDATE RESTRICT ON DELETE RESTRICT,
  CONSTRAINT fk_governance_decision FOREIGN KEY (appealed_command_id) REFERENCES content_moderation_decision (command_id) ON UPDATE RESTRICT ON DELETE RESTRICT,
  CONSTRAINT chk_governance_request CHECK ((reporter_id IS NULL) <> (appealed_command_id IS NULL))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS content_governance_resolution (
  command_id char(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  request_id char(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  admin_id bigint NOT NULL,
  outcome varchar(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  reason varchar(500) NOT NULL,
  created_at datetime(3) NOT NULL,
  PRIMARY KEY (command_id),
  UNIQUE INDEX uk_governance_resolution (request_id),
  INDEX idx_governance_reviewer (admin_id),
  CONSTRAINT fk_governance_request FOREIGN KEY (request_id) REFERENCES content_governance_request (command_id) ON UPDATE RESTRICT ON DELETE RESTRICT,
  CONSTRAINT fk_governance_reviewer FOREIGN KEY (admin_id) REFERENCES `user` (id) ON UPDATE RESTRICT ON DELETE RESTRICT,
  CONSTRAINT chk_governance_outcome CHECK (BINARY outcome IN ('DISMISS','RESTRICT','DELETE','UPHOLD','OVERTURN'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
  END IF;
END$$
CALL apply_content_governance_schema()$$
DROP PROCEDURE apply_content_governance_schema$$
DELIMITER ;
