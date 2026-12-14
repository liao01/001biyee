-- 已确认预订参考迁移。
-- 默认 dry-run；仅 @apply_itinerary_booking_reference_migration = 1 时收敛缺失空表结构。
-- 非空表或同名对象的结构漂移会在任何 DDL 前拒绝执行。

SET @itinerary_booking_reference_migration_error = NULL;

DROP TEMPORARY TABLE IF EXISTS itinerary_booking_reference_expected_columns;
CREATE TEMPORARY TABLE itinerary_booking_reference_expected_columns (
    ordinal_position INT NOT NULL,
    column_name VARCHAR(64) NOT NULL PRIMARY KEY,
    column_type VARCHAR(64) NOT NULL,
    is_nullable VARCHAR(3) NOT NULL,
    character_set_name VARCHAR(64) NULL,
    collation_name VARCHAR(64) NULL
);
INSERT INTO itinerary_booking_reference_expected_columns VALUES
    (1, 'id', 'bigint', 'NO', NULL, NULL),
    (2, 'itinerary_id', 'bigint', 'NO', NULL, NULL),
    (3, 'itinerary_day_id', 'bigint', 'NO', NULL, NULL),
    (4, 'item_id', 'bigint', 'NO', NULL, NULL),
    (5, 'reference_type', 'varchar(16)', 'NO', 'ascii', 'ascii_bin'),
    (6, 'source_kind', 'varchar(16)', 'NO', 'ascii', 'ascii_bin'),
    (7, 'source_name', 'varchar(100)', 'NO', 'utf8mb4', 'utf8mb4_unicode_ci'),
    (8, 'title', 'varchar(200)', 'NO', 'utf8mb4', 'utf8mb4_unicode_ci'),
    (9, 'summary', 'varchar(500)', 'YES', 'utf8mb4', 'utf8mb4_unicode_ci'),
    (10, 'place_name', 'varchar(200)', 'YES', 'utf8mb4', 'utf8mb4_unicode_ci'),
    (11, 'start_at', 'datetime(3)', 'YES', NULL, NULL),
    (12, 'end_at', 'datetime(3)', 'YES', NULL, NULL),
    (13, 'source_updated_at', 'datetime(3)', 'NO', NULL, NULL),
    (14, 'reference_price', 'decimal(12,2)', 'YES', NULL, NULL),
    (15, 'currency', 'char(3)', 'YES', 'ascii', 'ascii_bin'),
    (16, 'external_url', 'varchar(2048)', 'YES', 'utf8mb4', 'utf8mb4_unicode_ci'),
    (17, 'confirmation_command_id', 'char(36)', 'NO', 'ascii', 'ascii_bin'),
    (18, 'request_hash', 'char(64)', 'NO', 'ascii', 'ascii_bin'),
    (19, 'confirmed_by_member_id', 'bigint', 'NO', NULL, NULL),
    (20, 'confirmed_at', 'datetime(3)', 'NO', NULL, NULL),
    (21, 'created_at', 'datetime(3)', 'NO', NULL, NULL),
    (22, 'updated_at', 'datetime(3)', 'NO', NULL, NULL);

DROP TEMPORARY TABLE IF EXISTS itinerary_booking_reference_expected_indexes;
CREATE TEMPORARY TABLE itinerary_booking_reference_expected_indexes (
    index_name VARCHAR(64) NOT NULL PRIMARY KEY,
    non_unique INT NOT NULL,
    column_names VARCHAR(255) NOT NULL
);
INSERT INTO itinerary_booking_reference_expected_indexes VALUES
    ('PRIMARY', 0, 'id'),
    ('uk_itinerary_booking_reference_command', 0, 'confirmation_command_id'),
    ('uk_itinerary_booking_reference_item', 0, 'item_id'),
    ('idx_itinerary_booking_reference_itinerary_day', 1, 'itinerary_id,itinerary_day_id,id');

DROP TEMPORARY TABLE IF EXISTS itinerary_booking_reference_expected_foreign_keys;
CREATE TEMPORARY TABLE itinerary_booking_reference_expected_foreign_keys (
    constraint_name VARCHAR(64) NOT NULL PRIMARY KEY,
    column_names VARCHAR(255) NOT NULL,
    referenced_table_name VARCHAR(64) NOT NULL,
    referenced_column_names VARCHAR(255) NOT NULL,
    update_rule VARCHAR(16) NOT NULL,
    delete_rule VARCHAR(16) NOT NULL
);
INSERT INTO itinerary_booking_reference_expected_foreign_keys VALUES
    ('fk_itinerary_booking_reference_itinerary', 'itinerary_id', 'itinerary', 'id', 'RESTRICT', 'CASCADE'),
    ('fk_itinerary_booking_reference_day', 'itinerary_day_id', 'itinerary_day', 'id', 'RESTRICT', 'RESTRICT'),
    ('fk_itinerary_booking_reference_item', 'item_id', 'itinerary_item', 'id', 'RESTRICT', 'RESTRICT'),
    ('fk_itinerary_booking_reference_member', 'confirmed_by_member_id', 'member', 'id', 'RESTRICT', 'RESTRICT');

