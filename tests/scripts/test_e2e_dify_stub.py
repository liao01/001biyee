import http.client
import json
import unittest
from urllib.parse import urlsplit
from urllib.error import HTTPError
from urllib.request import Request, urlopen

from scripts.e2e_dify_stub import PLANNING_ITEM_TITLE, TRAVELOGUE_TITLE_PREFIX, DifyStub


def post(stub, body, key="stub-key", path="/v1/workflows/run"):
    request = Request(stub.base_url + path, data=json.dumps(body).encode("utf-8"), method="POST",
                      headers={"Authorization": f"Bearer {key}", "Content-Type": "application/json"})
    with urlopen(request, timeout=5) as response:
        return json.loads(response.read())


def planning_inputs(items=()):
    return {
        "planning_request_json": json.dumps({"start_date": "2027-01-10", "destinations": [{"name": "成都"}]}),
        "itinerary_snapshot_json": json.dumps({"days": [{"date": "2027-01-10", "items": list(items)}]}),
        "contract_version": "itinerary-revision/v1",
    }


class DifyStubTest(unittest.TestCase):
    def test_planning_returns_a_contract_revision_that_avoids_existing_items(self):
        busy = [{"start_time": "21:00:00", "end_time": "22:30:00"}]
        with DifyStub("stub-key") as stub:
            self.assertTrue(stub.base_url.startswith("http://127.0.0.1:"))
            body = post(stub, {"inputs": planning_inputs(busy), "response_mode": "blocking", "user": "travel-x"})
        data = body["data"]
        self.assertEqual("succeeded", data["status"])
        self.assertTrue(body["workflow_run_id"])
        revision = json.loads(data["outputs"]["revision_json"])
        self.assertEqual("itinerary-revision/v1", revision["contract_version"])
        [operation] = revision["operations"]
        self.assertEqual("ADD_ITEM", operation["type"])
        item = operation["item"]
        self.assertEqual(("2027-01-10", PLANNING_ITEM_TITLE, "成都"), (item["date"], item["title"], item["place_name"]))
        self.assertTrue(item["end_time"] <= "21:00:00" or item["start_time"] >= "22:30:00", item)

    def test_travelogue_uses_only_the_aggregated_input(self):
        inputs = {"travelogue_input_json": json.dumps({"days": [
            {"date": "2026-12-05", "plannedStops": 2, "actualVisits": 2, "reviewedExperiences": ["园林很安静"]}]}),
            "contract_version": "travelogue/v1"}
        with DifyStub("stub-key") as stub:
            outputs = post(stub, {"inputs": inputs, "response_mode": "blocking", "user": "travel-x"})["data"]["outputs"]
            self.assertEqual(1, stub.calls)
        self.assertTrue(outputs["title"].startswith(TRAVELOGUE_TITLE_PREFIX))
        self.assertIn("园林很安静", outputs["content"])

    def test_accepts_chunked_request_bodies_like_spring_rest_client(self):
        payload = json.dumps({"inputs": planning_inputs()}).encode("utf-8")
        with DifyStub("stub-key") as stub:
            parts = urlsplit(stub.base_url)
            connection = http.client.HTTPConnection(parts.hostname, parts.port, timeout=5)
            connection.request("POST", "/v1/workflows/run", body=iter([payload[:10], payload[10:]]),
                               headers={"Authorization": "Bearer stub-key", "Content-Type": "application/json"},
                               encode_chunked=True)
            response = connection.getresponse()
            self.assertEqual(200, response.status)
            self.assertEqual("succeeded", json.loads(response.read())["data"]["status"])
            connection.close()

    def test_rejects_wrong_key_unknown_path_and_unknown_workflow(self):
        with DifyStub("stub-key") as stub:
            for kwargs, status in (({"key": "other"}, 401), ({"path": "/v1/chat-messages"}, 404)):
                with self.assertRaises(HTTPError) as failure:
                    post(stub, {"inputs": planning_inputs()}, **kwargs)
                self.assertEqual(status, failure.exception.code)
            with self.assertRaises(HTTPError) as failure:
                post(stub, {"inputs": {"other": "x"}})
            self.assertEqual(400, failure.exception.code)
            self.assertEqual(0, stub.calls)


if __name__ == "__main__":
    unittest.main()
