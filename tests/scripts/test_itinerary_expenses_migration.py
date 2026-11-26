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


if __name__ == "__main__":
    unittest.main()
