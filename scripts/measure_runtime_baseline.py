"""在一次性本机环境中测量关键接口的运行时基线。

流程与浏览器旅程一致：只用仓库示例配置启动后端（随机一次性密钥、外部服务不可达），
通过公开接口生成演示数据，然后对关键接口发送固定数量的并发请求（发现页依赖可选的 OpenSearch，
不在本基线内），记录客户端延迟分布、
错误率，以及后端 Prometheus 指标中的 JVM 内存、线程和连接池占用。

结果只代表本机一次性环境，不代表任何线上环境的容量。结果文件写入被 Git 忽略的目录，
不包含口令或令牌。
"""

import argparse
import datetime as dt
import json
import math
import os
import re
import shutil
import statistics
import subprocess
import sys
import threading
import time
import uuid
from concurrent.futures import ThreadPoolExecutor
from dataclasses import dataclass
from pathlib import Path
from urllib.error import HTTPError, URLError
from urllib.request import Request, urlopen

from scripts import run_browser_e2e, seed_demo_data

PROJECT_ROOT = Path(__file__).resolve().parents[1]
PROMETHEUS_GAUGES = {
    "jvm_memory_used_bytes{area=\"heap\"}": "heap_used_bytes",
    "jvm_memory_used_bytes{area=\"nonheap\"}": "nonheap_used_bytes",
    "jvm_threads_live_threads": "live_threads",
    "hikaricp_connections_active": "db_connections_active",
    "hikaricp_connections_max": "db_connections_max",
    "hikaricp_connections_pending": "db_connections_pending",
}


@dataclass(frozen=True)
class Endpoint:
    name: str
    method: str
    path: str
    role: str | None  # None 表示匿名请求
    body_factory: object = None


def percentile(samples: list[float], fraction: float) -> float:
    """最近秩法百分位；样本为空时返回 0。"""
    if not samples:
        return 0.0
    ordered = sorted(samples)
    rank = max(1, math.ceil(fraction * len(ordered)))
    return ordered[rank - 1]


def summarize(name: str, latencies_ms: list[float], errors: int, elapsed_s: float) -> dict:
    total = len(latencies_ms) + errors
    return {
        "endpoint": name,
        "requests": total,
        "errors": errors,
        "error_rate": round(errors / total, 4) if total else 0.0,
        "throughput_rps": round(total / elapsed_s, 1) if elapsed_s > 0 else 0.0,
        "p50_ms": round(percentile(latencies_ms, 0.50), 1),
        "p95_ms": round(percentile(latencies_ms, 0.95), 1),
        "p99_ms": round(percentile(latencies_ms, 0.99), 1),
        "max_ms": round(max(latencies_ms), 1) if latencies_ms else 0.0,
        "mean_ms": round(statistics.fmean(latencies_ms), 1) if latencies_ms else 0.0,
    }


def parse_prometheus(text: str) -> dict:
    """按区域把 JVM 内存求和，其余指标取首个样本；未出现的指标不写入结果。"""
    values: dict[str, float] = {}
    for line in text.splitlines():
        if not line or line.startswith("#"):
            continue
        match = re.match(r"([a-zA-Z_:]+)(\{[^}]*\})?\s+([-0-9.eE+]+|NaN)$", line)
        if not match:
            continue
        metric, labels, raw = match.group(1), match.group(2) or "", match.group(3)
        if raw == "NaN":
            continue
        value = float(raw)
        if metric == "jvm_memory_used_bytes":
            area = re.search(r'area="([a-z]+)"', labels)
            key = f'jvm_memory_used_bytes{{area="{area.group(1)}"}}' if area else None
            if key in PROMETHEUS_GAUGES:
                values[PROMETHEUS_GAUGES[key]] = values.get(PROMETHEUS_GAUGES[key], 0.0) + value
        elif metric in PROMETHEUS_GAUGES and PROMETHEUS_GAUGES[metric] not in values:
            values[PROMETHEUS_GAUGES[metric]] = value
    return values


