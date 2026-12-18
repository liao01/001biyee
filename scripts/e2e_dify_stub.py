"""浏览器旅程使用的本机 Dify Workflow API 替身。

只由 ``scripts/run_browser_e2e.py`` 在回环地址的随机端口上启动，进程结束即消失。它按
``docs/integrations/dify-itinerary-planning-workflow.md`` 与游记网关的契约，对
``POST /v1/workflows/run`` 返回固定的结构化结果，让正式的 Dify 网关、后端校验与
用户确认流程在没有真实 Dify 的环境中完整运行。替身不调用任何外部服务，也不保存请求内容。
"""

import json
import threading
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

PLANNING_ITEM_TITLE = "演示建议：夜间散步"
TRAVELOGUE_TITLE_PREFIX = "演示游记："
_MAX_BODY = 1024 * 1024


def _evening_slot(snapshot: dict, date: str) -> tuple[str, str]:
    """找一个不与当天已有安排冲突的晚间时段。"""
    busy = []
    for day in snapshot.get("days", []):
        if day.get("date") != date:
            continue
        for item in day.get("items", []):
            if item.get("start_time") and item.get("end_time"):
                busy.append((item["start_time"][:5], item["end_time"][:5]))
    for start, end in (("21:00", "22:00"), ("22:00", "23:00"), ("20:00", "21:00"), ("19:00", "20:00")):
        if all(end <= other_start or start >= other_end for other_start, other_end in busy):
            return start + ":00", end + ":00"
    raise ValueError("no free evening slot")


def planning_outputs(inputs: dict) -> dict:
    request = json.loads(inputs["planning_request_json"])
    snapshot = json.loads(inputs["itinerary_snapshot_json"])
    date = request["start_date"]
    start, end = _evening_slot(snapshot, date)
    place = request["destinations"][0]["name"] if request.get("destinations") else "市中心"
    revision = {
        "contract_version": inputs.get("contract_version", "itinerary-revision/v1"),
        "summary": "演示建议：在第一天晚上加入一段轻松的散步。",
        "operations": [{
            "operation_key": "demo-evening-walk",
            "type": "ADD_ITEM",
            "summary": "新增晚间散步",
            "item": {"date": date, "title": PLANNING_ITEM_TITLE, "place_name": place,
                     "start_time": start, "end_time": end, "notes": None, "estimated_cost": 0.00},
        }],
        "knowledge_reference_ids": ["kb:demo-guide:1"],
    }
    return {"revision_json": json.dumps(revision, ensure_ascii=False),
            "model_name": "e2e-stub", "workflow_version": "e2e-stub-1"}


def travelogue_outputs(inputs: dict) -> dict:
    # 游记输入只含按日统计与用户确认可公开的描述，不含地点或身份信息。
    days = json.loads(inputs["travelogue_input_json"]).get("days", [])
    visits = sum(int(day.get("actualVisits", 0)) for day in days)
    title = f"{TRAVELOGUE_TITLE_PREFIX}{len(days)} 天 {visits} 处到访"
    lines = ["这是浏览器旅程替身生成的演示游记，不代表真实经历。"]
    for day in days:
        lines.append(f"{day.get('date')}：到访 {day.get('actualVisits', 0)} 处。")
        lines.extend(f"- {text}" for text in day.get("reviewedExperiences", []))
    return {"title": title, "content": "\n".join(lines), "model_name": "e2e-stub"}


class _Handler(BaseHTTPRequestHandler):
    server_version = "LywDifyStub/1"

    def log_message(self, *args):  # 不把请求内容写入终端或日志
        pass

    def _reply(self, status: int, body: dict | None = None):
        payload = json.dumps(body or {}, ensure_ascii=False).encode("utf-8")
        self.send_response(status)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(payload)))
        self.end_headers()
        self.wfile.write(payload)

    def _read_body(self) -> bytes:
        """读取请求体；规划网关（RestClient）用分块传输，游记网关（HttpClient）带 Content-Length。"""
        if self.headers.get("Transfer-Encoding", "").lower() == "chunked":
            body = bytearray()
            while True:
                size = int(self.rfile.readline().split(b";")[0].strip(), 16)
                if size == 0:
                    self.rfile.readline()
                    return bytes(body)
                body += self.rfile.read(size)
                self.rfile.readline()
                if len(body) > _MAX_BODY:
                    raise ValueError("body too large")
        length = int(self.headers.get("Content-Length") or 0)
        if length <= 0 or length > _MAX_BODY:
            raise ValueError("missing or oversized body")
        return self.rfile.read(length)

    def do_POST(self):
        if self.path.rstrip("/") != "/v1/workflows/run":
            return self._reply(404)
        if self.headers.get("Authorization") != "Bearer " + self.server.api_key:
            return self._reply(401)
        try:
            body = json.loads(self._read_body())
            inputs = body["inputs"]
            if "planning_request_json" in inputs:
                outputs = planning_outputs(inputs)
            elif "travelogue_input_json" in inputs:
                outputs = travelogue_outputs(inputs)
            else:
                return self._reply(400)
        except (ValueError, KeyError, TypeError):
            return self._reply(400)
        with self.server.lock:
            self.server.calls += 1
            run_id = f"e2e-stub-run-{self.server.calls}"
        self._reply(200, {
            "workflow_run_id": run_id,
            "task_id": run_id,
            "data": {"id": run_id, "workflow_id": "e2e-stub", "status": "succeeded", "outputs": outputs,
                     "elapsed_time": 0.01, "total_tokens": 0, "usage": {"total_price": "0", "currency": "USD"}},
        })


class DifyStub:
    """在 127.0.0.1 的随机端口上运行替身；用作上下文管理器时退出即关闭。"""

    def __init__(self, api_key: str):
        self._server = ThreadingHTTPServer(("127.0.0.1", 0), _Handler)
        self._server.api_key = api_key
        self._server.calls = 0
        self._server.lock = threading.Lock()
        self._thread = threading.Thread(target=self._server.serve_forever, daemon=True)

    @property
    def base_url(self) -> str:
        return f"http://127.0.0.1:{self._server.server_address[1]}"

    @property
    def calls(self) -> int:
        return self._server.calls

    def __enter__(self):
        self._thread.start()
        return self

    def __exit__(self, *exc):
        self._server.shutdown()
        self._server.server_close()
        self._thread.join(timeout=5)
        return False
