import unittest
from pathlib import Path

from tests.scripts.migration_specs import COPY_SOURCE_MIGRATION as SPEC
from tests.scripts.mysql_migration_harness import run_sql_script, temporary_schema

ROOT = Path(__file__).resolve().parents[2]
MIGRATION = ROOT / "sql/migrations/20261212_itinerary_copy_source.sql"


class CopySourceMigrationTests(unittest.TestCase):
    def test_upgrade_replay_and_refuse_drift_without_inventing_origins(self):
        with temporary_schema(SPEC) as (mysql, schema):
            mysql.execute("CREATE TABLE itinerary_command (command_id CHAR(36) CHARACTER SET ascii "
                          "COLLATE ascii_bin PRIMARY KEY) ENGINE=InnoDB; "
                          "INSERT INTO itinerary_command VALUES ('legacy'), ('copy')", database=schema)
            run = lambda apply: run_sql_script(mysql, schema, MIGRATION, SPEC, apply=apply)
            self.assertIn("missing_table_count\t1", run(False))
            self.assertIsNone(mysql.scalar(schema, "SHOW TABLES LIKE 'itinerary_copy_source'"))
            self.assertIn("schema_difference_count\t0", run(True))
            self.assertEqual("0", mysql.scalar(schema, "SELECT COUNT(*) FROM itinerary_copy_source"))
            mysql.execute("INSERT INTO itinerary_copy_source VALUES ('copy', 'public-id')", database=schema)
            self.assertIn("schema_difference_count\t0", run(True))
            self.assertEqual("public-id", mysql.scalar(schema, "SELECT public_id FROM itinerary_copy_source"))
            mysql.execute("DELETE FROM itinerary_command WHERE command_id='copy'", database=schema)
            self.assertEqual("0", mysql.scalar(schema, "SELECT COUNT(*) FROM itinerary_copy_source"))
            mysql.execute("ALTER TABLE itinerary_copy_source MODIFY public_id CHAR(36) NULL", database=schema)
            with self.assertRaisesRegex(RuntimeError, "Unexpected copy source schema"):
                run(True)

    def test_baseline_matches_upgrade(self):
        with temporary_schema(SPEC) as (mysql, schema):
            mysql.execute((ROOT / "sql/travel_share.sql").read_text(encoding="utf-8"), database=schema)
            result = run_sql_script(mysql, schema, MIGRATION, SPEC, apply=False)
            self.assertIn("missing_table_count\t0", result)
            self.assertIn("schema_difference_count\t0", result)
