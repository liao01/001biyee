"""通过正式 HTTP 接口生成可重复的本地演示数据。

只连接本机回环地址上的后端；邮箱验证链接从后端的本地邮件捕获目录读取
（后端需设置 ``app.identity.mail-capture-dir``，见 docs/runbooks/demo-data-and-e2e.md）。
日期相对运行当天生成：一段进行中的行程、一段上周结束的已完成行程和一段未来的计划行程。
不直接写数据库，不复制领域枚举：状态、角色和费用分类只使用接口契约中的公开取值。
"""

import argparse
import datetime as dt
import ipaddress
import json
import secrets
import sys
import time
import uuid
from dataclasses import dataclass
from pathlib import Path
from urllib.error import HTTPError
from urllib.parse import parse_qs, urlsplit
from urllib.request import Request, urlopen

PROJECT_ROOT = Path(__file__).resolve().parents[1]
DEFAULT_OUTPUT_DIR = PROJECT_ROOT / ".demo"
DEMO_EMAIL_DOMAIN = "example.test"
TIME_ZONE = "Asia/Shanghai"
UTC_OFFSET = dt.timedelta(hours=8)


class SeedError(RuntimeError):
    pass


@dataclass(frozen=True)
class TripPlan:
    key: str
    title: str
    start: dt.date
    end: dt.date


def plan_trips(today: dt.date, label: str) -> dict:
    """进行中：昨天到后天；已完成：10 天前到 7 天前；计划中：30 天后起 3 天。

    另有一段 20 天前结束的已完成行程，专供举报与申诉旅程公开并处置，不影响其他旅程使用的数据。
    """
    return {
        "governance": TripPlan("governance", f"演示-{label}-厦门治理", today - dt.timedelta(days=22), today - dt.timedelta(days=20)),
        "in_progress": TripPlan("in_progress", f"演示-{label}-杭州进行中", today - dt.timedelta(days=1), today + dt.timedelta(days=2)),
        "completed": TripPlan("completed", f"演示-{label}-苏州已完成", today - dt.timedelta(days=10), today - dt.timedelta(days=7)),
        "planned": TripPlan("planned", f"演示-{label}-成都计划", today + dt.timedelta(days=30), today + dt.timedelta(days=32)),
    }


def require_loopback(base_url: str) -> str:
    parts = urlsplit(base_url)
    if parts.scheme not in ("http", "https") or not parts.hostname:
        raise SeedError("base URL must be an absolute http(s) URL")
    host = parts.hostname
    loopback = host == "localhost" or host.endswith(".localhost")
    if not loopback:
        try:
            loopback = ipaddress.ip_address(host).is_loopback
        except ValueError:
            loopback = False
    if not loopback:
        raise SeedError("demo data may only be written to a loopback backend")
    return base_url.rstrip("/")


def demo_email(label: str, role: str) -> str:
    return f"demo-{label}-{role}@{DEMO_EMAIL_DOMAIN}"


def new_password() -> str:
    # 满足口令规则：至少 10 个字符且包含字母与数字。
    return "Demo" + secrets.token_hex(8) + "7"


def local_instant(day: dt.date, hour: int) -> str:
    moment = dt.datetime.combine(day, dt.time(hour)) - UTC_OFFSET
    return moment.strftime("%Y-%m-%dT%H:%M:%SZ")


def captured_token(capture_dir: Path, email: str, kind: str, timeout: float = 15.0) -> str:
    """读取指定邮箱最新一封捕获邮件中的一次性令牌。"""
    deadline = time.monotonic() + timeout
    while True:
        matches = []
        for path in sorted(capture_dir.glob("*.json")):
            try:
                mail = json.loads(path.read_text(encoding="utf-8"))
            except (OSError, ValueError):
                continue
            if mail.get("email") == email and mail.get("kind") == kind:
                matches.append(mail)
        if matches:
            query = parse_qs(urlsplit(matches[-1]["link"]).query)
            tokens = query.get("token")
            if not tokens:
                raise SeedError("captured link has no token")
            return tokens[0]
        if time.monotonic() >= deadline:
            raise SeedError("no captured " + kind + " mail; is app.identity.mail-capture-dir configured?")
        time.sleep(0.3)


class Api:
    def __init__(self, base_url: str):
        self.base_url = base_url

    def call(self, method: str, path: str, token: str | None = None, body=None, accept=(200,)):
        data = None if body is None else json.dumps(body, ensure_ascii=False).encode("utf-8")
        request = Request(self.base_url + path, data=data, method=method)
        request.add_header("Accept", "application/json")
        if data is not None:
            request.add_header("Content-Type", "application/json")
        if token:
            request.add_header("Authorization", "Bearer " + token)
        try:
            with urlopen(request, timeout=30) as response:
                status, raw = response.status, response.read()
        except HTTPError as error:
            status, raw = error.code, error.read()
        payload = json.loads(raw.decode("utf-8")) if raw else {}
        if status not in accept or payload.get("success") is False:
            # 只报告方法、路径和错误码，不回显请求体或令牌。
            content = payload.get("content") if isinstance(payload.get("content"), dict) else {}
            raise SeedError(f"{method} {path} -> HTTP {status} {content.get('errorCode') or payload.get('message') or ''}".strip())
        return status, payload.get("content")