class Client:
    def __init__(self, base_url: str):
        self.base_url = seed_demo_data.require_loopback(base_url)

    def request(self, method: str, path: str, token: str | None = None, body=None,
                accept: str = "application/json") -> tuple[int, bytes]:
        data = None if body is None else json.dumps(body, ensure_ascii=False).encode("utf-8")
        request = Request(self.base_url + path, data=data, method=method)
        request.add_header("Accept", accept)
        if data is not None:
            request.add_header("Content-Type", "application/json")
        if token:
            request.add_header("Authorization", "Bearer " + token)
        try:
            with urlopen(request, timeout=30) as response:
                return response.status, response.read()
        except HTTPError as error:
            return error.code, error.read()

    def login(self, email: str, password: str) -> str:
        status, raw = self.request("POST", "/web/identity/login", body={"email": email, "password": password})
        payload = json.loads(raw.decode("utf-8")) if raw else {}
        if status != 200 or payload.get("success") is False:
            raise SystemExit(f"demo login failed with HTTP {status}")
        return payload["content"]["accessToken"]


def succeeded(status: int, raw: bytes) -> bool:
    if status != 200:
        return False
    try:
        return json.loads(raw.decode("utf-8")).get("success") is not False
    except ValueError:
        return False


def endpoints(demo: dict, visit_at) -> list[Endpoint]:
    trips = demo["itineraries"]
    active, done = trips["in_progress"], trips["completed"]

    def visit_body():
        command = str(uuid.uuid4())
        return {"commandId": command, "plannedItemId": None, "placeName": "基线测量",
                "experience": "运行时基线测量写入的到访记录。", "visitedAt": visit_at()}

    return [
        Endpoint("identity.me", "GET", "/web/identity/me", "owner"),
        Endpoint("itinerary.list", "GET", "/web/itineraries", "owner"),
        Endpoint("itinerary.shared", "GET", "/web/itineraries/shared", "companion"),
        Endpoint("itinerary.detail", "GET", f"/web/itineraries/{active}", "owner"),
        Endpoint("collaboration.members", "GET", f"/web/itineraries/{active}/members", "owner"),
        Endpoint("execution.overview", "GET", f"/web/itineraries/{active}/execution-overview", "owner"),
        Endpoint("execution.comparison", "GET", f"/web/itineraries/{done}/execution-comparison", "owner"),
        Endpoint("expense.overview", "GET", f"/web/itineraries/{active}/expenses", "owner"),
        Endpoint("recommendation.list", "GET", "/web/recommendations", "owner"),
        Endpoint("execution.record (write)", "POST", f"/web/itineraries/{active}/execution-records", "companion", visit_body),
    ]


def measure(client: Client, endpoint: Endpoint, tokens: dict, requests: int, concurrency: int, warmup: int) -> dict:
    token = tokens.get(endpoint.role) if endpoint.role else None

    def once() -> tuple[float | None, bool]:
        body = endpoint.body_factory() if endpoint.body_factory else None
        started = time.perf_counter()
        try:
            status, raw = client.request(endpoint.method, endpoint.path, token, body)
        except (URLError, OSError):
            return None, False
        return (time.perf_counter() - started) * 1000, succeeded(status, raw)

    for _ in range(warmup):
        once()
    latencies, errors, lock = [], 0, threading.Lock()

    def record(_):
        nonlocal errors
        elapsed, ok = once()
        with lock:
            if ok and elapsed is not None:
                latencies.append(elapsed)
            else:
                errors += 1

    started = time.perf_counter()
    with ThreadPoolExecutor(max_workers=concurrency) as pool:
        list(pool.map(record, range(requests)))
    return summarize(endpoint.name, latencies, errors, time.perf_counter() - started)


def scrape(client: Client) -> dict:
    # Accept 为 JSON 时 Prometheus 端点不返回文本格式。
    status, raw = client.request("GET", "/actuator/prometheus", accept="text/plain")
    if status != 200:
        return {"scrape_status": status}
    return parse_prometheus(raw.decode("utf-8"))


