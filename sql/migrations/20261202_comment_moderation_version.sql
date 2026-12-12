-- 默认只报告差异；显式设置 @apply_comment_moderation_version_migration = 1 才新增版本列。
-- 已存在但不符合契约的列视为漂移，拒绝覆盖或重置现有数据。
SET @comment_table = (SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name='comment' AND table_type='BASE TABLE');
SET @version_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='comment' AND column_name='moderation_version');
SET @version_matches = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='comment' AND column_name='moderation_version' AND column_type='bigint' AND is_nullable='NO' AND column_default='0' AND extra='');
SELECT (1-@version_exists) AS missing_column_count, (@comment_table<>1 OR (@version_exists=1 AND @version_matches<>1)) AS schema_drift_count;

DELIMITER $$
DROP PROCEDURE IF EXISTS apply_comment_moderation_version_schema$$
CREATE PROCEDURE apply_comment_moderation_version_schema()
BEGIN
    IF COALESCE(@apply_comment_moderation_version_migration,0)=1 THEN
        IF @comment_table<>1 OR (@version_exists=1 AND @version_matches<>1) THEN
            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='评论审核版本列结构偏差，请人工核查；没有修改数据';
        END IF;
        IF @version_exists=0 THEN
            ALTER TABLE comment ADD COLUMN moderation_version BIGINT NOT NULL DEFAULT 0 COMMENT '评论审核版本' AFTER content;
        END IF;
    END IF;
END$$
CALL apply_comment_moderation_version_schema()$$
DROP PROCEDURE apply_comment_moderation_version_schema$$
DELIMITER ;
