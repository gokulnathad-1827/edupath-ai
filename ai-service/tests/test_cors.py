import unittest

from fastapi.testclient import TestClient

from app.main import ALLOWED_CORS_HEADERS, ALLOWED_CORS_METHODS, app, parse_cors_origins


class TestCorsConfig(unittest.TestCase):
    def test_explicit_origins_trimmed_and_empty_removed(self):
        result = parse_cors_origins(" http://localhost:5173 , , http://127.0.0.1:5173 , ")
        self.assertEqual(result, ["http://localhost:5173", "http://127.0.0.1:5173"])

    def test_wildcard_origin_raises_value_error(self):
        with self.assertRaisesRegex(ValueError, "Wildcard CORS origin"):
            parse_cors_origins("*")

    def test_wildcard_among_explicit_origins_raises_value_error(self):
        with self.assertRaisesRegex(ValueError, "Wildcard CORS origin"):
            parse_cors_origins("http://localhost:5173, *")

    def test_subdomain_wildcard_origin_raises_value_error(self):
        for origin in ("https://*.example.com", "https://api.*.example.com", "http://localhost:*"):
            with self.subTest(origin=origin):
                with self.assertRaisesRegex(ValueError, "Wildcard CORS origin"):
                    parse_cors_origins(origin)

    def test_cors_allowed_methods_and_headers_are_restricted(self):
        self.assertEqual(ALLOWED_CORS_METHODS, ["GET", "POST", "OPTIONS"])
        self.assertEqual(
            ALLOWED_CORS_HEADERS,
            ["Content-Type", "Authorization", "X-Internal-API-Key"],
        )

        client = TestClient(app)

        ok_preflight = client.options(
            "/api/ai/career-recommendation",
            headers={
                "Origin": "http://localhost:5173",
                "Access-Control-Request-Method": "POST",
                "Access-Control-Request-Headers": "Content-Type, Authorization, X-Internal-API-Key",
            },
        )
        self.assertEqual(ok_preflight.status_code, 200)
        self.assertEqual(
            ok_preflight.headers.get("access-control-allow-origin"),
            "http://localhost:5173",
        )
        self.assertEqual(
            ok_preflight.headers.get("access-control-allow-credentials"),
            "true",
        )

        bad_method = client.options(
            "/api/ai/career-recommendation",
            headers={
                "Origin": "http://localhost:5173",
                "Access-Control-Request-Method": "DELETE",
            },
        )
        self.assertEqual(bad_method.status_code, 400)

        bad_header = client.options(
            "/api/ai/career-recommendation",
            headers={
                "Origin": "http://localhost:5173",
                "Access-Control-Request-Method": "POST",
                "Access-Control-Request-Headers": "X-Disallowed-Header",
            },
        )
        self.assertEqual(bad_header.status_code, 400)

        disallowed_origin = client.options(
            "/api/ai/career-recommendation",
            headers={
                "Origin": "https://evil.example.com",
                "Access-Control-Request-Method": "POST",
            },
        )
        self.assertEqual(disallowed_origin.status_code, 400)
        self.assertIsNone(disallowed_origin.headers.get("access-control-allow-origin"))


if __name__ == "__main__":
    unittest.main()