def run_measurements(client: Client, demo: dict, requests: int, concurrency: int, warmup: int) -> dict:
    tokens = {role: client.login(account["email"], account["password"]) for role, account in demo["accounts"].items()}
    # 与演示数据生成器一致的 UTC 时刻格式；到访时间取当前时刻，落在进行中行程的日期内。
    visit_at = lambda: dt.datetime.now(dt.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
    before = scrape(client)
    results = [measure(client, endpoint, tokens, requests, concurrency, warmup)
               for endpoint in endpoints(demo, visit_at)]
    return {"resources_before": before, "resources_after": scrape(client), "endpoints": results}


def format_table(results: list[dict]) -> str:
    header = "| 接口 | 请求数 | 错误率 | 吞吐 (次/秒) | p50 (ms) | p95 (ms) | p99 (ms) | 最大 (ms) |"
    rows = [header, "|---|---:|---:|---:|---:|---:|---:|---:|"]
    for item in results:
        rows.append(f"| `{item['endpoint']}` | {item['requests']} | {item['error_rate']:.2%} | {item['throughput_rps']} | "
                    f"{item['p50_ms']} | {item['p95_ms']} | {item['p99_ms']} | {item['max_ms']} |")
    return "\n".join(rows)


def main(argv=None) -> int:
    parser = argparse.ArgumentParser(description="Measure a local runtime baseline against a freshly started backend")
    parser.add_argument("--jar", type=Path)
    parser.add_argument("--db-url", default="jdbc:mysql://127.0.0.1:3306/travel_share?characterEncoding=UTF8&serverTimezone=Asia/Shanghai")
    parser.add_argument("--redis-host", default="127.0.0.1")
    parser.add_argument("--redis-port", default="6379")
    parser.add_argument("--work-dir", type=Path, default=PROJECT_ROOT / ".demo" / "baseline")
    parser.add_argument("--requests", type=int, default=300, help="measured requests per endpoint")
    parser.add_argument("--concurrency", type=int, default=8)
    parser.add_argument("--warmup", type=int, default=30, help="unmeasured requests per endpoint")
    parser.add_argument("--ready-timeout", type=float, default=120)
    args = parser.parse_args(argv)
    if hasattr(sys.stdout, "reconfigure"):
        sys.stdout.reconfigure(encoding="utf-8")
    if not os.environ.get("DB_USERNAME") or "DB_PASSWORD" not in os.environ:
        parser.error("DB_USERNAME and DB_PASSWORD must be provided for the disposable database")
    if args.requests < 1 or args.concurrency < 1 or args.warmup < 0:
        parser.error("--requests and --concurrency must be positive")

    jar = args.jar or run_browser_e2e.find_jar(PROJECT_ROOT / "business" / "target")
    args.work_dir.mkdir(parents=True, exist_ok=True)
    config = run_browser_e2e.prepare_config(args.work_dir)
    env = run_browser_e2e.backend_environment(os.environ, args.work_dir, args.db_url, args.redis_host, args.redis_port)
    # 只为本次回环地址上的测量暴露健康与 Prometheus 指标。
    env["MANAGEMENT_ENDPOINTS_WEB_EXPOSURE_INCLUDE"] = "health,prometheus"
    base_url = "http://127.0.0.1:8080/lyw"
    java = shutil.which("java") or "java"

    with open(args.work_dir / "backend.log", "w", encoding="utf-8") as log:
        backend = subprocess.Popen(
            [java, "-jar", str(jar), f"--spring.config.location=file:{config.as_posix()}"],
            cwd=PROJECT_ROOT, env=env, stdout=log, stderr=subprocess.STDOUT,
        )
        try:
            run_browser_e2e.wait_until_ready(backend, base_url, args.ready_timeout)
            label = "baseline" + time.strftime("%Y%m%d%H%M%S")
            if seed_demo_data.main(["--base-url", base_url, "--mail-capture-dir", str(args.work_dir / "mail"),
                                    "--label", label, "--output-dir", str(args.work_dir)]) != 0:
                return 1
            demo = json.loads((args.work_dir / f"demo-{label}.json").read_text(encoding="utf-8"))
            report = run_measurements(Client(base_url), demo, args.requests, args.concurrency, args.warmup)
        finally:
            backend.terminate()
            try:
                backend.wait(timeout=30)
            except subprocess.TimeoutExpired:
                backend.kill()

    report["settings"] = {"requests": args.requests, "concurrency": args.concurrency, "warmup": args.warmup,
                          "measured_at": dt.datetime.now().isoformat(timespec="seconds")}
    output = args.work_dir / f"baseline-{label}.json"
    output.write_text(json.dumps(report, ensure_ascii=False, indent=2), encoding="utf-8")
    print(format_table(report["endpoints"]))
    print(json.dumps({"before": report["resources_before"], "after": report["resources_after"]}, indent=2))
    print(f"baseline written: {output}")
    return 0 if all(item["errors"] == 0 for item in report["endpoints"]) else 1


if __name__ == "__main__":
    sys.exit(main())
