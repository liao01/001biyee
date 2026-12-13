"""浏览器旅程运行器与 CI 任务的离线契约：不启动后端、浏览器或数据库。"""

import re
import tempfile
import unittest
from pathlib import Path

from scripts.run_browser_e2e import (
    EXAMPLE_CONFIG, SECRET_VARIABLES, UNREACHABLE, backend_environment, find_jar, prepare_config,
)

ROOT = Path(__file__).resolve().parents[2]
DB_URL = "jdbc:mysql://127.0.0.1:3306/travel_share?characterEncoding=UTF8"


def environment(base=None, work_dir=Path("work"), db_url=DB_URL, redis_host="127.0.0.1"):
    return backend_environment(base or {}, work_dir, db_url, redis_host, "6379")


class BackendEnvironmentTests(unittest.TestCase):
    def test_secret_values_are_random_for_every_run(self):
        first, second = environment(), environment()
        for name in SECRET_VARIABLES + ("JWT_SECRET",):
            self.assertTrue(first[name])
            self.assertNotEqual(first[name], second[name], name)

    def test_external_services_point_to_an_unreachable_loopback_port(self):
        env = environment({"DISCOVERY_ENABLED": "true", "MODERATION_PROVIDER_URL": "https://moderation.example.com",
                           "SPRING_PROFILES_ACTIVE": "prod"})
        for name in ("DEEPSEEK_BASE_URL", "DIFY_ITINERARY_BASE_URL", "AMAP_WEB_SERVICE_BASE_URL"):
            self.assertEqual(UNREACHABLE, env[name])
        self.assertTrue(env["MONGODB_URI"].startswith("mongodb://127.0.0.1:9/"))
        # 继承的真实服务开关被移除；prod profile 会拒绝邮件捕获，也被移除。
        for name in ("DISCOVERY_ENABLED", "MODERATION_PROVIDER_URL", "SPRING_PROFILES_ACTIVE"):
            self.assertNotIn(name, env)

    def test_mail_is_captured_locally_and_cookies_work_over_local_http(self):
        env = environment(work_dir=Path("work"))
        self.assertEqual(str(Path("work") / "mail"), env["APP_IDENTITY_MAIL_CAPTURE_DIR"])
        self.assertEqual("false", env["IDENTITY_COOKIE_SECURE"])
        self.assertEqual("127.0.0.1", env["SERVER_ADDRESS"])

    def test_only_loopback_data_stores_are_accepted(self):
        with self.assertRaises(SystemExit):
            environment(db_url="jdbc:mysql://db.example.com:3306/travel_share")
        with self.assertRaises(SystemExit):
            environment(db_url="jdbc:mysql://127.0.0.1.example.com:3306/travel_share")
        with self.assertRaises(SystemExit):
            environment(redis_host="10.0.0.5")


class BackendFilesTests(unittest.TestCase):
    def test_backend_reads_only_a_copy_of_the_committed_example_config(self):
        with tempfile.TemporaryDirectory() as directory:
            config = prepare_config(Path(directory))
            self.assertEqual("application.properties", config.name)
            self.assertEqual(EXAMPLE_CONFIG.read_bytes(), config.read_bytes())

    def test_finds_the_single_executable_jar(self):
        with tempfile.TemporaryDirectory() as directory:
            target = Path(directory)
            (target / "business-0.0.1-SNAPSHOT.jar").touch()
            (target / "business-0.0.1-SNAPSHOT.jar.original").touch()
            self.assertEqual("business-0.0.1-SNAPSHOT.jar", find_jar(target).name)
            (target / "business-0.0.2-SNAPSHOT.jar").touch()
            with self.assertRaises(SystemExit):
                find_jar(target)


class BrowserE2eCiContractTests(unittest.TestCase):
    def job(self) -> str:
        workflow = (ROOT / ".github/workflows/ci.yml").read_text(encoding="utf-8")
        match = re.search(r"^  browser-e2e:\n(.*?)(?=^  [a-z][a-z-]*:\n|\Z)", workflow, re.MULTILINE | re.DOTALL)
        self.assertIsNotNone(match, "CI must define the browser-e2e job")
        return match.group(1)

    def test_job_runs_the_journeys_through_the_runner_with_disposable_services(self):
        job = self.job()
        self.assertIn("python3 -m scripts.run_browser_e2e", job)
        self.assertIn("npx playwright install --with-deps chromium", job)
        self.assertIn("< sql/travel_share.sql", job)
        self.assertIn("image: mysql:8.4.6", job)
        self.assertIn("image: redis:7.4.5-alpine", job)
        for port in re.findall(r"^\s+- (\S+:\d+:\d+)$", job, re.MULTILINE):
            self.assertTrue(port.startswith("127.0.0.1:"), port)

    def test_job_uses_its_own_maven_cache_key(self):
        self.assertIn("key: maven-browser-e2e-", self.job())

    def test_job_never_uploads_demo_credentials(self):
        job = self.job()
        upload = job[job.index("Upload browser journey evidence"):]
        self.assertIn("if: failure()", upload)
        self.assertNotIn("demo-", upload.split("path:", 1)[1])
        self.assertNotIn(".demo/e2e/\n", upload)

    def test_job_contains_no_real_secret_material(self):
        job = self.job()
        for name in SECRET_VARIABLES + ("JWT_SECRET",):
            self.assertNotIn(name, job)
        self.assertNotIn("secrets.", job)


if __name__ == "__main__":
    unittest.main()
