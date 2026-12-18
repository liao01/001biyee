import json
import os
import re
import subprocess
import tempfile
import unittest
from pathlib import Path


PROJECT_ROOT = Path(__file__).resolve().parents[2]
COMPOSE_PATH = PROJECT_ROOT / "deploy" / "compose.yaml"
PRODUCTION_PROPERTIES = (
    PROJECT_ROOT / "business" / "src" / "main" / "resources" / "application-prod.properties"
)
CI_WORKFLOW = PROJECT_ROOT / ".github" / "workflows" / "ci.yml"
PREPARE_SERVER = PROJECT_ROOT / "scripts" / "deploy" / "prepare_server.sh"
VERIFY_SERVER = PROJECT_ROOT / "scripts" / "deploy" / "verify_server.sh"
NGINX_ROUTES = PROJECT_ROOT / "deploy" / "nginx" / "lyw-locations.conf.inc"
WEB_INDEX = PROJECT_ROOT / "web" / "index.html"
RUNTIME_CONFIG = PROJECT_ROOT / "web" / "public" / "runtime-config.js"
FRONTEND_DOCKERFILE = PROJECT_ROOT / "deploy" / "frontend" / "Dockerfile"
FRONTEND_NGINX_TEMPLATE = PROJECT_ROOT / "deploy" / "frontend" / "default.conf.template"
FRONTEND_RUNTIME_SCRIPT = PROJECT_ROOT / "deploy" / "frontend" / "40-runtime-config.sh"


