"""演示数据生成器的离线测试：不启动后端，不写数据库。"""

import datetime as dt
import json
import tempfile
import unittest
from pathlib import Path

from scripts.seed_demo_data import (
    SeedError, captured_token, demo_email, local_instant, new_password, plan_trips, require_loopback,
)

PROJECT_ROOT = Path(__file__).resolve().parents[2]


class DemoSeedPlanTests(unittest.TestCase):
    def test_trip_dates_are_relative_to_today(self):
        today = dt.date(2026, 12, 13)
        trips = plan_trips(today, "t1")
        active, done, planned = trips["in_progress"], trips["completed"], trips["planned"]
        self.assertTrue(active.start < today < active.end)
        self.assertTrue(done.end < today)
        self.assertTrue(planned.start > today)
        # 治理旅程使用独立的已完成行程，不与其他旅程共享公开版本。
        governed = trips["governance"]
        self.assertTrue(governed.end < done.start)
        self.assertTrue(all(trip.title.startswith("演示-t1-") for trip in trips.values()))
        self.assertEqual(len(trips), len({trip.title for trip in trips.values()}))

    def test_only_loopback_backends_are_accepted(self):
        for url in ("http://127.0.0.1:8080/lyw", "http://localhost:8080/lyw/", "http://[::1]:8080/lyw", "http://app.localhost/lyw"):
            self.assertEqual(url.rstrip("/"), require_loopback(url))
        for url in ("https://example.com/lyw", "http://10.0.0.5:8080/lyw", "http://127.0.0.1.example.com/", "ftp://127.0.0.1/"):
            with self.assertRaises(SeedError):
                require_loopback(url)

    def test_demo_identities_are_recognisable_and_passwords_meet_policy(self):
        self.assertEqual("demo-t1-owner@example.test", demo_email("t1", "owner"))
        password = new_password()
        self.assertGreaterEqual(len(password), 10)
        self.assertTrue(any(c.isalpha() for c in password) and any(c.isdigit() for c in password))
        self.assertNotEqual(password, new_password())

    def test_local_visit_time_is_converted_to_utc(self):
        self.assertEqual("2026-12-03T02:00:00Z", local_instant(dt.date(2026, 12, 3), 10))


class CapturedMailTests(unittest.TestCase):
    def test_reads_the_latest_token_for_the_matching_address_and_kind(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            mails = [
                ("1-a.json", "VERIFY_EMAIL", "other@example.test", "x"),
                ("2-b.json", "VERIFY_EMAIL", "demo@example.test", "old"),
                ("3-c.json", "RESET_PASSWORD", "demo@example.test", "reset"),
                ("4-d.json", "VERIFY_EMAIL", "demo@example.test", "new"),
            ]
            for name, kind, email, token in mails:
                (root / name).write_text(json.dumps({
                    "kind": kind, "email": email, "link": "http://localhost:5173/verify-email?token=" + token}), encoding="utf-8")
            (root / "5-e.tmp").write_text("partial", encoding="utf-8")
            self.assertEqual("new", captured_token(root, "demo@example.test", "VERIFY_EMAIL", timeout=0))

    def test_missing_capture_fails_with_a_configuration_hint(self):
        with tempfile.TemporaryDirectory() as directory:
            with self.assertRaisesRegex(SeedError, "mail-capture-dir"):
                captured_token(Path(directory), "demo@example.test", "VERIFY_EMAIL", timeout=0)


class MailCaptureIsNeverDeployedTests(unittest.TestCase):
    def test_production_configuration_does_not_enable_mail_capture(self):
        candidates = [
            PROJECT_ROOT / "business/src/main/resources/application-prod.properties",
            PROJECT_ROOT / ".env.example",
            *sorted((PROJECT_ROOT / "deploy").rglob("*")),
        ]
        for path in candidates:
            if path.is_file():
                text = path.read_text(encoding="utf-8", errors="ignore").lower()
                self.assertNotIn("mail-capture", text, path)
                self.assertNotIn("mailcapture", text, path)
                self.assertNotIn("mail_capture", text, path)

    def test_demo_results_are_git_ignored(self):
        self.assertIn("/.demo/", (PROJECT_ROOT / ".gitignore").read_text(encoding="utf-8").splitlines())


if __name__ == "__main__":
    unittest.main()
