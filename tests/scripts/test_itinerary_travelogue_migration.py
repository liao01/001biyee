import unittest
from pathlib import Path
from tests.scripts.migration_specs import ITINERARY_TRAVELOGUE_MIGRATION as SPEC
from tests.scripts.mysql_migration_harness import run_sql_script, temporary_schema

ROOT = Path(__file__).resolve().parents[2]
MIGRATION = ROOT / 'sql/migrations/20261129_itinerary_travelogue.sql'
TABLES = ('itinerary_travelogue_draft', 'itinerary_travelogue_source', 'itinerary_travelogue_command')

class ItineraryTravelogueMigrationTests(unittest.TestCase):
    def migrate(self, mysql, schema, apply=False):
        return run_sql_script(mysql, schema, MIGRATION, SPEC, apply=apply)

    def test_dry_run_apply_repeat_and_refuse_drift_without_data_loss(self):
        with temporary_schema(SPEC) as (mysql, schema):
            mysql.execute((ROOT / 'sql/travel_share.sql').read_text(encoding='utf-8'), database=schema)
            expected = [mysql.execute('SHOW CREATE TABLE ' + table, database=schema) for table in TABLES]
            mysql.execute('DROP TABLE itinerary_travelogue_source, itinerary_travelogue_command, itinerary_travelogue_draft', database=schema)
            self.migrate(mysql, schema)
            self.assertEqual('0', mysql.scalar(schema, "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name LIKE 'itinerary_travelogue_%'"))
            self.migrate(mysql, schema, True)
            self.migrate(mysql, schema, True)
            self.assertEqual(expected, [mysql.execute('SHOW CREATE TABLE ' + table, database=schema) for table in TABLES])
            mysql.execute("INSERT INTO member(id,name) VALUES(42,'IT-TEST-#25'); INSERT INTO itinerary(id,owner_member_id,title,start_date,end_date,time_zone,base_currency,status,version) VALUES(100,42,'IT-TEST-#25','2026-01-01','2026-01-01','UTC','CNY','COMPLETED',1); INSERT INTO itinerary_travelogue_draft(id,itinerary_id,author_id,title,content,run_id,version) VALUES(2500,100,42,'IT-TEST-#25','IT-TEST-#25','test',1); ALTER TABLE itinerary_travelogue_draft MODIFY title VARCHAR(100) NOT NULL", database=schema)
            with self.assertRaises(RuntimeError): self.migrate(mysql, schema, True)
            self.assertEqual('1', mysql.scalar(schema, 'SELECT COUNT(*) FROM itinerary_travelogue_draft WHERE id=2500'))

    def test_rejects_weakened_checks_and_foreign_keys(self):
        for mutation in (
            "ALTER TABLE itinerary_travelogue_command DROP CHECK chk_travelogue_command_operation; ALTER TABLE itinerary_travelogue_command ADD CONSTRAINT chk_travelogue_command_operation CHECK (operation IN ('generate ', 'publish'))",
            "ALTER TABLE itinerary_travelogue_command DROP CHECK chk_travelogue_command_hash; ALTER TABLE itinerary_travelogue_command ADD CONSTRAINT chk_travelogue_command_hash CHECK (request_hash REGEXP '.*')",
            "ALTER TABLE itinerary_travelogue_source DROP FOREIGN KEY fk_travelogue_source_visit; ALTER TABLE itinerary_travelogue_source ADD CONSTRAINT fk_travelogue_source_visit FOREIGN KEY (visit_id) REFERENCES itinerary_execution_record(id) ON DELETE CASCADE",
        ):
            with self.subTest(mutation=mutation), temporary_schema(SPEC) as (mysql, schema):
                mysql.execute((ROOT / 'sql/travel_share.sql').read_text(encoding='utf-8'), database=schema)
                mysql.execute(mutation, database=schema)
                with self.assertRaises(RuntimeError): self.migrate(mysql, schema, True)
