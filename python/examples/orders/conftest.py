import json
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from threading import Thread

import pytest

ORDER = {"id": "DEMO-001", "status": "READY"}

PAGE = """<!doctype html>
<html lang="en"><title>Orders</title>
<h1>Orders</h1>
<form data-testid="order-form">
  <label>Order ID <input name="order-id" required></label>
  <button id="legacy" type="button" hidden>Legacy search</button>
  <button id="old" type="button" disabled>Unavailable search</button>
  <button data-testid="find-order" type="submit">Find order</button>
</form>
<output data-testid="order-status"></output>
<script>
const form = document.querySelector('form');
form.addEventListener('submit', async (event) => {
  event.preventDefault();
  const id = new FormData(form).get('order-id');
  const response = await fetch('/api/orders/' + encodeURIComponent(id));
  const data = await response.json();
  document.querySelector('output').textContent = data.status;
});
</script></html>"""


class OrderHandler(BaseHTTPRequestHandler):
    def do_GET(self):
        if self.path == "/":
            self.send(200, "text/html; charset=utf-8", PAGE)
        elif self.path == "/api/orders/DEMO-001":
            self.send(200, "application/json", json.dumps(ORDER))
        else:
            self.send(404, "application/json", '{"status":"NOT_FOUND"}')

    def send(self, status, content_type, text):
        body = text.encode("utf-8")
        self.send_response(status)
        self.send_header("Content-Type", content_type)
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def log_message(self, *_args):
        pass


@pytest.fixture(scope="session")
def ant_base_url():
    with ThreadingHTTPServer(("127.0.0.1", 0), OrderHandler) as server:
        worker = Thread(target=server.serve_forever)
        worker.start()
        try:
            yield f"http://127.0.0.1:{server.server_port}"
        finally:
            server.shutdown()
            worker.join()
