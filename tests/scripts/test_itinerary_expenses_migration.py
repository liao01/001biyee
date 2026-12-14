import unittest
from pathlib import Path

from tests.scripts.migration_specs import ITINERARY_CORE_MIGRATION, ITINERARY_EXPENSES_MIGRATION
from tests.scripts.mysql_migration_harness import run_sql_script, temporary_schema


ROOT = Path(__file__).resolve().parents[2]
CORE = ROOT / "sql/migrations/20260901_itinerary_core.sql"
EXPENSE = ROOT / "sql/migrations/20260913_itinerary_expenses.sql"
TABLES = ("itinerary_expense", "itinerary_expense_share", "itinerary_expense_command")


class ItineraryExpensesMigrationTests(unittest.TestCase):
    def target(self, mysql, schema):
        mysql.execute("CREATE TABLE member (id BIGINT NOT NULL PRIMARY KEY) ENGINE=InnoDB", database=schema)
        run_sql_script(mysql, schema, CORE, ITINERARY_CORE_MIGRATION, apply=True)

    def migrate(self, mysql, schema, *, apply):
        return run_sql_script(mysql, schema, EXPENSE, ITINERARY_EXPENSES_MIGRATION, apply=apply)

    def test_dry_run_is_non_mutating_and_apply_matches_fresh_schema(self):
        with temporary_schema(ITINERARY_EXPENSES_MIGRATION) as (mysql, schema):
            self.target(mysql, schema)
            self.assertIn("missing_table_count\t3", self.migrate(mysql, schema, apply=False))
            self.assertIn("missing_table_count\t3", self.migrate(mysql, schema, apply=False))
            self.assertIn("missing_table_count\t0", self.migrate(mysql, schema, apply=True))
            self.assertIn("schema_drift_before_count\t0", self.migrate(mysql, schema, apply=True))
            actual = {table: mysql.execute(f"SHOW CREATE TABLE {table}", database=schema) for table in TABLES}
        with temporary_schema(ITINERARY_EXPENSES_MIGRATION) as (mysql, schema):
            mysql.execute((ROOT / "sql/travel_share.sql").read_text(encoding="utf-8"), database=schema)
            expected = {table: mysql.execute(f"SHOW CREATE TABLE {table}", database=schema) for table in TABLES}
            self.assertEqual(expected, actual)

    def test_apply_recovers_empty_drift_and_refuses_nonempty_drift(self):
        with temporary_schema(ITINERARY_EXPENSES_MIGRATION) as (mysql, schema):
            self.target(mysql, schema)
            mysql.execute("CREATE TABLE itinerary_expense (id BIGINT PRIMARY KEY) ENGINE=InnoDB", database=schema)
            self.assertIn("schema_drift_before_count\t1", self.migrate(mysql, schema, apply=False))
            self.assertIn("missing_table_count\t0", self.migrate(mysql, schema, apply=True))
            self.assertIn("schema_drift_before_count\t0", self.migrate(mysql, schema, apply=False))

            mysql.execute("DROP TABLE itinerary_expense_command, itinerary_expense_share, itinerary_expense", database=schema)
            mysql.execute("CREATE TABLE itinerary_expense (id BIGINT PRIMARY KEY) ENGINE=InnoDB", database=schema)
            mysql.execute("INSERT INTO itinerary_expense (id) VALUES (22)", database=schema)
            with self.assertRaisesRegex(RuntimeError, "non-empty itinerary expense schema has drift"):
                self.migrate(mysql, schema, apply=True)
            self.assertEqual("22", mysql.scalar(schema, "SELECT id FROM itinerary_expense"))
            # 拒绝时隔离表已改回原名，不留下 *__drift 表。
            self.assertEqual("0", mysql.scalar(
                schema, "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE() "
                "AND table_name LIKE 'itinerary\\_expense%\\_\\_drift'"))
            self.assertIn("missing_table_count\t2", self.migrate(mysql, schema, apply=False))

    def test_dry_run_detects_a_weakened_check_with_the_same_name(self):
        with temporary_schema(ITINERARY_EXPENSES_MIGRATION) as (mysql, schema):
            self.target(mysql, schema)
            self.migrate(mysql, schema, apply=True)
            mysql.execute(
                "ALTER TABLE itinerary_expense DROP CHECK chk_itinerary_expense_amount;"
                "ALTER TABLE itinerary_expense ADD CONSTRAINT chk_itinerary_expense_amount CHECK (amount >= -1);",
                database=schema,
            )
            self.assertIn("schema_drift_before_count\t1", self.migrate(mysql, schema, apply=False))
            self.assertIn("schema_drift_before_count\t1", self.migrate(mysql, schema, apply=True))
            self.assertIn("schema_drift_before_count\t0", self.migrate(mysql, schema, apply=False))

    def test_visibility_check_whitespace_in_literals_is_not_normalized(self):
        for invalid_value in ("SHA RED", "SHARED "):
            with self.subTest(invalid_value=invalid_value):
                with temporary_schema(ITINERARY_EXPENSES_MIGRATION) as (mysql, schema):
                    self.target(mysql, schema)
                    self.migrate(mysql, schema, apply=True)
                    mysql.execute(
                        "INSERT INTO member(id) VALUES (42);"
                        "INSERT INTO itinerary(id,owner_member_id,title,start_date,end_date,time_zone,base_currency,status,version) "
                        "VALUES (100,42,'IT-TEST-#22','2026-01-01','2026-01-01','UTC','CNY','DRAFT',1);"
                        "INSERT INTO itinerary_expense(id,itinerary_id,expense_type,category,visibility,description,amount,currency,paid_by_member_id,created_at) "
                        "VALUES (22,100,'ACTUAL','FOOD','PERSONAL','IT-TEST-#22',1.00,'CNY',42,NOW(3));"
                        "ALTER TABLE itinerary_expense DROP CHECK chk_itinerary_expense_visibility;"
                        f"ALTER TABLE itinerary_expense ADD CONSTRAINT chk_itinerary_expense_visibility CHECK (visibility IN ('PERSONAL', '{invalid_value}'));",
                        database=schema,
                    )
                    self.assertIn("schema_drift_before_count\t1", self.migrate(mysql, schema, apply=False))
                    with self.assertRaisesRegex(RuntimeError, "non-empty itinerary expense schema has drift"):
                        self.migrate(mysql, schema, apply=True)
                    self.assertEqual("1", mysql.scalar(schema, "SELECT COUNT(*) FROM itinerary_expense WHERE id=22"))

    def test_same_name_wrong_foreign_key_action_is_detected_and_nonempty_data_preserved(self):
        with temporary_schema(ITINERARY_EXPENSES_MIGRATION) as (mysql, schema):
            self.target(mysql, schema)
            self.migrate(mysql, schema, apply=True)
            mysql.execute(
                "ALTER TABLE itinerary_expense DROP FOREIGN KEY fk_itinerary_expense_payer;"
                "ALTER TABLE itinerary_expense ADD CONSTRAINT fk_itinerary_expense_payer "
                "FOREIGN KEY (paid_by_member_id) REFERENCES member (id) ON DELETE CASCADE;",
                database=schema,
            )
            mysql.execute(
                "INSERT INTO member(id) VALUES (42);"
                "INSERT INTO itinerary(id,owner_member_id,title,start_date,end_date,time_zone,base_currency,status,version) "
                "VALUES (100,42,'IT-TEST-#22','2026-01-01','2026-01-01','UTC','CNY','DRAFT',1);"
                "INSERT INTO itinerary_expense(id,itinerary_id,expense_type,category,visibility,description,amount,currency,paid_by_member_id,created_at) "
                "VALUES (22,100,'ACTUAL','FOOD','PERSONAL','IT-TEST-#22',1.00,'CNY',42,NOW(3));",
                database=schema,
            )
            self.assertIn("schema_drift_before_count\t1", self.migrate(mysql, schema, apply=False))
            with self.assertRaisesRegex(RuntimeError, "non-empty itinerary expense schema has drift"):
                self.migrate(mysql, schema, apply=True)
            self.assertEqual("1", mysql.scalar(schema, "SELECT COUNT(*) FROM itinerary_expense WHERE id=22"))

    def test_same_name_wrong_index_order_or_uniqueness_is_detected(self):
        with temporary_schema(ITINERARY_EXPENSES_MIGRATION) as (mysql, schema):
            self.target(mysql, schema)
            self.migrate(mysql, schema, apply=True)
            for alteration in (
                "DROP INDEX idx_itinerary_expense_itinerary_created, "
                "ADD INDEX idx_itinerary_expense_itinerary_created (itinerary_id, id, created_at)",
                "DROP INDEX idx_itinerary_expense_itinerary_created, "
                "ADD UNIQUE INDEX idx_itinerary_expense_itinerary_created (itinerary_id, created_at, id)",
            ):
                with self.subTest(alteration=alteration):
                    mysql.execute("ALTER TABLE itinerary_expense " + alteration, database=schema)
                    self.assertIn("schema_drift_before_count\t1", self.migrate(mysql, schema, apply=False))
                    self.assertIn("schema_drift_before_count\t1", self.migrate(mysql, schema, apply=True))
                    self.assertIn("schema_drift_before_count\t0", self.migrate(mysql, schema, apply=False))

    def test_case_insensitive_currency_collation_is_drift_even_with_rows(self):
        with temporary_schema(ITINERARY_EXPENSES_MIGRATION) as (mysql, schema):
            self.target(mysql, schema)
            self.migrate(mysql, schema, apply=True)
            mysql.execute(
                "ALTER TABLE itinerary_expense MODIFY currency CHAR(3) "
                "CHARACTER SET ascii COLLATE ascii_general_ci NOT NULL;"
                "INSERT INTO member(id) VALUES (42);"
                "INSERT INTO itinerary(id,owner_member_id,title,start_date,end_date,time_zone,base_currency,status,version) "
                "VALUES (100,42,'IT-TEST-#22','2026-01-01','2026-01-01','UTC','CNY','DRAFT',1);"
                "INSERT INTO itinerary_expense(id,itinerary_id,expense_type,category,visibility,description,amount,currency,paid_by_member_id,created_at) "
                "VALUES (22,100,'ACTUAL','FOOD','PERSONAL','IT-TEST-#22',1.00,'CNY',42,NOW(3));",
                database=schema,
            )
            self.assertIn("schema_drift_before_count\t1", self.migrate(mysql, schema, apply=False))
            with self.assertRaisesRegex(RuntimeError, "non-empty itinerary expense schema has drift"):
                self.migrate(mysql, schema, apply=True)
            self.assertEqual("1", mysql.scalar(schema, "SELECT COUNT(*) FROM itinerary_expense WHERE id=22"))


if __name__ == "__main__":
    unittest.main()
