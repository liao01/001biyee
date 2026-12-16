"""浏览器旅程运行器与 CI 任务的离线契约：不启动后端、浏览器或数据库。"""

import re
import tempfile
import unittest
from pathlib import Path

import base64
import hashlib
import hmac
import json
import secrets
from unittest import mock

from scripts.run_browser_e2e import (
    EXAMPLE_CONFIG, SECRET_VARIABLES, UNREACHABLE, admin_token, backend_environment, create_admins, find_jar,
    prepare_config, use_dify_stub,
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


class DifyStubWiringTests(unittest.TestCase):
    def test_ai_planning_and_travelogue_use_the_loopback_stub_with_the_run_key(self):
        base = environment()
        env = use_dify_stub(base, "http://127.0.0.1:40123")
        self.assertEqual("http://127.0.0.1:40123", env["DIFY_ITINERARY_BASE_URL"])
        self.assertEqual("http://127.0.0.1:40123", env["DIFY_TRAVELOGUE_BASE_URL"])
        self.assertEqual(base["DIFY_ITINERARY_API_KEY"], env["DIFY_TRAVELOGUE_API_KEY"])
        self.assertTrue(env["DIFY_TRAVELOGUE_USER_HASH_KEY"])
        self.assertEqual(UNREACHABLE, base["DIFY_ITINERARY_BASE_URL"], "the input environment is not mutated")

    def test_the_stub_must_be_on_loopback(self):
        for url in ("http://dify.example.com", "http://127.0.0.1.example.com:80", "https://127.0.0.1:1"):
            with self.assertRaises(SystemExit):
                use_dify_stub(environment(), url)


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


def decode(segment: str) -> dict:
    return json.loads(base64.urlsafe_b64decode(segment + "=" * (-len(segment) % 4)))


class AdminTokenTests(unittest.TestCase):
    # 每次运行随机生成，测试只校验格式与签名算法。
    SECRET = secrets.token_urlsafe(32)

    def test_token_matches_the_backend_admin_login_format(self):
        header, payload, signature = admin_token(self.SECRET, 990000001, "e2e-reviewer-x", now=1_000_000).split(".")
        self.assertEqual({"typ": "JWT", "alg": "HS256"}, decode(header))
        claims = decode(payload)
        # UserLoginResp 的字段是 LoginName；后端按字段名还原，写成 loginName 会被拒绝。
        self.assertEqual({"iat", "nbf", "exp", "id", "LoginName"}, set(claims))
        self.assertEqual((990000001, "e2e-reviewer-x"), (claims["id"], claims["LoginName"]))
        self.assertTrue(claims["iat"] <= 1_000_000 < claims["exp"] <= 1_000_000 + 3600)
        expected = hmac.new(self.SECRET.encode(), f"{header}.{payload}".encode(), hashlib.sha256).digest()
        self.assertEqual(base64.urlsafe_b64encode(expected).rstrip(b"=").decode(), signature)

    def test_admins_are_only_created_in_a_loopback_database(self):
        env = {"DB_USERNAME": "root", "DB_PASSWORD": "change-me", "JWT_SECRET": self.SECRET}
        with mock.patch("scripts.run_browser_e2e.subprocess.run") as run:
            with self.assertRaises(SystemExit):
                create_admins("jdbc:mysql://db.example.com:3306/travel_share", env, "x")
            run.assert_not_called()
            tokens = create_admins("jdbc:mysql://127.0.0.1:3306/travel_share?characterEncoding=UTF8", env, "x")
        self.assertEqual({"reviewer", "appeal_reviewer"}, set(tokens))
        self.assertNotEqual(tokens["reviewer"], tokens["appeal_reviewer"])
        command = run.call_args.args[0]
        # 口令只经 MYSQL_PWD 传入子进程，不出现在命令行参数中。
        self.assertNotIn("change-me", " ".join(command))
        self.assertEqual("change-me", run.call_args.kwargs["env"]["MYSQL_PWD"])
        self.assertIn("INSERT INTO `user`", command[-1])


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
