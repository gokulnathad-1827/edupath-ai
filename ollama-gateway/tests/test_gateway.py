import unittest
from unittest.mock import AsyncMock, MagicMock, patch

import httpx
from fastapi.testclient import TestClient

import gateway

TEST_TOKEN = "a" * 32 + "-test-gateway-token-value"
WRONG_TOKEN = "b" * 32 + "-wrong-gateway-token-value"


def make_async_client_mock(get_res=None, post_res=None, get_side_effect=None, post_side_effect=None):
    mock_client = AsyncMock()
    if get_side_effect is not None:
        mock_client.get.side_effect = get_side_effect
    else:
        mock_client.get.return_value = get_res

    if post_side_effect is not None:
        mock_client.post.side_effect = post_side_effect
    else:
        mock_client.post.return_value = post_res

    mock_cm = MagicMock()
    mock_cm.__aenter__ = AsyncMock(return_value=mock_client)
    mock_cm.__aexit__ = AsyncMock(return_value=False)
    return mock_cm, mock_client


class TestOllamaGateway(unittest.TestCase):
    def _auth_headers(self, token: str = TEST_TOKEN) -> dict[str, str]:
        return {"Authorization": f"Bearer {token}"}

    def test_validate_gateway_token_enforces_min_length(self):
        with self.assertRaises(RuntimeError):
            gateway.validate_gateway_token(None)
        with self.assertRaises(RuntimeError):
            gateway.validate_gateway_token("")
        with self.assertRaises(RuntimeError):
            gateway.validate_gateway_token("short-token")
        with self.assertRaises(RuntimeError):
            gateway.validate_gateway_token("x" * 31)
        self.assertEqual(gateway.validate_gateway_token("  " + TEST_TOKEN + "  "), TEST_TOKEN)

    def test_startup_fails_closed_without_valid_token(self):
        with patch.dict("os.environ", {"OLLAMA_GATEWAY_TOKEN": "too-short"}, clear=False):
            app = gateway.create_app()
            with self.assertRaises(RuntimeError):
                with TestClient(app):
                    pass

    def test_openapi_and_docs_are_disabled(self):
        app = gateway.create_app(token=TEST_TOKEN)
        self.assertIsNone(app.docs_url)
        self.assertIsNone(app.redoc_url)
        self.assertIsNone(app.openapi_url)

    def test_unauthorized_requests_rejected_without_forwarding_or_logging_token(self):
        app = gateway.create_app(token=TEST_TOKEN)
        with TestClient(app) as client:
            with patch("gateway.httpx.AsyncClient") as mock_async_cls:
                cases = [
                    {},
                    {"Authorization": "Basic abc123"},
                    {"Authorization": "Bearer"},
                    {"Authorization": f"Bearer {WRONG_TOKEN}"},
                    {"Authorization": f"Bearer  {TEST_TOKEN}"},
                ]
                with self.assertLogs("ollama_gateway", level="INFO") as captured:
                    for headers in cases:
                        res = client.get("/api/tags", headers=headers)
                        self.assertEqual(res.status_code, 401)
                        self.assertEqual(res.headers.get("www-authenticate"), "Bearer")
                        self.assertEqual(res.json(), {"detail": "Unauthorized"})
                mock_async_cls.assert_not_called()

        logs = "\n".join(captured.output)
        self.assertNotIn(TEST_TOKEN, logs)
        self.assertNotIn(WRONG_TOKEN, logs)

    def test_get_api_tags_forwards_to_local_ollama_without_auth_headers(self):
        upstream_res = MagicMock(status_code=200)
        upstream_res.json.return_value = {"models": [{"name": "llama3.2:3b"}]}
        cm, mock_client = make_async_client_mock(get_res=upstream_res)

        app = gateway.create_app(token=TEST_TOKEN)
        with TestClient(app) as client:
            with patch("gateway.httpx.AsyncClient", return_value=cm):
                res = client.get(
                    "/api/tags",
                    headers={
                        **self._auth_headers(),
                        "CF-Access-Client-Id": "should-strip",
                        "Cookie": "session=should-strip",
                    },
                )

        self.assertEqual(res.status_code, 200)
        self.assertEqual(res.json(), {"models": [{"name": "llama3.2:3b"}]})
        mock_client.get.assert_awaited_once_with("http://127.0.0.1:11434/api/tags")

    def test_post_api_generate_forwards_json_without_auth_headers(self):
        upstream_res = MagicMock(status_code=200)
        upstream_res.json.return_value = {"response": "{\"ok\": true}", "done": True}
        cm, mock_client = make_async_client_mock(post_res=upstream_res)

        payload = {"model": "llama3.2:3b", "prompt": "Hello", "stream": False}
        app = gateway.create_app(token=TEST_TOKEN)
        with TestClient(app) as client:
            with patch("gateway.httpx.AsyncClient", return_value=cm):
                with self.assertLogs("ollama_gateway", level="INFO") as captured:
                    res = client.post(
                        "/api/generate",
                        json=payload,
                        headers={
                            **self._auth_headers(),
                            "CF-Access-Client-Secret": "should-strip",
                        },
                    )

        self.assertEqual(res.status_code, 200)
        self.assertEqual(res.json(), {"response": "{\"ok\": true}", "done": True})
        mock_client.post.assert_awaited_once_with(
            "http://127.0.0.1:11434/api/generate",
            json=payload,
            headers={"Content-Type": "application/json"},
        )
        self.assertNotIn(TEST_TOKEN, "\n".join(captured.output))

    def test_disallowed_routes_and_methods_blocked(self):
        app = gateway.create_app(token=TEST_TOKEN)
        with TestClient(app) as client:
            with patch("gateway.httpx.AsyncClient") as mock_async_cls:
                blocked = [
                    ("POST", "/api/pull"),
                    ("DELETE", "/api/delete"),
                    ("POST", "/api/chat"),
                    ("POST", "/api/tags"),
                    ("GET", "/api/generate"),
                    ("GET", "/docs"),
                    ("GET", "/redoc"),
                    ("GET", "/openapi.json"),
                ]
                for method, path in blocked:
                    res = client.request(method, path, headers=self._auth_headers())
                    self.assertEqual(res.status_code, 403, f"Expected 403 for {method} {path}")
                    self.assertEqual(res.json(), {"detail": "Endpoint not allowed"})
                mock_async_cls.assert_not_called()

    def test_oversized_and_invalid_payloads_rejected(self):
        app = gateway.create_app(token=TEST_TOKEN, max_body_bytes=64)
        with TestClient(app) as client:
            with patch("gateway.httpx.AsyncClient") as mock_async_cls:
                # Oversized JSON payload
                res_big = client.post(
                    "/api/generate",
                    json={"prompt": "x" * 200},
                    headers=self._auth_headers(),
                )
                self.assertEqual(res_big.status_code, 413)

                # Non-JSON Content-Type
                res_ct = client.post(
                    "/api/generate",
                    content="hello",
                    headers={**self._auth_headers(), "Content-Type": "text/plain"},
                )
                self.assertEqual(res_ct.status_code, 415)

                # Malformed JSON
                res_bad_json = client.post(
                    "/api/generate",
                    content="{bad",
                    headers={**self._auth_headers(), "Content-Type": "application/json"},
                )
                self.assertEqual(res_bad_json.status_code, 400)

                # Non-object JSON
                res_array = client.post(
                    "/api/generate",
                    json=["not", "an", "object"],
                    headers=self._auth_headers(),
                )
                self.assertEqual(res_array.status_code, 400)

                mock_async_cls.assert_not_called()

    def test_upstream_errors_return_safe_messages(self):
        app = gateway.create_app(token=TEST_TOKEN)
        with TestClient(app) as client:
            cm_err, _ = make_async_client_mock(
                get_side_effect=httpx.ConnectError("Connection refused")
            )
            with patch("gateway.httpx.AsyncClient", return_value=cm_err):
                res = client.get("/api/tags", headers=self._auth_headers())
            self.assertEqual(res.status_code, 502)
            self.assertEqual(res.json(), {"detail": "Ollama upstream is unavailable"})

            cm_timeout, _ = make_async_client_mock(
                post_side_effect=httpx.ReadTimeout("Timed out")
            )
            with patch("gateway.httpx.AsyncClient", return_value=cm_timeout):
                res = client.post(
                    "/api/generate",
                    json={"model": "llama3.2:3b", "prompt": "hi"},
                    headers=self._auth_headers(),
                )
            self.assertEqual(res.status_code, 504)
            self.assertEqual(res.json(), {"detail": "Ollama upstream timed out"})


if __name__ == "__main__":
    unittest.main()
