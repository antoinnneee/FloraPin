import http.client
import json
import re
import threading
import unittest
from http.server import ThreadingHTTPServer

import server as opt_server


class ServerSecurityTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls) -> None:
        cls.httpd = ThreadingHTTPServer(("127.0.0.1", 0), opt_server.OptimizerHandler)
        cls.httpd.csrf_token = "test-csrf-token-123"
        cls.port = cls.httpd.server_address[1]
        cls.thread = threading.Thread(target=cls.httpd.serve_forever, daemon=True)
        cls.thread.start()

    @classmethod
    def tearDownClass(cls) -> None:
        cls.httpd.shutdown()
        cls.httpd.server_close()
        cls.thread.join(timeout=2)

    def _request(self, method: str, path: str, body: bytes | None = None, headers: dict | None = None):
        conn = http.client.HTTPConnection("127.0.0.1", self.port, timeout=5)
        try:
            conn.request(method, path, body=body, headers=headers or {})
            resp = conn.getresponse()
            data = resp.read()
            return resp.status, data
        finally:
            conn.close()

    def test_index_injects_csrf_meta(self) -> None:
        status, body = self._request("GET", "/", headers={"Host": f"127.0.0.1:{self.port}"})
        self.assertEqual(status, 200)
        match = re.search(rb'<meta name="florapin-token" content="([^"]+)">', body)
        self.assertIsNotNone(match)
        self.assertEqual(match.group(1).decode("utf-8"), self.httpd.csrf_token)

    def test_post_without_csrf_token_is_rejected(self) -> None:
        status, _ = self._request(
            "POST",
            "/api/preview",
            body=b"{}",
            headers={"Host": f"127.0.0.1:{self.port}", "Content-Type": "application/json"},
        )
        self.assertEqual(status, 403)

    def test_post_with_cross_site_origin_is_rejected(self) -> None:
        status, _ = self._request(
            "POST",
            "/api/preview",
            body=b"{}",
            headers={
                "Host": f"127.0.0.1:{self.port}",
                "Origin": "https://evil.example",
                "X-FloraPin-Token": self.httpd.csrf_token,
                "Content-Type": "application/json",
            },
        )
        self.assertEqual(status, 403)

    def test_post_with_bad_host_is_rejected(self) -> None:
        status, _ = self._request(
            "POST",
            "/api/preview",
            body=b"{}",
            headers={
                "Host": "evil.example",
                "X-FloraPin-Token": self.httpd.csrf_token,
                "Content-Type": "application/json",
            },
        )
        self.assertEqual(status, 403)

    def test_post_with_text_plain_is_rejected(self) -> None:
        status, _ = self._request(
            "POST",
            "/api/preview",
            body=b"{}",
            headers={
                "Host": f"127.0.0.1:{self.port}",
                "X-FloraPin-Token": self.httpd.csrf_token,
                "Content-Type": "text/plain",
            },
        )
        self.assertEqual(status, 415)

    def test_post_oversized_json_is_rejected(self) -> None:
        payload = b"{" + b" " * (opt_server._MAX_JSON_BYTES + 10) + b"}"
        status, _ = self._request(
            "POST",
            "/api/preview",
            body=payload,
            headers={
                "Host": f"127.0.0.1:{self.port}",
                "X-FloraPin-Token": self.httpd.csrf_token,
                "Content-Type": "application/json",
            },
        )
        self.assertEqual(status, 413)

    def test_optimize_rejects_non_pmtiles_output(self) -> None:
        payload = json.dumps({"input_path": "a.pmtiles", "output_path": "C:/tmp/evil.bat"}).encode("utf-8")
        status, _ = self._request(
            "POST",
            "/api/optimize",
            body=payload,
            headers={
                "Host": f"127.0.0.1:{self.port}",
                "Origin": f"http://127.0.0.1:{self.port}",
                "X-FloraPin-Token": self.httpd.csrf_token,
                "Content-Type": "application/json",
            },
        )
        self.assertEqual(status, 400)


if __name__ == "__main__":
    unittest.main()