class Seeder:
    def __init__(self, api: Api, capture_dir: Path, label: str, today: dt.date, log=print):
        self.api, self.capture_dir, self.label, self.today, self.log = api, capture_dir, label, today, log
        self.accounts = {}

    def account(self, role: str) -> dict:
        email, password = demo_email(self.label, role), new_password()
        self.api.call("POST", "/web/identity/register", body={"email": email, "password": password})
        token = captured_token(self.capture_dir, email, "VERIFY_EMAIL")
        self.api.call("POST", "/web/identity/verify-email", body={"token": token})
        _, session = self.api.call("POST", "/web/identity/login", body={"email": email, "password": password})
        _, me = self.api.call("GET", "/web/identity/me", session["accessToken"])
        account = {"email": email, "password": password, "memberId": me["id"], "access": session["accessToken"]}
        self.accounts[role] = account
        self.log(f"account {role}: {email}")
        return account

    def command(self, access: str, method: str, path: str, itinerary_id: str, payload, accept=(200,)):
        _, snapshot = self.api.call("GET", f"/web/itineraries/{itinerary_id}", access)
        body = {"commandId": str(uuid.uuid4()), "expectedVersion": snapshot["version"], "payload": payload}
        return self.api.call(method, path, access, body, accept)

    def create_trip(self, access: str, plan: TripPlan, destination: str, items: list) -> str:
        _, created = self.api.call("POST", "/web/itineraries", access, {
            "commandId": str(uuid.uuid4()), "expectedVersion": 0, "payload": {
                "title": plan.title, "startDate": plan.start.isoformat(), "endDate": plan.end.isoformat(),
                "timeZone": TIME_ZONE, "baseCurrency": "CNY",
                "destinations": [{"name": destination, "countryCode": "CN", "timeZone": TIME_ZONE}]}})
        itinerary_id = created["itineraryId"]
        _, snapshot = self.api.call("GET", f"/web/itineraries/{itinerary_id}", access)
        days = snapshot["days"]
        for index, (title, place, start, end, cost) in enumerate(items):
            day = days[min(index // 2, len(days) - 1)]
            self.command(access, "POST", f"/web/itineraries/{itinerary_id}/items", itinerary_id, {
                "dayId": day["id"], "title": title, "placeName": place, "startTime": start, "endTime": end,
                "notes": "演示数据", "estimatedCost": cost})
        self.log(f"trip {plan.key}: {itinerary_id}")
        return itinerary_id

    def transition(self, access: str, itinerary_id: str, *statuses: str):
        for status in statuses:
            self.command(access, "POST", f"/web/itineraries/{itinerary_id}/status-transitions", itinerary_id,
                         {"toStatus": status})

    def planned_items(self, access: str, itinerary_id: str) -> list:
        _, snapshot = self.api.call("GET", f"/web/itineraries/{itinerary_id}", access)
        return [(day["date"], item) for day in snapshot["days"] for item in day["items"]]

    def record_visits(self, access: str, itinerary_id: str, upto: dt.date):
        for day, item in self.planned_items(access, itinerary_id):
            visit_day = dt.date.fromisoformat(day)
            if visit_day > upto:
                continue
            command_id = str(uuid.uuid4())
            self.api.call("POST", f"/web/itineraries/{itinerary_id}/execution-records", access, {
                "commandId": command_id, "plannedItemId": item["id"], "placeName": item["placeName"],
                "experience": "演示数据：按计划到访，体验良好。", "visitedAt": local_instant(visit_day, 10),
                "expense": {"commandId": command_id, "type": "ACTUAL", "category": "FOOD", "visibility": "PERSONAL",
                            "description": "演示数据：午餐", "amount": "68.00", "currency": "CNY",
                            "participantMemberIds": []}})

    def run(self) -> dict:
        owner, companion = self.account("owner"), self.account("companion")
        trips = plan_trips(self.today, self.label)
        self.api.call("PUT", "/web/recommendations/preferences", owner["access"], {
            "destinationTypes": ["城市"], "budgetAmount": "3000.00", "budgetCurrency": "CNY",
            "pace": self.api.call("GET", "/web/recommendations/preferences/choices", owner["access"])[1][0]["value"],
            "interests": ["美食", "历史"]})

        active = self.create_trip(owner["access"], trips["in_progress"], "杭州", [
            ("西湖晨走", "西湖", "08:00:00", "10:00:00", "0.00"),
            ("灵隐寺", "灵隐寺", "13:00:00", "16:00:00", "75.00"),
            ("龙井村喝茶", "龙井村", "09:30:00", "11:30:00", "120.00"),
            ("河坊街晚餐", "河坊街", "18:00:00", "20:00:00", "200.00"),
            ("西溪湿地", "西溪湿地", "09:00:00", "12:00:00", "80.00")])
        self.transition(owner["access"], active, "PLANNED", "IN_PROGRESS")
        _, invitation = self.api.call("POST", f"/web/itineraries/{active}/member-invitations", owner["access"], {
            "commandId": str(uuid.uuid4()), "inviteeEmail": companion["email"], "role": "EDITOR"})
        self.api.call("POST", f"/web/itinerary-member-invitations/{invitation['invitationId']}/accept",
                      companion["access"], {"commandId": str(uuid.uuid4())})
        self.api.call("POST", f"/web/itineraries/{active}/expenses", owner["access"], {
            "commandId": str(uuid.uuid4()), "type": "ESTIMATED", "category": "LODGING", "visibility": "SHARED",
            "description": "演示数据：两晚酒店", "amount": "960.00", "currency": "CNY",
            "participantMemberIds": [owner["memberId"], companion["memberId"]]})
        self.record_visits(owner["access"], active, upto=self.today - dt.timedelta(days=1))

        done = self.create_trip(owner["access"], trips["completed"], "苏州", [
            ("拙政园", "拙政园", "09:00:00", "11:30:00", "80.00"),
            ("平江路", "平江路", "14:00:00", "17:00:00", "50.00"),
            ("虎丘", "虎丘", "09:00:00", "11:00:00", "70.00"),
            ("山塘街", "山塘街", "18:00:00", "20:00:00", "150.00")])
        self.transition(owner["access"], done, "PLANNED", "IN_PROGRESS")
        self.record_visits(owner["access"], done, upto=trips["completed"].end)
        self.transition(owner["access"], done, "COMPLETED")
        items = [item["title"] for _, item in self.planned_items(owner["access"], done)]
        status, outcome = self.command(owner["access"], "PUT", f"/web/itineraries/{done}/publication", done, {
            "published": True, "labels": {"title": trips["completed"].title, "destinationNames": ["苏州"],
                                          "itemTitles": items}}, accept=(200, 202))
        publication = {"publicId": outcome["reviewId"], "pendingReview": status == 202}
        if status == 200:
            _, copy = self.api.call("POST", f"/web/public-itineraries/{outcome['reviewId']}/copies",
                                    companion["access"], {"commandId": str(uuid.uuid4())})
            publication["companionCopyId"] = copy["itineraryId"]
            self.log("publication: public, copied by companion")
        else:
            self.log("publication: pending manual review in the admin console")

        governed = self.create_trip(owner["access"], trips["governance"], "厦门", [
            ("鼓浪屿", "鼓浪屿", "09:00:00", "12:00:00", "35.00"),
            ("沙坡尾", "沙坡尾", "15:00:00", "18:00:00", "0.00")])
        self.transition(owner["access"], governed, "PLANNED", "IN_PROGRESS")
        self.record_visits(owner["access"], governed, upto=trips["governance"].end)
        self.transition(owner["access"], governed, "COMPLETED")
        items = [item["title"] for _, item in self.planned_items(owner["access"], governed)]
        status, outcome = self.command(owner["access"], "PUT", f"/web/itineraries/{governed}/publication", governed, {
            "published": True, "labels": {"title": trips["governance"].title, "destinationNames": ["厦门"],
                                          "itemTitles": items}}, accept=(200, 202))
        governance = {"itinerary": governed, "publicId": outcome["reviewId"], "pendingReview": status == 202}

        upcoming = self.create_trip(owner["access"], trips["planned"], "成都", [
            ("宽窄巷子", "宽窄巷子", "14:00:00", "16:00:00", "0.00"),
            ("大熊猫基地", "成都大熊猫繁育研究基地", "08:00:00", "11:00:00", "55.00")])
        self.transition(owner["access"], upcoming, "PLANNED")

        return {
            "label": self.label, "today": self.today.isoformat(),
            "accounts": {role: {key: value for key, value in account.items() if key != "access"}
                         for role, account in self.accounts.items()},
            "itineraries": {"in_progress": active, "completed": done, "planned": upcoming},
            "publication": publication,
            "governance": governance,
        }


def main(argv=None) -> int:
    parser = argparse.ArgumentParser(description="Seed local demo data through the public HTTP API")
    parser.add_argument("--base-url", default="http://127.0.0.1:8080/lyw", help="loopback backend base URL incl. context path")
    parser.add_argument("--mail-capture-dir", required=True, type=Path, help="backend app.identity.mail-capture-dir")
    parser.add_argument("--label", default=dt.datetime.now().strftime("%Y%m%d%H%M%S"), help="identifies this demo batch")
    parser.add_argument("--output-dir", default=DEFAULT_OUTPUT_DIR, type=Path, help="Git-ignored directory for the result file")
    args = parser.parse_args(argv)
    if not args.label.isalnum():
        parser.error("--label must be alphanumeric")
    try:
        base_url = require_loopback(args.base_url)
        result = Seeder(Api(base_url), args.mail_capture_dir, args.label, dt.date.today()).run()
    except SeedError as error:
        print("demo seed failed: " + str(error), file=sys.stderr)
        return 1
    args.output_dir.mkdir(parents=True, exist_ok=True)
    output = args.output_dir / f"demo-{args.label}.json"
    output.write_text(json.dumps(result, ensure_ascii=False, indent=2), encoding="utf-8")
    # 口令只写入被 Git 忽略的结果文件，不打印到终端。
    print(f"demo data ready: {output}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
