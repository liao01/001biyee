import unittest
from pathlib import Path

from tests.scripts.migration_specs import ITINERARY_BOOKING_REFERENCE_MIGRATION
from tests.scripts.migration_specs import ITINERARY_CORE_MIGRATION
from tests.scripts.mysql_migration_harness import run_sql_script, temporary_schema


ROOT = Path(__file__).resolve().parents[2]
CORE = ROOT / "sql" / "migrations" / "20260901_itinerary_core.sql"
MIGRATION_PATH = ROOT / "sql" / "migrations" / "20260912_itinerary_booking_reference.sql"


class ItineraryBookingReferenceMigrationTests(unittest.TestCase):
    def install_core(self, mysql, schema):
        mysql.execute(
            "CREATE TABLE member (id BIGINT NOT NULL PRIMARY KEY) ENGINE=InnoDB;",
            database=schema,
        )
        run_sql_script(mysql, schema, CORE, ITINERARY_CORE_MIGRATION, apply=True)

    def table_definition(self, mysql, schema):
        return mysql.execute(
            "SELECT 'COLUMN', column_name, column_type, is_nullable "
            "FROM information_schema.columns "
            "WHERE table_schema = DATABASE() AND table_name = 'itinerary_booking_reference' "
            "UNION ALL "
            "SELECT 'INDEX', index_name, GROUP_CONCAT(column_name ORDER BY seq_in_index), "
            "CAST(non_unique AS CHAR) FROM information_schema.statistics "
            "WHERE table_schema = DATABASE() AND table_name = 'itinerary_booking_reference' "
            "GROUP BY index_name, non_unique "
            "UNION ALL "
            "SELECT 'FK', rc.constraint_name, "
            "GROUP_CONCAT(kcu.column_name ORDER BY kcu.ordinal_position), "
            "CONCAT(kcu.referenced_table_name, '(', "
            "GROUP_CONCAT(kcu.referenced_column_name ORDER BY kcu.ordinal_position), ')') "
            "FROM information_schema.referential_constraints rc "
            "JOIN information_schema.key_column_usage kcu "
            "ON kcu.constraint_schema = rc.constraint_schema "
            "AND kcu.table_name = rc.table_name "
            "AND kcu.constraint_name = rc.constraint_name "
            "WHERE rc.constraint_schema = DATABASE() "
            "AND rc.table_name = 'itinerary_booking_reference' "
            "GROUP BY rc.constraint_name, kcu.referenced_table_name "
            "ORDER BY 1, 2;",
            database=schema,
        )

    def routine_count(self, mysql, schema):
        return mysql.scalar(
            schema,
            "SELECT COUNT(*) FROM information_schema.routines "
            "WHERE routine_schema = DATABASE() "
            "AND routine_name LIKE '%itinerary_booking_reference_migration%';",
        )

    def test_dry_run_does_not_create_table(self):
        with temporary_schema(ITINERARY_BOOKING_REFERENCE_MIGRATION) as (mysql, schema):
            self.install_core(mysql, schema)

            report = run_sql_script(
                mysql, schema, MIGRATION_PATH, ITINERARY_BOOKING_REFERENCE_MIGRATION, apply=False
            )

            self.assertIn("missing_table_count\t1", report)
            self.assertIsNone(mysql.scalar(
                schema,
                "SELECT table_name FROM information_schema.tables "
                "WHERE table_schema = DATABASE() "
                "AND table_name = 'itinerary_booking_reference';",
            ))

    def test_apply_converges_and_is_repeatable(self):
        with temporary_schema(ITINERARY_BOOKING_REFERENCE_MIGRATION) as (mysql, schema):
            self.install_core(mysql, schema)

            first = run_sql_script(
                mysql, schema, MIGRATION_PATH, ITINERARY_BOOKING_REFERENCE_MIGRATION, apply=True
            )
            second = run_sql_script(
                mysql, schema, MIGRATION_PATH, ITINERARY_BOOKING_REFERENCE_MIGRATION, apply=True
            )

            for report in (first, second):
                for metric in (
                    "missing_table_count", "missing_column_count", "missing_index_count",
                    "missing_foreign_key_count", "missing_check_count", "legacy_column_count",
                ):
                    self.assertIn(f"{metric}\t0", report)

            definition = self.table_definition(mysql, schema)
            for expected in (
                "COLUMN\tconfirmation_command_id\tchar(36)\tNO",
                "COLUMN\trequest_hash\tchar(64)\tNO",
                "COLUMN\tconfirmed_by_member_id\tbigint\tNO",
                "COLUMN\treference_type\tvarchar(16)\tNO",
                "COLUMN\tsource_kind\tvarchar(16)\tNO",
                "INDEX\tuk_itinerary_booking_reference_command\tconfirmation_command_id\t0",
                "INDEX\tuk_itinerary_booking_reference_item\titem_id\t0",
                "INDEX\tidx_itinerary_booking_reference_itinerary_day\titinerary_id,itinerary_day_id,id\t1",
                "FK\tfk_itinerary_booking_reference_itinerary\titinerary_id\titinerary(id)",
                "FK\tfk_itinerary_booking_reference_day\titinerary_day_id\titinerary_day(id)",
                "FK\tfk_itinerary_booking_reference_item\titem_id\titinerary_item(id)",
                "FK\tfk_itinerary_booking_reference_member\tconfirmed_by_member_id\tmember(id)",
            ):
                with self.subTest(expected=expected):
                    self.assertIn(expected, definition)

    def test_apply_recovers_an_empty_incomplete_table(self):
        with temporary_schema(ITINERARY_BOOKING_REFERENCE_MIGRATION) as (mysql, schema):
            self.install_core(mysql, schema)
            mysql.execute(
                "CREATE TABLE itinerary_booking_reference ("
                "id BIGINT NOT NULL, PRIMARY KEY (id)"
                ") ENGINE=InnoDB DEFAULT CHARACTER SET=utf8mb4 COLLATE=utf8mb4_unicode_ci;",
                database=schema,
            )

            report = run_sql_script(
                mysql, schema, MIGRATION_PATH, ITINERARY_BOOKING_REFERENCE_MIGRATION, apply=True
            )

            for metric in (
                "missing_table_count", "missing_column_count", "missing_index_count",
                "missing_foreign_key_count", "missing_check_count", "legacy_column_count",
            ):
                self.assertIn(f"{metric}\t0", report)

    def test_nonempty_incomplete_table_fails_without_schema_side_effects(self):
        with temporary_schema(ITINERARY_BOOKING_REFERENCE_MIGRATION) as (mysql, schema):
            self.install_core(mysql, schema)
            mysql.execute(
                "CREATE TABLE itinerary_booking_reference ("
                "id BIGINT NOT NULL, PRIMARY KEY (id)"
                ") ENGINE=InnoDB DEFAULT CHARACTER SET=utf8mb4 COLLATE=utf8mb4_unicode_ci; "
                "INSERT INTO itinerary_booking_reference (id) VALUES (1);",
                database=schema,
            )
            before = self.table_definition(mysql, schema)

            with self.assertRaisesRegex(RuntimeError, "non-empty itinerary_booking_reference missing"):
                run_sql_script(
                    mysql, schema, MIGRATION_PATH, ITINERARY_BOOKING_REFERENCE_MIGRATION, apply=True
                )

            self.assertEqual(before, self.table_definition(mysql, schema))
            self.assertEqual("1", mysql.scalar(
                schema, "SELECT COUNT(*) FROM itinerary_booking_reference;"
            ))
            self.assertEqual("0", self.routine_count(mysql, schema))

    def test_same_name_wrong_check_is_rejected_without_repairing_in_place(self):
        with temporary_schema(ITINERARY_BOOKING_REFERENCE_MIGRATION) as (mysql, schema):
            self.install_core(mysql, schema)
            run_sql_script(mysql, schema, MIGRATION_PATH, ITINERARY_BOOKING_REFERENCE_MIGRATION, apply=True)
            mysql.execute(
                "ALTER TABLE itinerary_booking_reference "
                "DROP CHECK chk_itinerary_booking_reference_type, "
                "ADD CONSTRAINT chk_itinerary_booking_reference_type "
                "CHECK (reference_type = 'CAR');",
                database=schema,
            )
            before = self.table_definition(mysql, schema)

            dry_run = run_sql_script(
                mysql, schema, MIGRATION_PATH, ITINERARY_BOOKING_REFERENCE_MIGRATION, apply=False
            )
            self.assertIn("missing_check_count\t1", dry_run)
            self.assertEqual(before, self.table_definition(mysql, schema))

            with self.assertRaisesRegex(RuntimeError, "chk_itinerary_booking_reference_type"):
                run_sql_script(
                    mysql, schema, MIGRATION_PATH, ITINERARY_BOOKING_REFERENCE_MIGRATION, apply=True
                )

            self.assertEqual(before, self.table_definition(mysql, schema))
            self.assertEqual("0", self.routine_count(mysql, schema))


if __name__ == "__main__":
    unittest.main()
