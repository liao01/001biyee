"""在一次性环境中启动后端、生成演示数据并运行 Playwright 浏览器旅程。

供 CI 的 browser-e2e 任务使用，也可在本机复现。后端只读取仓库中的
``application.properties.example``，所有类密钥取值在每次运行时随机生成，
所有外部服务指向不可达的本机端口，因此不需要也不会使用任何真实凭据。
数据库与 Redis 由调用方提供，且必须是回环地址上的一次性实例。
"""

import argparse
import base64
import os
import secrets
import shutil
import subprocess
import sys
import time
from pathlib import Path
from urllib.error import HTTPError, URLError
from urllib.request import urlopen

from scripts import seed_demo_data

PROJECT_ROOT = Path(__file__).resolve().parents[1]
EXAMPLE_CONFIG = PROJECT_ROOT / "business/src/main/resources/application.properties.example"
UNREACHABLE = "http://127.0.0.1:9"
SECRET_VARIABLES = (
    "MAIL_AUTH_CODE", "DEEPSEEK_API_KEY", "DASHSCOPE_API_KEY", "DIFY_ITINERARY_API_KEY",
    "DIFY_ITINERARY_USER_HASH_KEY", "AMAP_WEB_SERVICE_KEY",
)


def find_jar(target: Path) -> Path:
    jars = [jar for jar in sorted(target.glob("business-*.jar")) if not jar.name.endswith(".original")]
    if len(jars) != 1:
        raise SystemExit(f"expected exactly one business jar in {target}, found {len(jars)}")
    return jars[0]


def backend_environment(base: dict, work_dir: Path, db_url: str, redis_host: str, redis_port: str) -> dict:
    """后端子进程环境：随机一次性密钥，外部服务全部指向不可达地址。"""
    if not (db_url.startswith("jdbc:mysql://127.0.0.1:") or db_url.startswith("jdbc:mysql://localhost:")):
        raise SystemExit("browser E2E may only use a loopback database")
    if redis_host not in ("127.0.0.1", "localhost"):
        raise SystemExit("browser E2E may only use a loopback Redis")
    env = dict(base)
    env.update({
        "DB_URL": db_url,
        "REDIS_HOST": redis_host,
        "REDIS_PORT": redis_port,
        "REDIS_PASSWORD": base.get("REDIS_PASSWORD", ""),
        "JWT_SECRET": base64.b64encode(secrets.token_bytes(32)).decode("ascii"),
        "MAIL_USERNAME": "e2e-sender@example.test",
        "DEEPSEEK_BASE_URL": UNREACHABLE,
        "DIFY_ITINERARY_BASE_URL": UNREACHABLE,
        "AMAP_WEB_SERVICE_BASE_URL": UNREACHABLE,
        "MONGODB_URI": "mongodb://127.0.0.1:9/e2e",
        "APP_PUBLIC_URL": "http://localhost:5173",
        "IDENTITY_COOKIE_SECURE": "false",
        "APP_IDENTITY_MAIL_CAPTURE_DIR": str(work_dir / "mail"),
        "APP_STORAGE_UPLOAD_DIR": str(work_dir / "uploads"),
        "SERVER_ADDRESS": "127.0.0.1",
    })
    for name in SECRET_VARIABLES:
        env[name] = secrets.token_urlsafe(24)
    # 发现、内容安全、预订参考与 AI 游记保持示例配置中的空默认值：分别关闭或降级为人工处理。
    for name in ("DISCOVERY_ENABLED", "MODERATION_PROVIDER_URL", "BOOKING_REFERENCE_PROVIDER_BASE_URL", "DIFY_TRAVELOGUE_BASE_URL"):
        env.pop(name, None)
    env.pop("SPRING_PROFILES_ACTIVE", None)
    return env


def prepare_config(work_dir: Path) -> Path:
    config_dir = work_dir / "config"
    config_dir.mkdir(parents=True, exist_ok=True)
    shutil.copyfile(EXAMPLE_CONFIG, config_dir / "application.properties")
    return config_dir / "application.properties"


def wait_until_ready(process: subprocess.Popen, base_url: str, timeout: float) -> None:
    deadline = time.monotonic() + timeout
    probe = base_url + "/web/discovery/types"
    while time.monotonic() < deadline:
        if process.poll() is not None:
            raise SystemExit(f"backend exited early with code {process.returncode}")
        try:
            with urlopen(probe, timeout=3):
                return
        except HTTPError:
            return  # 有 HTTP 响应即说明应用已接受请求。
        except (URLError, OSError):
            time.sleep(1)
    raise SystemExit("backend did not become ready in time")


def main(argv=None) -> int:
    parser = argparse.ArgumentParser(description="Run Playwright journeys against a freshly started local backend")
    parser.add_argument("--jar", type=Path, help="backend jar; defaults to business/target/business-*.jar")
    parser.add_argument("--db-url", default="jdbc:mysql://127.0.0.1:3306/travel_share?characterEncoding=UTF8&serverTimezone=Asia/Shanghai")
    parser.add_argument("--redis-host", default="127.0.0.1")
    parser.add_argument("--redis-port", default="6379")
    parser.add_argument("--work-dir", type=Path, default=PROJECT_ROOT / ".demo" / "e2e")
    parser.add_argument("--ready-timeout", type=float, default=120)
    args = parser.parse_args(argv)
    if not os.environ.get("DB_USERNAME") or "DB_PASSWORD" not in os.environ:
        parser.error("DB_USERNAME and DB_PASSWORD must be provided for the disposable database")

    jar = args.jar or find_jar(PROJECT_ROOT / "business" / "target")
    args.work_dir.mkdir(parents=True, exist_ok=True)
    config = prepare_config(args.work_dir)
    env = backend_environment(os.environ, args.work_dir, args.db_url, args.redis_host, args.redis_port)
    log_path = args.work_dir / "backend.log"
    base_url = "http://127.0.0.1:8080/lyw"
    java = shutil.which("java") or "java"
    npm = shutil.which("npm") or "npm"

    with open(log_path, "w", encoding="utf-8") as log:
        backend = subprocess.Popen(
            # 只读取复制出来的示例配置，忽略构建时可能打入 jar 的本地配置。
            [java, "-jar", str(jar), f"--spring.config.location=file:{config.as_posix()}"],
            cwd=PROJECT_ROOT, env=env, stdout=log, stderr=subprocess.STDOUT,
        )
        try:
            wait_until_ready(backend, base_url, args.ready_timeout)
            label = "e2e" + time.strftime("%Y%m%d%H%M%S")
            if seed_demo_data.main(["--base-url", base_url, "--mail-capture-dir", str(args.work_dir / "mail"),
                                    "--label", label, "--output-dir", str(args.work_dir)]) != 0:
                return 1
            e2e_env = dict(os.environ, E2E_DEMO_FILE=str(args.work_dir / f"demo-{label}.json"))
            return subprocess.run([npm, "run", "test:e2e"], cwd=PROJECT_ROOT / "web", env=e2e_env, check=False).returncode
        finally:
            backend.terminate()
            try:
                backend.wait(timeout=30)
            except subprocess.TimeoutExpired:
                backend.kill()


if __name__ == "__main__":
    sys.exit(main())