DROP TEMPORARY TABLE IF EXISTS itinerary_booking_reference_expected_checks;
CREATE TEMPORARY TABLE itinerary_booking_reference_expected_checks (
    constraint_name VARCHAR(64) NOT NULL PRIMARY KEY,
    normalized_clause VARCHAR(1000) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL,
    literal_1 VARCHAR(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NULL,
    literal_2 VARCHAR(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NULL,
    expected_summary VARCHAR(96) NOT NULL
);
INSERT INTO itinerary_booking_reference_expected_checks VALUES
    ('chk_itinerary_booking_reference_type', 'reference_typein\\(''HOTEL'',''TRAIN'',''FLIGHT''\\)', 'HOTEL', 'TRAIN', 'type HOTEL,TRAIN,FLIGHT'),
    ('chk_itinerary_booking_reference_source', 'source_kindin\\(''EXTERNAL'',''MANUAL''\\)', 'EXTERNAL', 'MANUAL', 'source EXTERNAL,MANUAL'),
    ('chk_itinerary_booking_reference_price', 'reference_priceisnull.*reference_price>=0', NULL, NULL, 'price is non-negative'),
    ('chk_itinerary_booking_reference_currency', 'reference_priceisnull.*currencyisnull.*reference_priceisnotnull.*regexp_like\\(currency,''\\^\\[A-Z\\]\\{3\\}\\$''\\)', '^[A-Z]{3}$', NULL, 'price/currency pairing'),
    ('chk_itinerary_booking_reference_time', 'end_atisnull.*start_atisnull.*end_at>=start_at', NULL, NULL, 'end time is not before start'),
    ('chk_itinerary_booking_reference_url', 'external_urlisnull.*external_urllike''https://%''', 'https://%', NULL, 'external URL uses https'),
    ('chk_itinerary_booking_reference_hash', 'regexp_like\\(request_hash,''\\^\\[0-9a-f\\]\\{64\\}\\$''\\)', '^[0-9a-f]{64}$', NULL, 'request hash is lowercase sha256');

DELIMITER $$

DROP PROCEDURE IF EXISTS apply_itinerary_booking_reference_migration$$
CREATE PROCEDURE apply_itinerary_booking_reference_migration()
migration: BEGIN
    DECLARE existing_count INT DEFAULT 0;
    DECLARE row_count BIGINT DEFAULT 0;
    DECLARE failure_message VARCHAR(192) DEFAULT NULL;

    DECLARE EXIT HANDLER FOR SQLEXCEPTION
    BEGIN
        GET DIAGNOSTICS CONDITION 1 @itinerary_booking_reference_migration_error = MESSAGE_TEXT;
    END;

    IF COALESCE(@apply_itinerary_booking_reference_migration, 0) <> 1 THEN
        LEAVE migration;
    END IF;

    SELECT COUNT(*) INTO existing_count
    FROM information_schema.tables
    WHERE table_schema = DATABASE() AND table_name = 'itinerary_booking_reference';

    IF existing_count = 1 THEN
        SELECT COUNT(*) INTO row_count FROM itinerary_booking_reference;

        SET failure_message = NULL;
        SELECT CONCAT('column ', expected.column_name, ' expected ', expected.column_type,
                      '/', expected.is_nullable, '/', COALESCE(expected.character_set_name, '-'),
                      '/', COALESCE(expected.collation_name, '-'))
        INTO failure_message
        FROM itinerary_booking_reference_expected_columns expected
        JOIN information_schema.columns actual
          ON actual.table_schema = DATABASE()
         AND actual.table_name = 'itinerary_booking_reference'
         AND actual.column_name = expected.column_name
        WHERE LOWER(actual.column_type) <> expected.column_type
           OR actual.is_nullable <> expected.is_nullable
           OR NOT (actual.character_set_name <=> expected.character_set_name)
           OR NOT (actual.collation_name <=> expected.collation_name)
        ORDER BY expected.ordinal_position
        LIMIT 1;
        IF failure_message IS NOT NULL THEN
            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = failure_message;
        END IF;

        SET failure_message = NULL;
        SELECT CONCAT(expected.index_name, ' expected ', expected.column_names)
        INTO failure_message
        FROM itinerary_booking_reference_expected_indexes expected
        JOIN (
            SELECT index_name, MIN(non_unique) AS non_unique,
                   GROUP_CONCAT(column_name ORDER BY seq_in_index) AS column_names,
                   SUM(sub_part IS NOT NULL) AS prefix_column_count
            FROM information_schema.statistics
            WHERE table_schema = DATABASE() AND table_name = 'itinerary_booking_reference'
            GROUP BY index_name
        ) actual ON actual.index_name = expected.index_name
        WHERE actual.non_unique <> expected.non_unique
           OR actual.column_names <> expected.column_names
           OR actual.prefix_column_count <> 0
        ORDER BY expected.index_name
        LIMIT 1;
        IF failure_message IS NOT NULL THEN
            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = failure_message;
        END IF;

        SET failure_message = NULL;
        SELECT CONCAT(expected.constraint_name, ' expected ', expected.referenced_table_name,
                      '(', expected.referenced_column_names, ') ', expected.update_rule,
                      '/', expected.delete_rule)
        INTO failure_message
        FROM itinerary_booking_reference_expected_foreign_keys expected
        JOIN (
            SELECT rc.constraint_name,
                   GROUP_CONCAT(kcu.column_name ORDER BY kcu.ordinal_position) AS column_names,
                   MIN(kcu.referenced_table_name) AS referenced_table_name,
                   GROUP_CONCAT(kcu.referenced_column_name ORDER BY kcu.ordinal_position) AS referenced_column_names,
                   MIN(rc.update_rule) AS update_rule,
                   MIN(rc.delete_rule) AS delete_rule
            FROM information_schema.referential_constraints rc
            JOIN information_schema.key_column_usage kcu
              ON kcu.constraint_schema = rc.constraint_schema
             AND kcu.table_name = rc.table_name
             AND kcu.constraint_name = rc.constraint_name
            WHERE rc.constraint_schema = DATABASE() AND rc.table_name = 'itinerary_booking_reference'
            GROUP BY rc.constraint_name
        ) actual ON actual.constraint_name = expected.constraint_name
        WHERE actual.column_names <> expected.column_names
           OR actual.referenced_table_name <> expected.referenced_table_name
           OR actual.referenced_column_names <> expected.referenced_column_names
           OR actual.update_rule <> expected.update_rule
           OR actual.delete_rule <> expected.delete_rule
        ORDER BY expected.constraint_name
        LIMIT 1;
        IF failure_message IS NOT NULL THEN
            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = failure_message;
        END IF;

        SET failure_message = NULL;
        SELECT CONCAT(expected.constraint_name, ' expected ', expected.expected_summary)
        INTO failure_message
        FROM itinerary_booking_reference_expected_checks expected
        JOIN information_schema.check_constraints actual
          ON actual.constraint_schema = DATABASE()
         AND actual.constraint_name = expected.constraint_name
        WHERE NOT (BINARY REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(
              actual.check_clause, '`', ''), ' ', ''), '_utf8mb4', ''), '_ascii', ''), CHAR(92), '')
              REGEXP BINARY expected.normalized_clause)
        ORDER BY expected.constraint_name
        LIMIT 1;
        IF failure_message IS NOT NULL THEN
            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = failure_message;
        END IF;

        IF row_count > 0 THEN
            SET failure_message = NULL;
            SELECT CONCAT('non-empty itinerary_booking_reference missing ', expected.column_name)
            INTO failure_message
            FROM itinerary_booking_reference_expected_columns expected
            LEFT JOIN information_schema.columns actual
              ON actual.table_schema = DATABASE()
             AND actual.table_name = 'itinerary_booking_reference'
             AND actual.column_name = expected.column_name
            WHERE actual.column_name IS NULL
            ORDER BY expected.ordinal_position
            LIMIT 1;
            IF failure_message IS NOT NULL THEN
                SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = failure_message;
            END IF;

            SET failure_message = NULL;
            SELECT CONCAT('non-empty itinerary_booking_reference missing index ', expected.index_name)
            INTO failure_message
            FROM itinerary_booking_reference_expected_indexes expected
            LEFT JOIN information_schema.statistics actual
              ON actual.table_schema = DATABASE()
             AND actual.table_name = 'itinerary_booking_reference'
             AND actual.index_name = expected.index_name
            WHERE actual.index_name IS NULL
            ORDER BY expected.index_name
            LIMIT 1;
            IF failure_message IS NOT NULL THEN
                SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = failure_message;
            END IF;

            SET failure_message = NULL;
            SELECT CONCAT('non-empty itinerary_booking_reference missing foreign key ', expected.constraint_name)
            INTO failure_message
            FROM itinerary_booking_reference_expected_foreign_keys expected
            LEFT JOIN information_schema.referential_constraints actual
              ON actual.constraint_schema = DATABASE()
             AND actual.table_name = 'itinerary_booking_reference'
             AND actual.constraint_name = expected.constraint_name
            WHERE actual.constraint_name IS NULL
            ORDER BY expected.constraint_name
            LIMIT 1;
            IF failure_message IS NOT NULL THEN
                SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = failure_message;
            END IF;

            SET failure_message = NULL;
            SELECT CONCAT('non-empty itinerary_booking_reference missing check ', expected.constraint_name)
            INTO failure_message
            FROM itinerary_booking_reference_expected_checks expected
            LEFT JOIN information_schema.check_constraints actual
              ON actual.constraint_schema = DATABASE()
             AND actual.constraint_name = expected.constraint_name
            WHERE actual.constraint_name IS NULL
            ORDER BY expected.constraint_name
            LIMIT 1;
            IF failure_message IS NOT NULL THEN
                SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = failure_message;
            END IF;
        END IF;
    END IF;

    CREATE TABLE IF NOT EXISTS itinerary_booking_reference (
        id BIGINT NOT NULL,
        itinerary_id BIGINT NOT NULL,
        itinerary_day_id BIGINT NOT NULL,
        item_id BIGINT NOT NULL,
        reference_type VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
        source_kind VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
        source_name VARCHAR(100) NOT NULL,
        title VARCHAR(200) NOT NULL,
        summary VARCHAR(500) NULL,
        place_name VARCHAR(200) NULL,
        start_at DATETIME(3) NULL,
        end_at DATETIME(3) NULL,
        source_updated_at DATETIME(3) NOT NULL,
        reference_price DECIMAL(12, 2) NULL,
        currency CHAR(3) CHARACTER SET ascii COLLATE ascii_bin NULL,
        external_url VARCHAR(2048) NULL,
        confirmation_command_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
        request_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
        confirmed_by_member_id BIGINT NOT NULL,
        confirmed_at DATETIME(3) NOT NULL,
        created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
        updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
        PRIMARY KEY (id),
        UNIQUE INDEX uk_itinerary_booking_reference_command (confirmation_command_id),
        UNIQUE INDEX uk_itinerary_booking_reference_item (item_id),
        INDEX idx_itinerary_booking_reference_itinerary_day (itinerary_id, itinerary_day_id, id),
        CONSTRAINT fk_itinerary_booking_reference_itinerary FOREIGN KEY (itinerary_id)
            REFERENCES itinerary (id) ON DELETE CASCADE ON UPDATE RESTRICT,
        CONSTRAINT fk_itinerary_booking_reference_day FOREIGN KEY (itinerary_day_id)
            REFERENCES itinerary_day (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
        CONSTRAINT fk_itinerary_booking_reference_item FOREIGN KEY (item_id)
            REFERENCES itinerary_item (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
        CONSTRAINT fk_itinerary_booking_reference_member FOREIGN KEY (confirmed_by_member_id)
            REFERENCES member (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
        CONSTRAINT chk_itinerary_booking_reference_type CHECK (reference_type IN ('HOTEL', 'TRAIN', 'FLIGHT')),
        CONSTRAINT chk_itinerary_booking_reference_source CHECK (source_kind IN ('EXTERNAL', 'MANUAL')),
        CONSTRAINT chk_itinerary_booking_reference_price CHECK (reference_price IS NULL OR reference_price >= 0),
        CONSTRAINT chk_itinerary_booking_reference_currency CHECK (
            (reference_price IS NULL AND currency IS NULL)
            OR (reference_price IS NOT NULL AND currency REGEXP '^[A-Z]{3}$')
        ),
        CONSTRAINT chk_itinerary_booking_reference_time CHECK (
            end_at IS NULL OR start_at IS NULL OR end_at >= start_at
        ),
        CONSTRAINT chk_itinerary_booking_reference_url CHECK (
            external_url IS NULL OR external_url LIKE 'https://%'
        ),
        CONSTRAINT chk_itinerary_booking_reference_hash CHECK (request_hash REGEXP '^[0-9a-f]{64}$')
    ) ENGINE = InnoDB DEFAULT CHARACTER SET = utf8mb4 COLLATE = utf8mb4_unicode_ci
      COMMENT = '已确认的供应商无关预订参考';

    SELECT COUNT(*) INTO existing_count FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'itinerary_booking_reference' AND column_name = 'id';
    IF existing_count = 0 THEN ALTER TABLE itinerary_booking_reference ADD COLUMN id BIGINT NOT NULL FIRST; END IF;
    SELECT COUNT(*) INTO existing_count FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'itinerary_booking_reference' AND column_name = 'itinerary_id';
    IF existing_count = 0 THEN ALTER TABLE itinerary_booking_reference ADD COLUMN itinerary_id BIGINT NOT NULL AFTER id; END IF;
    SELECT COUNT(*) INTO existing_count FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'itinerary_booking_reference' AND column_name = 'itinerary_day_id';
    IF existing_count = 0 THEN ALTER TABLE itinerary_booking_reference ADD COLUMN itinerary_day_id BIGINT NOT NULL AFTER itinerary_id; END IF;
    SELECT COUNT(*) INTO existing_count FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'itinerary_booking_reference' AND column_name = 'item_id';
    IF existing_count = 0 THEN ALTER TABLE itinerary_booking_reference ADD COLUMN item_id BIGINT NOT NULL AFTER itinerary_day_id; END IF;
    SELECT COUNT(*) INTO existing_count FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'itinerary_booking_reference' AND column_name = 'reference_type';
    IF existing_count = 0 THEN ALTER TABLE itinerary_booking_reference ADD COLUMN reference_type VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL AFTER item_id; END IF;
    SELECT COUNT(*) INTO existing_count FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'itinerary_booking_reference' AND column_name = 'source_kind';
    IF existing_count = 0 THEN ALTER TABLE itinerary_booking_reference ADD COLUMN source_kind VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL AFTER reference_type; END IF;
    SELECT COUNT(*) INTO existing_count FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'itinerary_booking_reference' AND column_name = 'source_name';
    IF existing_count = 0 THEN ALTER TABLE itinerary_booking_reference ADD COLUMN source_name VARCHAR(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL AFTER source_kind; END IF;
    SELECT COUNT(*) INTO existing_count FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'itinerary_booking_reference' AND column_name = 'title';
    IF existing_count = 0 THEN ALTER TABLE itinerary_booking_reference ADD COLUMN title VARCHAR(200) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL AFTER source_name; END IF;
    SELECT COUNT(*) INTO existing_count FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'itinerary_booking_reference' AND column_name = 'summary';
    IF existing_count = 0 THEN ALTER TABLE itinerary_booking_reference ADD COLUMN summary VARCHAR(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NULL AFTER title; END IF;
    SELECT COUNT(*) INTO existing_count FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'itinerary_booking_reference' AND column_name = 'place_name';
    IF existing_count = 0 THEN ALTER TABLE itinerary_booking_reference ADD COLUMN place_name VARCHAR(200) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NULL AFTER summary; END IF;
    SELECT COUNT(*) INTO existing_count FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'itinerary_booking_reference' AND column_name = 'start_at';
    IF existing_count = 0 THEN ALTER TABLE itinerary_booking_reference ADD COLUMN start_at DATETIME(3) NULL AFTER place_name; END IF;
    SELECT COUNT(*) INTO existing_count FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'itinerary_booking_reference' AND column_name = 'end_at';
    IF existing_count = 0 THEN ALTER TABLE itinerary_booking_reference ADD COLUMN end_at DATETIME(3) NULL AFTER start_at; END IF;
    SELECT COUNT(*) INTO existing_count FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'itinerary_booking_reference' AND column_name = 'source_updated_at';
    IF existing_count = 0 THEN ALTER TABLE itinerary_booking_reference ADD COLUMN source_updated_at DATETIME(3) NOT NULL AFTER end_at; END IF;
    SELECT COUNT(*) INTO existing_count FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'itinerary_booking_reference' AND column_name = 'reference_price';
    IF existing_count = 0 THEN ALTER TABLE itinerary_booking_reference ADD COLUMN reference_price DECIMAL(12, 2) NULL AFTER source_updated_at; END IF;
    SELECT COUNT(*) INTO existing_count FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'itinerary_booking_reference' AND column_name = 'currency';
    IF existing_count = 0 THEN ALTER TABLE itinerary_booking_reference ADD COLUMN currency CHAR(3) CHARACTER SET ascii COLLATE ascii_bin NULL AFTER reference_price; END IF;
    SELECT COUNT(*) INTO existing_count FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'itinerary_booking_reference' AND column_name = 'external_url';
    IF existing_count = 0 THEN ALTER TABLE itinerary_booking_reference ADD COLUMN external_url VARCHAR(2048) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NULL AFTER currency; END IF;
    SELECT COUNT(*) INTO existing_count FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'itinerary_booking_reference' AND column_name = 'confirmation_command_id';
    IF existing_count = 0 THEN ALTER TABLE itinerary_booking_reference ADD COLUMN confirmation_command_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL AFTER external_url; END IF;
    SELECT COUNT(*) INTO existing_count FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'itinerary_booking_reference' AND column_name = 'request_hash';
    IF existing_count = 0 THEN ALTER TABLE itinerary_booking_reference ADD COLUMN request_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL AFTER confirmation_command_id; END IF;
    SELECT COUNT(*) INTO existing_count FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'itinerary_booking_reference' AND column_name = 'confirmed_by_member_id';
    IF existing_count = 0 THEN ALTER TABLE itinerary_booking_reference ADD COLUMN confirmed_by_member_id BIGINT NOT NULL AFTER request_hash; END IF;
    SELECT COUNT(*) INTO existing_count FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'itinerary_booking_reference' AND column_name = 'confirmed_at';
    IF existing_count = 0 THEN ALTER TABLE itinerary_booking_reference ADD COLUMN confirmed_at DATETIME(3) NOT NULL AFTER confirmed_by_member_id; END IF;
    SELECT COUNT(*) INTO existing_count FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'itinerary_booking_reference' AND column_name = 'created_at';
    IF existing_count = 0 THEN ALTER TABLE itinerary_booking_reference ADD COLUMN created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) AFTER confirmed_at; END IF;
    SELECT COUNT(*) INTO existing_count FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'itinerary_booking_reference' AND column_name = 'updated_at';
    IF existing_count = 0 THEN ALTER TABLE itinerary_booking_reference ADD COLUMN updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3) AFTER created_at; END IF;

    SELECT COUNT(*) INTO existing_count FROM information_schema.statistics WHERE table_schema = DATABASE() AND table_name = 'itinerary_booking_reference' AND index_name = 'PRIMARY';
    IF existing_count = 0 THEN ALTER TABLE itinerary_booking_reference ADD PRIMARY KEY (id); END IF;
    SELECT COUNT(*) INTO existing_count FROM information_schema.statistics WHERE table_schema = DATABASE() AND table_name = 'itinerary_booking_reference' AND index_name = 'uk_itinerary_booking_reference_command';
    IF existing_count = 0 THEN ALTER TABLE itinerary_booking_reference ADD UNIQUE INDEX uk_itinerary_booking_reference_command (confirmation_command_id); END IF;
    SELECT COUNT(*) INTO existing_count FROM information_schema.statistics WHERE table_schema = DATABASE() AND table_name = 'itinerary_booking_reference' AND index_name = 'uk_itinerary_booking_reference_item';
    IF existing_count = 0 THEN ALTER TABLE itinerary_booking_reference ADD UNIQUE INDEX uk_itinerary_booking_reference_item (item_id); END IF;
    SELECT COUNT(*) INTO existing_count FROM information_schema.statistics WHERE table_schema = DATABASE() AND table_name = 'itinerary_booking_reference' AND index_name = 'idx_itinerary_booking_reference_itinerary_day';
    IF existing_count = 0 THEN ALTER TABLE itinerary_booking_reference ADD INDEX idx_itinerary_booking_reference_itinerary_day (itinerary_id, itinerary_day_id, id); END IF;

    SELECT COUNT(*) INTO existing_count FROM information_schema.referential_constraints WHERE constraint_schema = DATABASE() AND table_name = 'itinerary_booking_reference' AND constraint_name = 'fk_itinerary_booking_reference_itinerary';
    IF existing_count = 0 THEN ALTER TABLE itinerary_booking_reference ADD CONSTRAINT fk_itinerary_booking_reference_itinerary FOREIGN KEY (itinerary_id) REFERENCES itinerary (id) ON DELETE CASCADE ON UPDATE RESTRICT; END IF;
    SELECT COUNT(*) INTO existing_count FROM information_schema.referential_constraints WHERE constraint_schema = DATABASE() AND table_name = 'itinerary_booking_reference' AND constraint_name = 'fk_itinerary_booking_reference_day';
    IF existing_count = 0 THEN ALTER TABLE itinerary_booking_reference ADD CONSTRAINT fk_itinerary_booking_reference_day FOREIGN KEY (itinerary_day_id) REFERENCES itinerary_day (id) ON DELETE RESTRICT ON UPDATE RESTRICT; END IF;
    SELECT COUNT(*) INTO existing_count FROM information_schema.referential_constraints WHERE constraint_schema = DATABASE() AND table_name = 'itinerary_booking_reference' AND constraint_name = 'fk_itinerary_booking_reference_item';
    IF existing_count = 0 THEN ALTER TABLE itinerary_booking_reference ADD CONSTRAINT fk_itinerary_booking_reference_item FOREIGN KEY (item_id) REFERENCES itinerary_item (id) ON DELETE RESTRICT ON UPDATE RESTRICT; END IF;
    SELECT COUNT(*) INTO existing_count FROM information_schema.referential_constraints WHERE constraint_schema = DATABASE() AND table_name = 'itinerary_booking_reference' AND constraint_name = 'fk_itinerary_booking_reference_member';
    IF existing_count = 0 THEN ALTER TABLE itinerary_booking_reference ADD CONSTRAINT fk_itinerary_booking_reference_member FOREIGN KEY (confirmed_by_member_id) REFERENCES member (id) ON DELETE RESTRICT ON UPDATE RESTRICT; END IF;

    SELECT COUNT(*) INTO existing_count FROM information_schema.check_constraints WHERE constraint_schema = DATABASE() AND constraint_name = 'chk_itinerary_booking_reference_type';
    IF existing_count = 0 THEN ALTER TABLE itinerary_booking_reference ADD CONSTRAINT chk_itinerary_booking_reference_type CHECK (reference_type IN ('HOTEL', 'TRAIN', 'FLIGHT')); END IF;
    SELECT COUNT(*) INTO existing_count FROM information_schema.check_constraints WHERE constraint_schema = DATABASE() AND constraint_name = 'chk_itinerary_booking_reference_source';
    IF existing_count = 0 THEN ALTER TABLE itinerary_booking_reference ADD CONSTRAINT chk_itinerary_booking_reference_source CHECK (source_kind IN ('EXTERNAL', 'MANUAL')); END IF;
    SELECT COUNT(*) INTO existing_count FROM information_schema.check_constraints WHERE constraint_schema = DATABASE() AND constraint_name = 'chk_itinerary_booking_reference_price';
    IF existing_count = 0 THEN ALTER TABLE itinerary_booking_reference ADD CONSTRAINT chk_itinerary_booking_reference_price CHECK (reference_price IS NULL OR reference_price >= 0); END IF;
    SELECT COUNT(*) INTO existing_count FROM information_schema.check_constraints WHERE constraint_schema = DATABASE() AND constraint_name = 'chk_itinerary_booking_reference_currency';
    IF existing_count = 0 THEN ALTER TABLE itinerary_booking_reference ADD CONSTRAINT chk_itinerary_booking_reference_currency CHECK ((reference_price IS NULL AND currency IS NULL) OR (reference_price IS NOT NULL AND currency REGEXP '^[A-Z]{3}$')); END IF;
    SELECT COUNT(*) INTO existing_count FROM information_schema.check_constraints WHERE constraint_schema = DATABASE() AND constraint_name = 'chk_itinerary_booking_reference_time';
    IF existing_count = 0 THEN ALTER TABLE itinerary_booking_reference ADD CONSTRAINT chk_itinerary_booking_reference_time CHECK (end_at IS NULL OR start_at IS NULL OR end_at >= start_at); END IF;
    SELECT COUNT(*) INTO existing_count FROM information_schema.check_constraints WHERE constraint_schema = DATABASE() AND constraint_name = 'chk_itinerary_booking_reference_url';
    IF existing_count = 0 THEN ALTER TABLE itinerary_booking_reference ADD CONSTRAINT chk_itinerary_booking_reference_url CHECK (external_url IS NULL OR external_url LIKE 'https://%'); END IF;
    SELECT COUNT(*) INTO existing_count FROM information_schema.check_constraints WHERE constraint_schema = DATABASE() AND constraint_name = 'chk_itinerary_booking_reference_hash';
    IF existing_count = 0 THEN ALTER TABLE itinerary_booking_reference ADD CONSTRAINT chk_itinerary_booking_reference_hash CHECK (request_hash REGEXP '^[0-9a-f]{64}$'); END IF;
END$$

CALL apply_itinerary_booking_reference_migration()$$
DROP PROCEDURE apply_itinerary_booking_reference_migration$$

DELIMITER ;

SET @itinerary_booking_reference_abort_sql = IF(
    @itinerary_booking_reference_migration_error IS NULL,
    'DO 0',
    CONCAT('CALL `', LEFT(REPLACE(@itinerary_booking_reference_migration_error, '`', ''), 64), '`()')
);
PREPARE itinerary_booking_reference_abort FROM @itinerary_booking_reference_abort_sql;
EXECUTE itinerary_booking_reference_abort;
DEALLOCATE PREPARE itinerary_booking_reference_abort;

DROP TEMPORARY TABLE IF EXISTS itinerary_booking_reference_expected_tables;
CREATE TEMPORARY TABLE itinerary_booking_reference_expected_tables AS
SELECT 'itinerary_booking_reference' AS table_name;

SELECT 'missing_table_count' AS metric, COUNT(*) AS value
FROM itinerary_booking_reference_expected_tables expected
LEFT JOIN information_schema.tables actual
  ON actual.table_schema = DATABASE() AND actual.table_name = expected.table_name
WHERE actual.table_name IS NULL;

SELECT 'missing_column_count' AS metric, COUNT(*) AS value
FROM itinerary_booking_reference_expected_columns expected
LEFT JOIN information_schema.columns actual
  ON actual.table_schema = DATABASE()
 AND actual.table_name = 'itinerary_booking_reference'
 AND actual.column_name = expected.column_name
WHERE actual.column_name IS NULL
   OR LOWER(actual.column_type) <> expected.column_type
   OR actual.is_nullable <> expected.is_nullable
   OR NOT (actual.character_set_name <=> expected.character_set_name)
   OR NOT (actual.collation_name <=> expected.collation_name);

SELECT 'missing_index_count' AS metric, COUNT(*) AS value
FROM itinerary_booking_reference_expected_indexes expected
LEFT JOIN (
    SELECT index_name, MIN(non_unique) AS non_unique,
           GROUP_CONCAT(column_name ORDER BY seq_in_index) AS column_names,
           SUM(sub_part IS NOT NULL) AS prefix_column_count
    FROM information_schema.statistics
    WHERE table_schema = DATABASE() AND table_name = 'itinerary_booking_reference'
    GROUP BY index_name
) actual ON actual.index_name = expected.index_name
WHERE actual.index_name IS NULL
   OR actual.non_unique <> expected.non_unique
   OR actual.column_names <> expected.column_names
   OR actual.prefix_column_count <> 0;

SELECT 'missing_foreign_key_count' AS metric, COUNT(*) AS value
FROM itinerary_booking_reference_expected_foreign_keys expected
LEFT JOIN (
    SELECT rc.constraint_name,
           GROUP_CONCAT(kcu.column_name ORDER BY kcu.ordinal_position) AS column_names,
           MIN(kcu.referenced_table_name) AS referenced_table_name,
           GROUP_CONCAT(kcu.referenced_column_name ORDER BY kcu.ordinal_position) AS referenced_column_names,
           MIN(rc.update_rule) AS update_rule,
           MIN(rc.delete_rule) AS delete_rule
    FROM information_schema.referential_constraints rc
    JOIN information_schema.key_column_usage kcu
      ON kcu.constraint_schema = rc.constraint_schema
     AND kcu.table_name = rc.table_name
     AND kcu.constraint_name = rc.constraint_name
    WHERE rc.constraint_schema = DATABASE() AND rc.table_name = 'itinerary_booking_reference'
    GROUP BY rc.constraint_name
) actual ON actual.constraint_name = expected.constraint_name
WHERE actual.constraint_name IS NULL
   OR actual.column_names <> expected.column_names
   OR actual.referenced_table_name <> expected.referenced_table_name
   OR actual.referenced_column_names <> expected.referenced_column_names
   OR actual.update_rule <> expected.update_rule
   OR actual.delete_rule <> expected.delete_rule;

SELECT 'missing_check_count' AS metric, COUNT(*) AS value
FROM itinerary_booking_reference_expected_checks expected
LEFT JOIN information_schema.check_constraints actual
  ON actual.constraint_schema = DATABASE()
 AND actual.constraint_name = expected.constraint_name
WHERE actual.constraint_name IS NULL
   OR NOT (BINARY REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(
          actual.check_clause, '`', ''), ' ', ''), '_utf8mb4', ''), '_ascii', ''), CHAR(92), '')
          REGEXP BINARY expected.normalized_clause);

SELECT 'legacy_column_count' AS metric, COUNT(*) AS value
FROM information_schema.columns actual
LEFT JOIN itinerary_booking_reference_expected_columns expected
  ON expected.column_name = actual.column_name
WHERE actual.table_schema = DATABASE()
  AND actual.table_name = 'itinerary_booking_reference'
  AND expected.column_name IS NULL;

DROP TEMPORARY TABLE itinerary_booking_reference_expected_tables;
DROP TEMPORARY TABLE itinerary_booking_reference_expected_checks;
DROP TEMPORARY TABLE itinerary_booking_reference_expected_foreign_keys;
DROP TEMPORARY TABLE itinerary_booking_reference_expected_indexes;
DROP TEMPORARY TABLE itinerary_booking_reference_expected_columns;
