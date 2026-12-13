"""#17 行程核心的数据文档与持续集成契约。"""

from pathlib import Path
import re
import unittest

from tests.scripts.migration_specs import (
    ITINERARY_BOOKING_REFERENCE_MIGRATION,
    ITINERARY_COLLABORATION_MIGRATION,
    ITINERARY_DAILY_MAP_MIGRATION,
)
from tests.scripts.mysql_migration_harness import temporary_schema


ROOT = Path(__file__).resolve().parents[2]


def iter_tests(suite):
    for test in suite:
        if isinstance(test, unittest.TestSuite):
            yield from iter_tests(test)
        else:
            yield test


class ItineraryCiContractTests(unittest.TestCase):
    def test_data_document_names_every_normalized_source_table(self):
        document = (ROOT / "docs/data/itinerary.md").read_text(encoding="utf-8")
        documented_tables = {
            match.group(1)
            for match in re.finditer(r"^\| `([a-z_]+)` \|", document, re.MULTILINE)
        }
        self.assertEqual(
            {
                "itinerary",
                "itinerary_destination",
                "itinerary_day",
                "itinerary_item",
                "itinerary_command",
                "itinerary_item_place",
                "itinerary_booking_reference",
            },
            documented_tables,
        )

        migration_links = re.findall(
            r"\]\(\.\./\.\./(sql/migrations/[0-9a-z_]+\.sql)\)", document
        )
        self.assertEqual(
            {
                "sql/migrations/20260901_itinerary_core.sql",
                "sql/migrations/20260905_itinerary_daily_map.sql",
                "sql/migrations/20260912_itinerary_booking_reference.sql",
                "sql/migrations/20260912_itinerary_collaboration.sql",
            },
            set(migration_links),
        )
        for link in migration_links:
            with self.subTest(link=link):
                self.assertTrue((ROOT / link).is_file())

    def test_domain_language_and_adr_define_the_aggregate_boundary(self):
        context = (ROOT / "CONTEXT.md").read_text(encoding="utf-8")
        for term in ("日程日", "行程条目", "行程目的地", "行程命令", "行程版本", "行程负责人"):
            with self.subTest(term=term):
                self.assertIn(f"**{term}**", context)

        adr = (ROOT / "docs/adr/0003-itinerary-command-aggregate.md").read_text(encoding="utf-8")
        for phrase in ("规范化聚合", "命令边界", "通用 CRUD", "JSON"):
            with self.subTest(phrase=phrase):
                self.assertIn(phrase, adr)

    def test_daily_map_has_a_single_domain_data_and_configuration_contract(self):
        context = (ROOT / "CONTEXT.md").read_text(encoding="utf-8")
        itinerary_document = (ROOT / "docs/data/itinerary.md").read_text(encoding="utf-8")
        map_document = (ROOT / "docs/data/itinerary-map.md").read_text(encoding="utf-8")
        web_index = (ROOT / "web/index.html").read_text(encoding="utf-8")
        integration_runner = (ROOT / "scripts/run_backend_integration.py").read_text(encoding="utf-8")
        migration_inventory = itinerary_document
        production_config = (
            ROOT / "business/src/main/resources/application.properties.example"
        ).read_text(encoding="utf-8")

        self.assertIn("正式地点引用", context)
        self.assertIn("路线参考", context)
        self.assertNotRegex(web_index, r"[?&]key=")
        self.assertIn("ItineraryMapHttpIT", integration_runner)
        self.assertIn("RedisRouteReferenceCacheIT", integration_runner)
        self.assertIn('env.pop("SPRING_DATASOURCE_URL", None)', integration_runner)
        self.assertIn('env.pop("SPRING_DATA_REDIS_URL", None)', integration_runner)
        self.assertIn("20260905_itinerary_daily_map.sql", migration_inventory)
        self.assertIn("AMAP_WEB_SERVICE_KEY", production_config)
        self.assertNotIn("amap.key", production_config)
        self.assertNotIn("AMAP_JS_", production_config)

        for phrase in (
            "itinerary_item_place",
            "PUT /web/itineraries/{itineraryId}/items/{itemId}/place",
            "GET /web/itineraries/{itineraryId}/days/{dayId}/map",
            "itinerary-map:route:v1",
            "TTL",
            "失败降级",
            "社区地图",
        ):
            with self.subTest(phrase=phrase):
                self.assertIn(phrase, map_document)

        source_root = ROOT / "business/src/main/java"
        for source in source_root.rglob("*.java"):
            if "itinerarymap/infrastructure/amap" in source.as_posix():
                continue
            with self.subTest(source=source):
                self.assertNotIn(
                    "itinerarymap.infrastructure.amap.dto",
                    source.read_text(encoding="utf-8"),
                )

    def test_ci_discovers_migrations_java_it_and_all_web_checks(self):
        workflow = (ROOT / ".github/workflows/ci.yml").read_text(encoding="utf-8")
        runner = (ROOT / "scripts/run_backend_integration.py").read_text(encoding="utf-8")

        self.assertIn("python3 -m unittest discover -s tests -t . -v", workflow)
        self.assertIn("python3 -m scripts.run_backend_integration --containers", workflow)
        self.assertIn("identity and itinerary HTTP integration tests", workflow)
        self.assertIn("npm test", workflow)
        self.assertIn("npm run build", workflow)
        self.assertIn("org.apache.maven.plugins:maven-failsafe-plugin:integration-test", runner)
        self.assertIn("org.apache.maven.plugins:maven-failsafe-plugin:verify", runner)
        self.assertNotIn("-Dit.test=", runner)

    def test_python_discovery_includes_daily_map_migration_contract(self):
        suite = unittest.defaultTestLoader.discover(
            str(ROOT / "tests"), top_level_dir=str(ROOT)
        )
        discovered = {test.id() for test in iter_tests(suite)}

        self.assertIn(
            "tests.scripts.test_itinerary_daily_map_migration."
            "ItineraryDailyMapMigrationTests.test_apply_converges_and_is_repeatable",
            discovered,
        )
        self.assertIn(
            "tests.scripts.test_itinerary_booking_reference_migration."
            "ItineraryBookingReferenceMigrationTests.test_apply_converges_and_is_repeatable",
            discovered,
        )
        self.assertIn(
            "tests.scripts.test_itinerary_collaboration_migration."
            "ItineraryCollaborationMigrationTests."
            "test_apply_converges_without_copying_the_owner_into_collaboration",
            discovered,
        )

    def test_booking_reference_has_a_single_data_and_boundary_contract(self):
        document = (ROOT / "docs/data/itinerary-booking-reference.md").read_text(encoding="utf-8")
        itinerary_document = (ROOT / "docs/data/itinerary.md").read_text(encoding="utf-8")
        integration_runner = (ROOT / "scripts/run_backend_integration.py").read_text(encoding="utf-8")
        itinerary_http_models = (
            ROOT / "business/src/main/java/com/jiawa/lyw/itinerary/api/ItineraryHttpModels.java"
        ).read_text(encoding="utf-8")
        production_config = (
            ROOT / "business/src/main/resources/application.properties.example"
        ).read_text(encoding="utf-8")
        environment_example = (ROOT / ".env.example").read_text(encoding="utf-8")

        for phrase in (
            "itinerary_booking_reference",
            "booking-reference:search:v1",
            "MANUAL_REQUIRED",
            "20260912_itinerary_booking_reference.sql",
            "READ_COMMITTED",
            "BookingReferenceApplicationService",
            "VITE_BOOKING_REFERENCE_*",
        ):
            with self.subTest(phrase=phrase):
                self.assertIn(phrase, document)
        self.assertIn("itinerary-booking-reference.md", itinerary_document)
        self.assertIn("BookingReferenceHttpIT", integration_runner)
        self.assertNotRegex(
            itinerary_http_models,
            r"(?i)provider|supplier|externalUrl|sourceUpdatedAt|bookingReference",
        )
        self.assertIn("BOOKING_REFERENCE_PROVIDER_TOKEN", environment_example)
        self.assertIn("BOOKING_REFERENCE_CANDIDATE_SIGNING_KEY", environment_example)
        self.assertNotIn("VITE_BOOKING_REFERENCE", environment_example)
        self.assertIn("app.booking-reference.provider-base-url", production_config)
        self.assertTrue((ROOT / "web/src/modules/itinerary-booking-reference/BookingReferencePanel.vue").is_file())

    def test_collaboration_has_a_single_data_and_boundary_contract(self):
        collaboration_document_path = ROOT / "docs/data/itinerary-collaboration.md"
        itinerary_document = (ROOT / "docs/data/itinerary.md").read_text(encoding="utf-8")
        integration_runner = (ROOT / "scripts/run_backend_integration.py").read_text(encoding="utf-8")

        self.assertTrue(collaboration_document_path.is_file())
        collaboration_document = collaboration_document_path.read_text(encoding="utf-8")
        documented_tables = {
            match.group(1)
            for match in re.finditer(
                r"^\| `([a-z_]+)` \|", collaboration_document, re.MULTILINE
            )
        }
        self.assertEqual(
            {
                "itinerary_collaboration_member",
                "itinerary_member_change",
                "itinerary_collaboration_command",
                "itinerary_collaboration_notification",
            },
            documented_tables,
        )
        for phrase in (
            "20260912_itinerary_collaboration.sql",
            "ItineraryCollaborationApplicationService",
            "ItineraryCollaborationHttpIT",
            "READ_COMMITTED",
            "owner_member_id",
            "IT-TEST-#21-",
        ):
            with self.subTest(phrase=phrase):
                self.assertIn(phrase, collaboration_document)
        self.assertIn("itinerary-collaboration.md", itinerary_document)
        self.assertIn("20260912_itinerary_collaboration.sql", itinerary_document)
        self.assertIn("ItineraryCollaborationHttpIT", integration_runner)

    def test_empty_database_baseline_excludes_provider_raw_columns(self):
        with temporary_schema(ITINERARY_DAILY_MAP_MIGRATION) as (mysql, schema):
            mysql.execute(
                (ROOT / "sql" / "travel_share.sql").read_text(encoding="utf-8"),
                database=schema,
            )

            raw_column_count = mysql.scalar(
                schema,
                "SELECT COUNT(*) FROM information_schema.columns "
                "WHERE table_schema = DATABASE() "
                "AND table_name = 'itinerary_item_place' "
                "AND column_name IN ('provider_json', 'amap_json', 'lng', 'lat', 'route_json');",
            )

            self.assertEqual("0", raw_column_count)

    def test_empty_database_baseline_keeps_supplier_fields_out_of_itinerary_core(self):
        with temporary_schema(ITINERARY_BOOKING_REFERENCE_MIGRATION) as (mysql, schema):
            mysql.execute(
                (ROOT / "sql" / "travel_share.sql").read_text(encoding="utf-8"),
                database=schema,
            )
            core_supplier_column_count = mysql.scalar(
                schema,
                "SELECT COUNT(*) FROM information_schema.columns "
                "WHERE table_schema = DATABASE() "
                "AND table_name IN ('itinerary', 'itinerary_item') "
                "AND column_name IN ('provider', 'supplier', 'external_url', 'source_updated_at');",
            )

            self.assertEqual("0", core_supplier_column_count)

    def test_empty_database_baseline_keeps_collaboration_owner_out_of_member_table(self):
        with temporary_schema(ITINERARY_COLLABORATION_MIGRATION) as (mysql, schema):
            mysql.execute(
                (ROOT / "sql" / "travel_share.sql").read_text(encoding="utf-8"),
                database=schema,
            )
            owner_column_count = mysql.scalar(
                schema,
                "SELECT COUNT(*) FROM information_schema.columns "
                "WHERE table_schema = DATABASE() "
                "AND table_name = 'itinerary_collaboration_member' "
                "AND column_name = 'owner_member_id';",
            )

            self.assertEqual("0", owner_column_count)


if __name__ == "__main__":
    unittest.main()
