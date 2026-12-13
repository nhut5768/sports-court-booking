"""Real local Caddy proxy tests with a fake HTTP/SSE upstream; no VPS/DNS/ACME."""
import http.client
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import json
import os
from pathlib import Path
import shutil
import socket
import subprocess
import tempfile
import threading
import time
import unittest

CADDY = os.environ.get("CADDY_VALIDATOR") or shutil.which("caddy")
HERE = Path(__file__).resolve().parent


class Upstream(BaseHTTPRequestHandler):
    def log_message(self, *args):
        pass

    def do_GET(self):
        self.send_response(200)
        if self.path == "/api/messages/events":
            self.send_header("Content-Type", "text/event-stream")
            self.send_header("Cache-Control", "no-store")
            self.end_headers()
            self.wfile.write(b"event: ready\ndata: live\n\n")
            self.wfile.flush()
            time.sleep(2)
        else:
            content = json.dumps(dict(self.headers)).encode()
            self.send_header("Content-Type", "application/json")
            self.send_header("Content-Length", str(len(content)))
            self.end_headers()
            self.wfile.write(content)


def port():
    with socket.socket() as sock:
        sock.bind(("127.0.0.1", 0))
        return sock.getsockname()[1]


@unittest.skipUnless(CADDY, "Set CADDY_VALIDATOR to test the real proxy")
class Proxy(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.temp = tempfile.TemporaryDirectory()
        cls.upstream = ThreadingHTTPServer(("127.0.0.1", 0), Upstream)
        cls.thread = threading.Thread(target=cls.upstream.serve_forever, daemon=True)
        cls.thread.start()
        cls.apex, cls.www = port(), port()
        config = (HERE / "Caddyfile").read_text()
        config = config.replace("{\n", "{\n\tadmin off\n", 1)
        config = config.replace("app:8080", "127.0.0.1:" + str(cls.upstream.server_port))
        # Only the local test uses HTTP addresses. Production remains automatic HTTPS.
        config = config.replace("redir https://{$SITE_HOST}", "redir {$SITE_HOST}")
        path = Path(cls.temp.name) / "Caddyfile"
        path.write_text(config)
        env = dict(os.environ, SITE_HOST="http://127.0.0.1:" + str(cls.apex), WWW_HOST="http://127.0.0.1:" + str(cls.www), ACME_EMAIL="test@example.com", XDG_DATA_HOME=cls.temp.name, XDG_CONFIG_HOME=cls.temp.name)
        cls.process = subprocess.Popen([CADDY, "run", "--config", str(path), "--adapter", "caddyfile"], env=env, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        for _ in range(60):
            try:
                with socket.create_connection(("127.0.0.1", cls.apex), timeout=.2):
                    return
            except OSError:
                time.sleep(.1)
        cls.tearDownClass()
        raise AssertionError("Local Caddy did not start")

    @classmethod
    def tearDownClass(cls):
        cls.process.terminate()
        cls.process.wait(timeout=5)
        cls.upstream.shutdown()
        cls.upstream.server_close()
        cls.temp.cleanup()

    def test_sse_flushes_before_stream_closes_and_is_not_compressed(self):
        connection = http.client.HTTPConnection("127.0.0.1", self.apex, timeout=3)
        start = time.monotonic()
        connection.request("GET", "/api/messages/events", headers={"Accept-Encoding": "gzip, zstd"})
        reply = connection.getresponse()
        self.assertEqual(reply.status, 200)
        self.assertIsNone(reply.getheader("Content-Encoding"))
        self.assertEqual(reply.readline(), b"event: ready\n")
        self.assertLess(time.monotonic() - start, 1.5)
        connection.close()

    def test_forged_forwarded_headers_are_not_trusted(self):
        connection = http.client.HTTPConnection("127.0.0.1", self.apex, timeout=3)
        connection.request("GET", "/headers", headers={"Forwarded": "host=evil.example;proto=https", "X-Forwarded-Host": "evil.example", "X-Forwarded-Prefix": "/evil", "X-Forwarded-Ssl": "on", "X-Forwarded-Port": "80"})
        reply = connection.getresponse()
        headers = {key.lower(): value for key, value in json.loads(reply.read()).items()}
        self.assertNotIn("forwarded", headers)
        self.assertNotIn("x-forwarded-prefix", headers)
        self.assertNotIn("x-forwarded-ssl", headers)
        self.assertEqual(headers["x-forwarded-host"], "127.0.0.1:" + str(self.apex))
        self.assertEqual(headers["x-forwarded-proto"], "http")
        self.assertEqual(headers["x-forwarded-port"], "443")
        connection.close()

    def test_www_redirect_preserves_path_query_and_method_status(self):
        connection = http.client.HTTPConnection("127.0.0.1", self.www, timeout=3)
        connection.request("GET", "/example?q=one")
        reply = connection.getresponse()
        self.assertEqual(reply.status, 308)
        self.assertEqual(reply.getheader("Location"), "http://127.0.0.1:" + str(self.apex) + "/example?q=one")
        connection.close()


@unittest.skipUnless(CADDY, "Set CADDY_VALIDATOR to test the real proxy")
class AppDown(unittest.TestCase):
    """The app container is not answering: browsers get the maintenance page, API callers a short 503."""

    @classmethod
    def setUpClass(cls):
        cls.temp = tempfile.TemporaryDirectory()
        site = Path(cls.temp.name) / "maintenance"
        site.mkdir()
        shutil.copy(HERE / "maintenance.html", site / "maintenance.html")
        cls.apex, cls.www, dead = port(), port(), port()
        config = (HERE / "Caddyfile").read_text()
        config = config.replace("{\n", "{\n\tadmin off\n", 1)
        config = config.replace("app:8080", "127.0.0.1:" + str(dead))
        config = config.replace("dial_timeout 5s", "dial_timeout 1s")
        config = config.replace("root * /srv/maintenance", "root * " + site.as_posix())
        config = config.replace("redir https://{$SITE_HOST}", "redir {$SITE_HOST}")
        path = Path(cls.temp.name) / "Caddyfile"
        path.write_text(config)
        env = dict(os.environ, SITE_HOST="http://127.0.0.1:" + str(cls.apex), WWW_HOST="http://127.0.0.1:" + str(cls.www), ACME_EMAIL="test@example.com", XDG_DATA_HOME=cls.temp.name, XDG_CONFIG_HOME=cls.temp.name)
        cls.process = subprocess.Popen([CADDY, "run", "--config", str(path), "--adapter", "caddyfile"], env=env, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        for _ in range(60):
            try:
                with socket.create_connection(("127.0.0.1", cls.apex), timeout=.2):
                    return
            except OSError:
                time.sleep(.1)
        cls.tearDownClass()
        raise AssertionError("Local Caddy did not start")

    @classmethod
    def tearDownClass(cls):
        cls.process.terminate()
        cls.process.wait(timeout=5)
        cls.temp.cleanup()

    def get(self, path, accept):
        connection = http.client.HTTPConnection("127.0.0.1", self.apex, timeout=5)
        connection.request("GET", path, headers={"Accept": accept})
        reply = connection.getresponse()
        body = reply.read()
        connection.close()
        return reply, body

    def test_browser_gets_maintenance_page_with_503(self):
        reply, body = self.get("/courts/7", "text/html,application/xhtml+xml")
        self.assertEqual(reply.status, 503)
        self.assertEqual(reply.getheader("Retry-After"), "30")
        self.assertEqual(reply.getheader("Cache-Control"), "no-store")
        self.assertEqual(body, (HERE / "maintenance.html").read_bytes())

    def test_api_caller_gets_short_503(self):
        reply, body = self.get("/health", "application/json")
        self.assertEqual(reply.status, 503)
        self.assertNotIn(b"<html", body)


if __name__ == "__main__":
    unittest.main(verbosity=2)
