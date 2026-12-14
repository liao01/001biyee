import unittest
from pathlib import Path

from tests.scripts.migration_specs import ITINERARY_COLLABORATION_MIGRATION
from tests.scripts.migration_specs import ITINERARY_CORE_MIGRATION
from tests.scripts.mysql_migration_harness import run_sql_script, temporary_schema


ROOT = Path(__file__).resolve().parents[2]
CORE = ROOT / "sql" / "migrations" / "20260901_itinerary_core.sql"
MIGRATION_PATH = ROOT / "sql" / "migrations" / "20260912_itinerary_collaboration.sql"


class ItineraryCollaborationMigrationTests(unittest.TestCase):
    def install_core(self, mysql, schema):
        mysql.execute(
            "CREATE TABLE member (id BIGINT NOT NULL PRIMARY KEY) ENGINE=InnoDB;",
            database=schema,
        )
        run_sql_script(mysql, schema, CORE, ITINERARY_CORE_MIGRATION, apply=True)

    def table_names(self, mysql, schema):
        return set(mysql.execute(
            "SELECT table_name FROM information_schema.tables "
            "WHERE table_schema = DATABASE() AND table_name LIKE 'itinerary_%';",
            database=schema,
        ).splitlines())

    def test_dry_run_does_not_create_collaboration_tables(self):
        with temporary_schema(ITINERARY_COLLABORATION_MIGRATION) as (mysql, schema):
            self.install_core(mysql, schema)

            report = run_sql_script(
                mysql, schema, MIGRATION_PATH, ITINERARY_COLLABORATION_MIGRATION, apply=False
            )

            self.assertIn("missing_table_count\t4", report)
            self.assertNotIn("itinerary_collaboration_member", self.table_names(mysql, schema))

    def test_apply_converges_without_copying_the_owner_into_collaboration(self):
        with temporary_schema(ITINERARY_COLLABORATION_MIGRATION) as (mysql, schema):
            self.install_core(mysql, schema)

            first = run_sql_script(
                mysql, schema, MIGRATION_PATH, ITINERARY_COLLABORATION_MIGRATION, apply=True
            )
            second = run_sql_script(
                mysql, schema, MIGRATION_PATH, ITINERARY_COLLABORATION_MIGRATION, apply=True
            )

            expected_tables = {
                "itinerary_collaboration_member",
                "itinerary_member_change",
                "itinerary_collaboration_command",
                "itinerary_collaboration_notification",
            }
            self.assertTrue(expected_tables.issubset(self.table_names(mysql, schema)))
            for report in (first, second):
                for metric in (
                    "missing_table_count", "missing_column_count", "missing_index_count",
                    "missing_foreign_key_count", "missing_check_count", "legacy_column_count",
                ):
                    self.assertIn(f"{metric}\t0", report)
            owner_columns = mysql.scalar(
                schema,
                "SELECT COUNT(*) FROM information_schema.columns "
                "WHERE table_schema = DATABASE() "
                "AND table_name = 'itinerary_collaboration_member' "
                "AND column_name = 'owner_member_id';",
            )
            self.assertEqual("0", owner_columns)

    def test_incompatible_tables_are_rebuilt_only_when_empty(self):
        with temporary_schema(ITINERARY_COLLABORATION_MIGRATION) as (mysql, schema):
            self.install_core(mysql, schema)
            migrate = lambda: run_sql_script(
                mysql, schema, MIGRATION_PATH, ITINERARY_COLLABORATION_MIGRATION, apply=True
            )
            drifted = "CREATE TABLE itinerary_collaboration_member (id BIGINT PRIMARY KEY, legacy_note VARCHAR(20)) ENGINE=InnoDB"

            # 空表结构不兼容：隔离后删除并重建。
            mysql.execute(drifted, database=schema)
            self.assertIn("missing_column_count\t0", migrate())
            self.assertEqual("0", mysql.scalar(
                schema,
                "SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() "
                "AND table_name = 'itinerary_collaboration_member' AND column_name = 'legacy_note'",
            ))

            # 有数据时停止，原表改回原名并保留数据，不留下隔离表。
            mysql.execute(
                "DROP TABLE itinerary_collaboration_notification, itinerary_member_change, "
                "itinerary_collaboration_command, itinerary_collaboration_member;"
                + drifted + ";INSERT INTO itinerary_collaboration_member (id, legacy_note) VALUES (12, 'IT-TEST');",
                database=schema,
            )
            with self.assertRaisesRegex(RuntimeError, "non-empty itinerary collaboration tables have incompatible columns"):
                migrate()
            self.assertEqual("IT-TEST", mysql.scalar(
                schema, "SELECT legacy_note FROM itinerary_collaboration_member WHERE id = 12"))
            self.assertFalse({name for name in self.table_names(mysql, schema) if name.endswith("__drift")})


if __name__ == "__main__":
    unittest.main()
