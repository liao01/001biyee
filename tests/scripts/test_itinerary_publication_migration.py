import unittest
from pathlib import Path

from tests.scripts.migration_specs import ITINERARY_CORE_MIGRATION, ITINERARY_PUBLICATION_MIGRATION
from tests.scripts.mysql_migration_harness import run_sql_script, temporary_schema


SQL = Path(__file__).resolve().parents[2] / "sql"
SPEC = ITINERARY_PUBLICATION_MIGRATION
MIGRATION = SQL / "migrations" / "20261125_itinerary_publication.sql"


class ItineraryPublicationMigrationTests(unittest.TestCase):
    def install_core(self, mysql, schema):
        mysql.execute("CREATE TABLE member (id BIGINT PRIMARY KEY) ENGINE=InnoDB;", database=schema)
        run_sql_script(
            mysql, schema, SQL / "migrations" / "20260901_itinerary_core.sql", ITINERARY_CORE_MIGRATION, apply=True
        )

    def run_migration(self, mysql, schema, *, apply):
        return run_sql_script(mysql, schema, MIGRATION, SPEC, apply=apply)

    def test_dry_run_and_repeated_apply_leave_private_itineraries_unpublished(self):
        with temporary_schema(SPEC) as (mysql, schema):
            self.install_core(mysql, schema)
            report = self.run_migration(mysql, schema, apply=False)
            self.assertIn("missing_table_count\t1", report)
            table_count = """
                SELECT COUNT(*) FROM information_schema.tables
                WHERE table_schema = DATABASE() AND table_name = 'itinerary_publication'
            """
            self.assertEqual("0", mysql.scalar(schema, table_count))
            for _ in range(2):
                report = self.run_migration(mysql, schema, apply=True)
                for metric in ("missing_table_count", "column_difference_count", "index_difference_count",
                               "foreign_key_difference_count", "check_difference_count"):
                    self.assertIn(f"{metric}\t0", report)
                self.assertEqual("1", mysql.scalar(schema, table_count))
                self.assertEqual("0", mysql.scalar(schema, "SELECT COUNT(*) FROM itinerary_publication;"))

    def test_apply_rejects_drift_without_replacing_the_existing_table(self):
        with temporary_schema(SPEC) as (mysql, schema):
            self.install_core(mysql, schema)
            mysql.execute(
                "CREATE TABLE itinerary_publication (itinerary_id BIGINT PRIMARY KEY, stale_value INT);",
                database=schema,
            )
            mysql.execute("INSERT INTO itinerary_publication VALUES (1, 24);", database=schema)
            self.assertIn("column_difference_count\t4", self.run_migration(mysql, schema, apply=False))
            with self.assertRaisesRegex(RuntimeError, "Unexpected itinerary publication schema"):
                self.run_migration(mysql, schema, apply=True)
            self.assertEqual("24", mysql.scalar(schema, "SELECT stale_value FROM itinerary_publication;"))

    def test_same_name_check_with_extra_logic_or_different_literal_is_rejected(self):
        with temporary_schema(SPEC) as (mysql, schema):
            self.install_core(mysql, schema)
            self.run_migration(mysql, schema, apply=True)
            for condition in ("JSON_TYPE(public_plan) = 'OBJECT' OR TRUE", "JSON_TYPE(public_plan) = 'OBJECT '"):
                with self.subTest(condition=condition):
                    mysql.execute(
                        "ALTER TABLE itinerary_publication "
                        "DROP CHECK chk_itinerary_publication_plan_object, "
                        f"ADD CONSTRAINT chk_itinerary_publication_plan_object CHECK ({condition});",
                        database=schema,
                    )
                    self.assertIn("check_difference_count\t2", self.run_migration(mysql, schema, apply=False))
                    with self.assertRaisesRegex(RuntimeError, "Unexpected itinerary publication schema"):
                        self.run_migration(mysql, schema, apply=True)