class DeploymentComposeContractTests(unittest.TestCase):
    def load_compose_model(self, *profiles):
        with tempfile.TemporaryDirectory() as directory:
            runtime_env = Path(directory) / "runtime.env"
            runtime_env.write_text("", encoding="utf-8")
            env = os.environ.copy()
            env["LYW_RUNTIME_ENV_FILE"] = str(runtime_env)
            completed = subprocess.run(
                [
                    "docker",
                    "compose",
                    "-f",
                    str(COMPOSE_PATH),
                    *[argument for profile in profiles for argument in ("--profile", profile)],
                    "config",
                    "--format",
                    "json",
                ],
                cwd=PROJECT_ROOT,
                env=env,
                text=True,
                encoding="utf-8",
                capture_output=True,
                check=False,
            )
        self.assertEqual(0, completed.returncode, completed.stderr)
        return json.loads(completed.stdout)

    def test_compose_defines_private_healthy_single_server_topology(self):
        model = self.load_compose_model()
        services = model["services"]
        expected = {
            "lyw-mysql",
            "lyw-mongo",
            "lyw-redis",
            "lyw-storage-init",
            "lyw-backend",
            "lyw-frontend",
            "lyw-prometheus",
        }
        self.assertEqual(expected, set(services))

        for name in ("lyw-mysql", "lyw-mongo", "lyw-redis", "lyw-prometheus"):
            with self.subTest(service=name):
                self.assertNotIn("ports", services[name])

        for name in expected - {"lyw-storage-init"}:
            with self.subTest(service=name):
                self.assertEqual("unless-stopped", services[name]["restart"])
                self.assertIn("mem_limit", services[name])
                self.assertIn("healthcheck", services[name])

        backend_healthcheck = " ".join(services["lyw-backend"]["healthcheck"]["test"])
        self.assertIn("/lyw/actuator/health/readiness", backend_healthcheck)
        self.assertEqual(True, model["networks"]["lyw_internal"]["internal"])

    def test_search_is_opt_in_private_and_bounded(self):
        # 2GB 共存主机默认不能启动搜索；启用后也只能位于内部网络。
        self.assertNotIn("lyw-opensearch", self.load_compose_model()["services"])
        services = self.load_compose_model("search")["services"]
        search = services["lyw-opensearch"]
        self.assertNotIn("ports", search)
        self.assertEqual({"lyw_internal"}, set(search["networks"]))
        self.assertEqual("unless-stopped", search["restart"])
        self.assertIn("healthcheck", search)
        self.assertLessEqual(int(search["mem_limit"]), 1024 ** 3)
        self.assertIn("-Xmx512m", search["environment"]["OPENSEARCH_JAVA_OPTS"])
        self.assertNotIn("lyw-opensearch", services["lyw-backend"].get("depends_on", {}))

    def test_every_service_rotates_its_container_log(self):
        # 2026-12：lyw-mongo 崩溃重启写出 7GB 未轮转日志，写满 40GB 系统盘并拖垮所有容器。
        model = self.load_compose_model("search")
        for name, service in model["services"].items():
            with self.subTest(service=name):
                logging = service.get("logging", {})
                self.assertEqual("json-file", logging.get("driver"))
                options = logging.get("options", {})
                self.assertEqual("10m", options.get("max-size"))
                self.assertEqual("3", options.get("max-file"))

    def test_production_only_exposes_safe_actuator_endpoints(self):
        properties = PRODUCTION_PROPERTIES.read_text(encoding="utf-8")
        self.assertIn("management.endpoints.web.exposure.include=health,info,prometheus", properties)
        self.assertIn("management.endpoint.health.probes.enabled=true", properties)
        self.assertIn("management.endpoint.health.show-details=never", properties)
        self.assertNotIn("management.endpoints.web.exposure.include=*", properties)

    def test_ci_runs_migrations_security_and_compose_validation(self):
        workflow = CI_WORKFLOW.read_text(encoding="utf-8")
        self.assertIn("migration-tests:", workflow)
        self.assertIn("LYW_MIGRATION_TEST_DSN", workflow)
        self.assertIn("python3 -m scripts.run_backend_integration --containers", workflow)
        # The isolated service account must create/drop the per-test databases.
        self.assertIn("mysql://root:change-me@127.0.0.1:3306/lyw", workflow)
        self.assertIn('MYSQL_ROOT_HOST: "%"', workflow)
        self.assertIn("compose-contract:", workflow)
        self.assertIn("docker compose -f deploy/compose.yaml config --quiet", workflow)
        self.assertIn("scripts/security/scan_repository.py", workflow)

    def test_server_scripts_prepare_and_verify_prometheus(self):
        prepare = PREPARE_SERVER.read_text(encoding="utf-8")
        verify = VERIFY_SERVER.read_text(encoding="utf-8")

        self.assertIn("/opt/lyw/data/prometheus", prepare)
        self.assertIn("-o 65534 -g 65534", prepare)
        self.assertIn("-o 1000 -g 1000 -m 750 /opt/lyw/data/opensearch", prepare)
        self.assertIn("lyw-prometheus", verify)

    def test_public_nginx_does_not_proxy_actuator_endpoints(self):
        routes = NGINX_ROUTES.read_text(encoding="utf-8")

        self.assertIn("location ^~ /business/lyw/actuator/", routes)
        self.assertIn("return 404;", routes)

    def test_frontend_map_runtime_config_keeps_all_secrets_out_of_public_assets(self):
        index = WEB_INDEX.read_text(encoding="utf-8")
        runtime_config = RUNTIME_CONFIG.read_text(encoding="utf-8")
        compose = COMPOSE_PATH.read_text(encoding="utf-8")
        dockerfile = FRONTEND_DOCKERFILE.read_text(encoding="utf-8")
        nginx_template = FRONTEND_NGINX_TEMPLATE.read_text(encoding="utf-8")
        runtime_script = FRONTEND_RUNTIME_SCRIPT.read_text(encoding="utf-8")

        self.assertNotRegex(index, r"[?&]key=")
        self.assertNotIn("securityJsCode", index)
        self.assertNotRegex(index, r"\b[a-fA-F0-9]{32}\b")
        self.assertEqual("window.__LYW_RUNTIME_CONFIG__ = {};\n", runtime_config)
        self.assertNotIn("AMAP_JS_SECURITY_CODE", runtime_config)
        self.assertIn("AMAP_JS_KEY", runtime_script)
        self.assertNotIn("AMAP_JS_SECURITY_CODE", runtime_script)
        self.assertIn("AMAP_JS_SECURITY_CODE", nginx_template)
        self.assertIn("NGINX_ENVSUBST_FILTER", compose)
        self.assertIn("AMAP_JS_SECURITY_CODE", compose)
        self.assertIn("COPY --chmod=755 deploy/frontend/40-runtime-config.sh", dockerfile)
        self.assertIn("/etc/nginx/templates/default.conf.template", dockerfile)


    def test_frontend_revalidates_pages_and_caches_only_hashed_assets(self):
        nginx_template = FRONTEND_NGINX_TEMPLATE.read_text(encoding="utf-8")

        for app in ("travel", "travel-admin"):
            page_block = re.search(
                rf"location /{app}/ \{{(.*?)\}}", nginx_template, re.S
            )
            asset_block = re.search(
                rf"location /{app}/assets/ \{{(.*?)\}}", nginx_template, re.S
            )
            self.assertIsNotNone(page_block, app)
            self.assertIsNotNone(asset_block, app)
            self.assertIn('add_header Cache-Control "no-cache" always;', page_block.group(1))
            self.assertIn(f"/{app}/index.html", page_block.group(1))
            self.assertIn("immutable", asset_block.group(1))
            self.assertIn("try_files $uri =404;", asset_block.group(1))
            self.assertNotIn("index.html", asset_block.group(1))

if __name__ == "__main__":
    unittest.main()
