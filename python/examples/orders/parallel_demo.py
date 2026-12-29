"""An opt-in fixture for local pytest-xdist verification."""

import json
import os
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from threading import Event, Thread
from time import monotonic

import pytest


@pytest.fixture
def ant_base_url():
    orders = {}

    class OrdersHandler(BaseHTTPRequestHandler):
        def do_GET(self):
            order = orders.get(self.path)
            self.send_response(200 if order else 404)
            self.send_header("Content-Type", "application/json")
            self.end_headers()
            self.wfile.write(json.dumps(order).encode("utf-8"))

        def do_POST(self):
            length = int(self.headers["Content-Length"])
            orders[self.path] = json.loads(self.rfile.read(length))
            self.send_response(201)
            self.end_headers()

        def log_message(self, *_args):
            pass

    with ThreadingHTTPServer(("127.0.0.1", 0), OrdersHandler) as server:
        thread = Thread(target=server.serve_forever)
        thread.start()
        try:
            yield f"http://127.0.0.1:{server.server_port}"
        finally:
            server.shutdown()
            thread.join()
            assert not thread.is_alive()


def meet_workers():
    marker = os.environ.get("ANT_PARALLEL_BARRIER")
    if not marker:
        return
    barrier = Path(marker)
    worker = os.environ["PYTEST_XDIST_WORKER"]
    expected = int(os.environ["PYTEST_XDIST_WORKER_COUNT"])
    (barrier / worker).touch()
    pulse = Event()
    deadline = monotonic() + 60
    while len(list(barrier.iterdir())) < expected:
        assert monotonic() < deadline, "Expected concurrently running worker fixtures"
        pulse.wait(0.025)


@pytest.mark.parametrize("sample", range(8))
def test_isolated_order(ant_browser_page, ant_api, ant_base_url, sample):
    assert ant_browser_page.context.cookies() == []
    assert not ant_api.cookies
    assert ant_api.get("/shared-order").status_code == 404
    assert ant_api.post("/shared-order", json={"sample": sample}).status_code == 201
    ant_browser_page.context.add_cookies([
        {"name": "owner", "value": str(sample), "url": ant_base_url}
    ])
    ant_api.cookies.set("api", str(sample))
    meet_workers()
    ant_browser_page.goto(f"{ant_base_url}/shared-order")
    assert json.loads(ant_browser_page.locator("body").inner_text()) == {"sample": sample}
    assert ant_api.get("/shared-order").json() == {"sample": sample}
    assert ant_browser_page.context.cookies()[0]["value"] == str(sample)
    assert ant_api.cookies.get("api") == str(sample)
