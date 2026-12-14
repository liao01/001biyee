import unittest
from pathlib import Path

from tests.scripts.migration_specs import ITINERARY_EXECUTION_MIGRATION
from tests.scripts.mysql_migration_harness import run_sql_script, temporary_schema

ROOT = Path(__file__).resolve().parents[2]
MIGRATION = ROOT / 'sql/migrations/20261128_itinerary_execution.sql'


class ItineraryExecutionMigrationTests(unittest.TestCase):
    def migrate(self, mysql, schema, apply=False):
        return run_sql_script(mysql, schema, MIGRATION, ITINERARY_EXECUTION_MIGRATION, apply=apply)

    def test_dry_run_apply_repeat_and_refuse_drift_without_data_loss(self):
        with temporary_schema(ITINERARY_EXECUTION_MIGRATION) as (mysql, schema):
            mysql.execute((ROOT / 'sql/travel_share.sql').read_text(encoding='utf-8'), database=schema)
            expected = mysql.execute('SHOW CREATE TABLE itinerary_execution_record', database=schema)
            mysql.execute('DROP TABLE itinerary_travelogue_source, itinerary_execution_record', database=schema)
            self.migrate(mysql, schema)
            self.assertEqual('0', mysql.scalar(schema, "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name='itinerary_execution_record'"))
            self.migrate(mysql, schema, True)
            self.assertIn('schema_drift_count', self.migrate(mysql, schema))
            self.migrate(mysql, schema, True)
            self.assertEqual(expected, mysql.execute('SHOW CREATE TABLE itinerary_execution_record', database=schema))
            mysql.execute("INSERT INTO member(id,name) VALUES (42,'IT-TEST-#23');"
                          "INSERT INTO itinerary(id,owner_member_id,title,start_date,end_date,time_zone,base_currency,status,version) "
                          "VALUES (100,42,'IT-TEST-#23','2026-01-01','2026-01-01','UTC','CNY','IN_PROGRESS',1);"
                          "INSERT INTO itinerary_execution_record(id,itinerary_id,actor_member_id,command_id,request_hash,place_name,experience,visited_at) "
                          "VALUES (2300,100,42,'00000000-0000-0000-0000-000000002300',REPEAT('a',64),'IT-TEST-#23','IT-TEST-#23',NOW(3))", database=schema)
            mysql.execute("ALTER TABLE itinerary_execution_record MODIFY place_name VARCHAR(100) NOT NULL", database=schema)
            self.assertIn('schema_drift_count', self.migrate(mysql, schema))
            with self.assertRaises(RuntimeError):
                self.migrate(mysql, schema, True)
            self.assertEqual('100', mysql.scalar(schema, "SELECT character_maximum_length FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='itinerary_execution_record' AND column_name='place_name'"))
            self.assertEqual('1', mysql.scalar(schema, 'SELECT COUNT(*) FROM itinerary_execution_record WHERE id=2300'))

    def test_weakened_check_and_foreign_key_are_detected(self):
        for mutation in (
            "ALTER TABLE itinerary_execution_record DROP CHECK chk_execution_request_hash; ALTER TABLE itinerary_execution_record ADD CONSTRAINT chk_execution_request_hash CHECK (request_hash REGEXP '.*')",
            "ALTER TABLE itinerary_execution_record DROP FOREIGN KEY fk_execution_actor; ALTER TABLE itinerary_execution_record ADD CONSTRAINT fk_execution_actor FOREIGN KEY (actor_member_id) REFERENCES member(id) ON DELETE CASCADE",
        ):
            with self.subTest(mutation=mutation), temporary_schema(ITINERARY_EXECUTION_MIGRATION) as (mysql, schema):
                mysql.execute((ROOT / 'sql/travel_share.sql').read_text(encoding='utf-8'), database=schema)
                mysql.execute(mutation, database=schema)
                output = self.migrate(mysql, schema)
                self.assertRegex(output, r'0\s+1\s+')
                with self.assertRaises(RuntimeError):
                    self.migrate(mysql, schema, True)
