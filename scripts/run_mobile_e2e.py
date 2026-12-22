"""通过一次性本机 MySQL、Redis、MongoDB 和实际 Spring 服务验证移动端请求。"""

import argparse
import datetime
import http.client
from contextlib import contextmanager
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import json
import os
import re
from pathlib import Path
import secrets
import socket
import subprocess
import tempfile
from threading import Thread
import time

from scripts import run_browser_e2e as stack
from scripts import seed_demo_data as demo

ROOT = stack.PROJECT_ROOT
WSL = ["wsl.exe", "-d", "Ubuntu", "--exec"] if os.name == "nt" else []
DOCKER = [*WSL, "docker", "--host", "unix:///var/run/docker.sock"]


@contextmanager
def providers(batch):
    class Handler(BaseHTTPRequestHandler):
        def log_message(self, *args):
            pass  # 查询参数包含一次性测试密钥。

        def reply(self, value):
            body = json.dumps(value).encode()
            self.send_response(200)
            self.send_header("Content-Type", "application/json")
            self.send_header("Content-Length", str(len(body)))
            self.end_headers()
            self.wfile.write(body)

        def do_GET(self):
            if self.path.split("?")[0] != "/v3/place/text":
                return self.send_error(404)
            self.reply({"status": "1", "pois": [{
                "id": "B00000TEST", "name": "测试数据 " + batch, "location": "120.15,30.25",
                "address": "杭州测试地点", "adcode": "330106",
            }]})

        def do_POST(self):
            if self.path == "/v1/chat/completions":
                request = json.loads(self.rfile.read(int(self.headers["Content-Length"])))
                if not request.get("stream") or batch not in request["messages"][-1]["content"]:
                    return self.send_error(400)
                self.send_response(200)
                self.send_header("Content-Type", "text/event-stream")
                self.end_headers()
                for part in ("测试数据 ", batch, None):
                    choice = {"index": 0, "delta": {"content": part} if part else {},
                              "finish_reason": None if part else "stop"}
                    chunk = {"id": "chatcmpl-" + batch, "object": "chat.completion.chunk",
                             "created": int(time.time()), "model": request["model"], "choices": [choice]}
                    self.wfile.write(("data: " + json.dumps(chunk) + "\n\n").encode())
                self.wfile.write(b"data: [DONE]\n\n")
                return
            if self.path != "/v1/booking-references/search":
                return self.send_error(404)
            self.rfile.read(int(self.headers["Content-Length"]))
            self.reply({"items": [{
                "type": "HOTEL", "title": "测试数据 " + batch, "placeName": "杭州",
                "sourceUpdatedAt": datetime.datetime.now(datetime.timezone.utc).isoformat(),
                "referencePrice": 688, "currency": "CNY",
                "externalUrl": "https://provider.example.test/hotel/1",
            }]})

    with ThreadingHTTPServer(("127.0.0.1", 0), Handler) as server:
        thread = Thread(target=server.serve_forever, daemon=True)
        thread.start()
        try:
            yield f"http://127.0.0.1:{server.server_port}"
        finally:
            server.shutdown()
            thread.join()


def docker(*args, env=None):
    proc = subprocess.run([*DOCKER, *args], env=env, capture_output=True, timeout=60)
    if proc.returncode:
        raise RuntimeError(f"Docker {args[0]} failed ({proc.returncode})")
    return proc.stdout.decode().strip()


def containers(batch):
    return docker("ps", "-aq", "--filter", "label=lyw.mobile.test=" + batch).splitlines()


def launch(batch, image, port, *options, env=None):
    name = f"lyw-{batch}-{port}"
    docker("run", "--pull=never", "-d", "--name", name, "--label", "lyw.mobile.test=" + batch,
           "-p", f"127.0.0.1::{port}", *options, image, env=env)
    address = docker("port", name, str(port))
    if not address.startswith("127.0.0.1:"):
        raise RuntimeError("Expected loopback port")
    return name, int(address.split(":")[1])


def launch_search(batch):
    _, port = launch(batch, "opensearchproject/opensearch:2.19.4", 9200,
                     "-e", "discovery.type=single-node", "-e", "DISABLE_INSTALL_DEMO_CONFIG=true",
                     "-e", "DISABLE_SECURITY_PLUGIN=true", "-e", "OPENSEARCH_JAVA_OPTS=-Xms512m -Xmx512m")
    for _ in range(90):
        connection = http.client.HTTPConnection("127.0.0.1", port, timeout=2)
        try:
            connection.request("GET", "/_cluster/health")
            response = connection.getresponse()
            if response.status == 200 and json.load(response)["status"] in ("yellow", "green"):
                return f"http://127.0.0.1:{port}"
        except (OSError, http.client.HTTPException):
            pass
        finally:
            connection.close()
        time.sleep(1)
    raise RuntimeError("Disposable OpenSearch did not initialize")


