import unittest
from tests.scripts.migration_specs import OPERATIONS_MIGRATION as SPEC
from tests.scripts.mysql_migration_harness import PROJECT_ROOT, temporary_schema, run_sql_script

SCRIPT = PROJECT_ROOT / "sql/migrations/20261212_operations.sql"


class OperationsMigrationTests(unittest.TestCase):
    def test_repeat_dry_run_and_detect_drift(self):
        with temporary_schema(SPEC) as (db, schema):
            def migrate(apply=False):
                return run_sql_script(db, schema, SCRIPT, SPEC, apply)

            self.assertIn("missing_table_count\t3", migrate())
            self.assertEqual("0", db.scalar(schema, "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE()"))
            for _ in range(2):
                self.assertIn("schema_difference_count\t0", migrate(True))
            tables = ["ai_call_metric", "operations_task", "operations_command"]
            migrated = [db.execute("SHOW CREATE TABLE " + t, database=schema) for t in tables]
            db.execute((PROJECT_ROOT / "sql/travel_share.sql").read_text(encoding="utf-8"), database=schema)
            self.assertEqual(migrated, [db.execute("SHOW CREATE TABLE " + t, database=schema) for t in tables])
            db.execute("ALTER TABLE operations_task DROP INDEX uq_operations_active", database=schema)
            self.assertNotIn("schema_difference_count\t0", migrate())
            with self.assertRaisesRegex(RuntimeError, "Unexpected operations schema"):
                migrate(True)
