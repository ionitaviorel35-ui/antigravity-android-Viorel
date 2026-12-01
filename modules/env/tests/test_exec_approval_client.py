import json
import threading
import time
import unittest
from http.server import BaseHTTPRequestHandler, HTTPServer
from pathlib import Path
import sys

REPO_ROOT = Path(__file__).resolve().parents[3]
sys.path.insert(0, str(REPO_ROOT / "modules" / "env" / "bridge"))

import client  # noqa: E402


class MockGatewayHandler(BaseHTTPRequestHandler):
    requests_state = {}
    calls = []

    def do_POST(self):
        length = int(self.headers.get("Content-Length", "0"))
        body = json.loads(self.rfile.read(length).decode("utf-8"))
        cmd = body.get("command")
        payload = body.get("payload", {})
        MockGatewayHandler.calls.append((cmd, payload))

        if cmd == "exec":
            req_id = "req_test_1"
            MockGatewayHandler.requests_state[req_id] = {
                "ok": True,
                "request_id": req_id,
                "status": "PENDING",
                "poll_count": 0,
            }
            resp = {"ok": True, "request_id": req_id, "status": "PENDING"}
        elif cmd == "exec_status":
            req_id = payload.get("request_id", "")
            state = MockGatewayHandler.requests_state.get(req_id)
            if not state:
                resp = {"ok": False, "error": "unknown request_id"}
            else:
                state["poll_count"] += 1
                if state["poll_count"] >= 2:
                    state["status"] = "COMPLETED"
                    state["exit_code"] = 0
                    state["stdout"] = "hello"
                    state["stderr"] = ""
                resp = dict(state)
        else:
            resp = {"ok": False, "error": f"unknown command: {cmd}"}

        encoded = json.dumps(resp).encode("utf-8")
        self.send_response(200)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(encoded)))
        self.end_headers()
        self.wfile.write(encoded)

    def log_message(self, format, *args):
        pass


class TestExecApprovalClient(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.server = HTTPServer(("127.0.0.1", 0), MockGatewayHandler)
        cls.port = cls.server.server_address[1]
        cls.url = f"http://127.0.0.1:{cls.port}/gateway"
        cls.thread = threading.Thread(target=cls.server.serve_forever, daemon=True)
        cls.thread.start()

    @classmethod
    def tearDownClass(cls):
        cls.server.shutdown()
        cls.server.server_close()

    def test_async_exec_and_poll(self):
        resp = client.send_exec_command(
            {"cmd": "echo hello", "rish": False},
            gateway_url=self.url,
            gateway_token="test-token",
            poll_interval=0.05,
            max_wait=5.0,
        )
        self.assertTrue(resp.get("ok"))
        self.assertEqual(resp.get("status"), "COMPLETED")
        self.assertEqual(resp.get("stdout"), "hello")

    def test_no_agent_approve_endpoint_in_dispatcher(self):
        dispatcher_src = (
            REPO_ROOT / "app" / "src" / "main" / "java" / "com" / "agy" / "gateway" / "GatewayDispatcher.java"
        ).read_text(encoding="utf-8")
        self.assertNotIn('case "exec_approve"', dispatcher_src)
        self.assertNotIn('case "approve"', dispatcher_src)
        self.assertIn('case "exec_status"', dispatcher_src)


if __name__ == "__main__":
    unittest.main()