def run(batch, work, search, android):
    if android:
        subprocess.run(["node", "android/src/build.cjs"], cwd=ROOT, check=True)
    jar = stack.find_jar(ROOT / "business/target")
    schema = ROOT / "sql/travel_share.sql"
    if WSL:
        schema = subprocess.check_output([*WSL, "wslpath", "-a", schema.as_posix()], text=True).strip()
    password = secrets.token_hex(24)
    mysql, port = launch(batch, "mysql:8.4.6", 3306,
                         "-e", "MYSQL_DATABASE=travel_share", "-e", "MYSQL_ROOT_PASSWORD",
                         "-v", f"{schema}:/docker-entrypoint-initdb.d/001.sql:ro",
                         env=dict(os.environ, MYSQL_ROOT_PASSWORD=password, WSLENV="MYSQL_ROOT_PASSWORD"))
    _, redis = launch(batch, "redis:7.4.5-alpine", 6379)
    _, mongo = launch(batch, "mongo:7.0.23", 27017)
    for _ in range(60):
        try:
            docker("exec", mysql, "sh", "-c",
                   'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql -h127.0.0.1 -uroot travel_share -e "SELECT 1 FROM member LIMIT 1"')
            break
        except RuntimeError:
            time.sleep(1)
    else:
        raise RuntimeError("Disposable schema did not initialize")
    jdbc = f"jdbc:mysql://127.0.0.1:{port}/travel_share?characterEncoding=UTF8&serverTimezone=Asia/Shanghai&allowPublicKeyRetrieval=true&useSSL=false"
    base = {k: os.environ[k] for k in ("PATH", "JAVA_HOME", "SystemRoot", "TEMP", "TMP", "HOME", "USERPROFILE") if k in os.environ}
    env = stack.backend_environment(dict(base, DB_USERNAME="root", DB_PASSWORD=password), work, jdbc, "127.0.0.1", str(redis))
    if search:
        env.update(DISCOVERY_ENABLED="true", DISCOVERY_ENGINE=search)
        if search == "opensearch":
            env["DISCOVERY_SEARCH_URL"] = launch_search(batch)
    config = stack.prepare_config(work)
    with socket.socket() as sock:
        sock.bind(("127.0.0.1", 0))
        env["SERVER_PORT"] = str(sock.getsockname()[1])
    url = "http://127.0.0.1:" + env["SERVER_PORT"] + "/lyw"
    with stack.DifyStub(env["DIFY_ITINERARY_API_KEY"]) as dify, providers(batch) as provider:
        env = stack.use_dify_stub(env, dify.base_url)
        env.update(DEEPSEEK_BASE_URL=provider + "/v1", MONGODB_URI=f"mongodb://127.0.0.1:{mongo}/{batch}")
        env.update(AMAP_WEB_SERVICE_BASE_URL=provider, BOOKING_REFERENCE_PROVIDER_BASE_URL=provider,
                   BOOKING_REFERENCE_PROVIDER_TOKEN=secrets.token_hex(16),
                   BOOKING_REFERENCE_CANDIDATE_SIGNING_KEY=secrets.token_hex(32),
                   BOOKING_REFERENCE_PROVIDER_SOURCE_NAME="测试数据")
        backend = subprocess.Popen(["java", "-jar", str(jar), f"--spring.config.location=file:{config.as_posix()}"],
                                   env=env, cwd=work, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        try:
            stack.wait_until_ready(backend, url, 100)
            print("Spring ready, seeding isolated data", flush=True)
            seed = demo.Seeder(demo.Api(url), work / "mail", batch, datetime.date.today(), log=lambda _: None)
            result = seed.run()
            reviewer = stack.create_admins(jdbc, env, batch)["reviewer"]
            return subprocess.run(["node", str(ROOT / "miniprogram/tests/live.cjs")], cwd=work,
                                  input=json.dumps(dict(result, url=url, reviewer=reviewer, search=search,
                                                        android=android)).encode(), timeout=180).returncode
        except subprocess.CalledProcessError as exc:
            raise RuntimeError(f"Local fixture setup failed (exit {exc.returncode})") from None
        except (SystemExit, demo.SeedError):
            for log in work.glob("log/lyw/*.log"):
                causes = re.findall(r"Caused by: ([\w.]+(?:Exception|Error))", log.read_text(encoding="utf8", errors="replace"))
                print("Spring exception types:", sorted(set(causes)))
            raise
        finally:
            backend.terminate()
            try:
                backend.wait(timeout=15)
            except subprocess.TimeoutExpired:
                backend.kill()
                backend.wait()


def main():
    parser = argparse.ArgumentParser()
    engines = parser.add_mutually_exclusive_group()
    engines.add_argument("--search", action="store_const", const="opensearch", help="使用隔离的 OpenSearch")
    engines.add_argument("--mysql-search", dest="search", action="store_const", const="mysql", help="直接检索隔离的 MySQL")
    parser.add_argument("--android", action="store_true", help="编译并联调安卓页面")
    args = parser.parse_args()
    if not WSL:
        return run_batch(args)
    # Keep the distribution alive while the Windows JVM and Node process use the mapped ports.
    with subprocess.Popen([*WSL, "cat"], stdin=subprocess.PIPE, stdout=subprocess.DEVNULL) as keeper:
        try:
            return run_batch(args)
        finally:
            keeper.stdin.close()


def run_batch(args):
    batch = "mobile" + secrets.token_hex(6)
    print("Isolated batch", batch, flush=True)
    temp = ROOT / ".demo"
    temp.mkdir(exist_ok=True)
    try:
        with tempfile.TemporaryDirectory(prefix=batch, dir=temp) as folder:
            return run(batch, Path(folder), args.search, args.android)
    finally:
        ids = containers(batch)
        if ids:
            docker("rm", "-fv", *ids)
        if containers(batch) or list(temp.glob(batch + "*")):
            raise RuntimeError("Cleanup incomplete: " + batch)
        print("Verified cleanup", batch, flush=True)


if __name__ == "__main__":
    raise SystemExit(main())
