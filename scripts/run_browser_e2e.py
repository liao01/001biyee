"""在一次性环境中启动后端、生成演示数据并运行 Playwright 浏览器旅程。

供 CI 的 browser-e2e 任务使用，也可在本机复现。后端只读取仓库中的
``application.properties.example``，所有类密钥取值在每次运行时随机生成，
外部服务指向不可达的本机端口，AI 规划与 AI 游记指向本进程内启动的回环 Dify 替身
（``scripts/e2e_dify_stub.py``），因此不需要也不会使用任何真实凭据。
数据库与 Redis 由调用方提供，且必须是回环地址上的一次性实例。
"""

import argparse
import base64
import hashlib
import hmac
import json
import re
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
from scripts.e2e_dify_stub import DifyStub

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


def use_dify_stub(env: dict, base_url: str) -> dict:
    """把 AI 规划与 AI 游记指向本机 Dify 替身；替身只接受本次随机生成的 API Key。"""
    if not base_url.startswith("http://127.0.0.1:"):
        raise SystemExit("the Dify stub must listen on loopback")
    env = dict(env)
    env.update({
        "DIFY_ITINERARY_BASE_URL": base_url,
        "DIFY_TRAVELOGUE_BASE_URL": base_url,
        "DIFY_TRAVELOGUE_API_KEY": env["DIFY_ITINERARY_API_KEY"],
        "DIFY_TRAVELOGUE_USER_HASH_KEY": secrets.token_urlsafe(24),
    })
    return env


def admin_token(secret: str, admin_id: int, login_name: str, now: int | None = None) -> str:
    """按后端 JwtUtil 的格式（HS256，密钥为 jwt.secret 的 UTF-8 字节）签发管理员令牌。

    只用于本次一次性环境：密钥由本脚本随机生成，令牌只经环境变量交给浏览器旅程，不写入文件。
    管理端登录需要图片验证码，浏览器旅程不经过登录页。
    """
    now = int(time.time()) if now is None else now

    def part(value: dict) -> str:
        raw = json.dumps(value, separators=(",", ":"), ensure_ascii=False).encode("utf-8")
        return base64.urlsafe_b64encode(raw).rstrip(b"=").decode("ascii")

    signing_input = part({"typ": "JWT", "alg": "HS256"}) + "." + part(
        # 字段名与 UserLoginResp 的字段一致（LoginName 首字母大写），后端按字段名把载荷转换回登录信息。
        {"iat": now - 1, "nbf": now - 1, "exp": now + 3600, "id": admin_id, "LoginName": login_name})
    signature = hmac.new(secret.encode("utf-8"), signing_input.encode("ascii"), hashlib.sha256).digest()
    return signing_input + "." + base64.urlsafe_b64encode(signature).rstrip(b"=").decode("ascii")


def create_admins(db_url: str, env: dict, label: str) -> dict:
    """在一次性数据库中登记两名无法登录的管理员：一名处理举报，另一名独立复核申诉。"""
    match = re.match(r"jdbc:mysql://(127\.0\.0\.1|localhost):(\d+)/([A-Za-z0-9_]+)", db_url)
    if not match:
        raise SystemExit("browser E2E may only use a loopback database")
    host, port, database = match.groups()
    admins = {"reviewer": 990000001, "appeal_reviewer": 990000002}
    rows = ",".join(
        f"({admin_id},'e2e-{role.replace('_', '-')}-{label}','{secrets.token_hex(16)}')" for role, admin_id in admins.items())
    mysql = shutil.which("mysql") or "mysql"
    subprocess.run(
        [mysql, "-h", host, "-P", port, "-u", env["DB_USERNAME"], database,
         "-e", f"INSERT INTO `user` (id, login_name, password) VALUES {rows}"],
        env=dict(env, MYSQL_PWD=env["DB_PASSWORD"]), check=True, capture_output=True)
    return {role: admin_token(env["JWT_SECRET"], admin_id, f"e2e-{role.replace('_', '-')}-{label}")
            for role, admin_id in admins.items()}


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

    with DifyStub(env["DIFY_ITINERARY_API_KEY"]) as dify, open(log_path, "w", encoding="utf-8") as log:
        env = use_dify_stub(env, dify.base_url)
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
            tokens = create_admins(args.db_url, env, label)
            e2e_env = dict(os.environ, E2E_DEMO_FILE=str(args.work_dir / f"demo-{label}.json"),
                           E2E_API_URL="http://127.0.0.1:8080", E2E_ADMIN_TOKEN=tokens["reviewer"],
                           E2E_APPEAL_REVIEWER_TOKEN=tokens["appeal_reviewer"],
                           E2E_MAIL_CAPTURE_DIR=str(args.work_dir / "mail"))
            return subprocess.run([npm, "run", "test:e2e"], cwd=PROJECT_ROOT / "web", env=e2e_env, check=False).returncode
        finally:
            backend.terminate()
            try:
                backend.wait(timeout=30)
            except subprocess.TimeoutExpired:
                backend.kill()


if __name__ == "__main__":
    sys.exit(main())
