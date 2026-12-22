import asyncio
import json
import os
import unittest
from unittest.mock import MagicMock, patch

from fastapi.testclient import TestClient

from app.main import MAX_REQUEST_BODY_BYTES, app, is_reload_enabled
from app.services.ollama_service import OllamaService, OllamaServiceError
from tests.test_auth_and_docs import (
    TEST_INTERNAL_KEY,
    career_payload,
    dropout_explanation_payload,
    dropout_payload,
    mock_career_response,
)


class TestAiServiceHardening(unittest.TestCase):
    def setUp(self):
        self.client = TestClient(app)
        self.headers = {"X-Internal-API-Key": TEST_INTERNAL_KEY}

    def test_career_route_sanitizes_all_error_types(self):
        secret_detail = "secret-cf-token-or-internal-path-xyz"
        cases = [
            (ValueError(secret_detail), 500, "AI service configuration error."),
            (OllamaServiceError(secret_detail), 503, "AI service is temporarily unavailable."),
            (RuntimeError(secret_detail), 503, "AI service is temporarily unavailable."),
        ]

        with patch.dict(os.environ, {"AI_INTERNAL_API_KEY": TEST_INTERNAL_KEY}):
            for exc, expected_status, expected_detail in cases:
                with self.subTest(exc_type=type(exc).__name__):
                    with patch(
                        "app.routes.career.ai_service_instance.process_career_assessment",
                        side_effect=exc,
                    ):
                        with self.assertLogs("career_route", level="WARNING") as captured:
                            res = self.client.post(
                                "/api/ai/career-recommendation",
                                json=career_payload(),
                                headers=self.headers,
                            )
                    self.assertEqual(res.status_code, expected_status)
                    self.assertEqual(res.json(), {"detail": expected_detail})
                    self.assertNotIn(secret_detail, res.text)
                    self.assertNotIn(secret_detail, "\n".join(captured.output))

    def test_dropout_routes_sanitize_errors(self):
        secret_detail = "sklearn-internal-traceback-secret-999"

        with patch.dict(os.environ, {"AI_INTERNAL_API_KEY": TEST_INTERNAL_KEY}):
            with patch(
                "app.routes.dropout.dropout_risk_service.predict",
                side_effect=RuntimeError(secret_detail),
            ):
                with self.assertLogs("dropout_route", level="ERROR") as captured:
                    res = self.client.post(
                        "/api/ai/dropout-risk",
                        json=dropout_payload(),
                        headers=self.headers,
                    )
            self.assertEqual(res.status_code, 500)
            self.assertEqual(res.json(), {"detail": "Dropout risk prediction failed."})
            self.assertNotIn(secret_detail, res.text)
            self.assertNotIn(secret_detail, "\n".join(captured.output))

            with patch(
                "app.routes.dropout.ollama_service.explain_dropout_risk",
                side_effect=RuntimeError(secret_detail),
            ):
                with self.assertLogs("dropout_route", level="ERROR") as captured:
                    res = self.client.post(
                        "/api/ai/dropout-explanation",
                        json=dropout_explanation_payload(),
                        headers=self.headers,
                    )
            self.assertEqual(res.status_code, 500)
            self.assertEqual(res.json(), {"detail": "Dropout explanation generation failed."})
            self.assertNotIn(secret_detail, res.text)
            self.assertNotIn(secret_detail, "\n".join(captured.output))

    def test_ollama_service_does_not_log_raw_output_or_exception_details(self):
        service = OllamaService()
        raw_secret_output = "SENSITIVE_STUDENT_NAME_AND_TOKEN_LEAK"

        with self.assertLogs("ollama_service", level="ERROR") as captured:
            parsed = service._parse_json_response(raw_secret_output)
        self.assertEqual(parsed, {})
        self.assertNotIn(raw_secret_output, "\n".join(captured.output))

        # Check explain_dropout_risk fallback does not log raw exception message
        mock_cm = MagicMock()
        mock_client = MagicMock()
        mock_client.post.side_effect = RuntimeError(raw_secret_output)
        mock_cm.__enter__.return_value = mock_client
        mock_cm.__exit__.return_value = False

        from app.schemas.dropout_explanation import DropoutExplanationRequest

        req = DropoutExplanationRequest(**dropout_explanation_payload())
        with patch("app.services.ollama_service.httpx.Client", return_value=mock_cm):
            with self.assertLogs("ollama_service", level="WARNING") as captured:
                fallback = service.explain_dropout_risk(req)
        self.assertFalse(fallback.ollama_available)
        self.assertNotIn(raw_secret_output, "\n".join(captured.output))

    def test_pydantic_validation_rejects_out_of_range_and_oversized_inputs(self):
        with patch.dict(os.environ, {"AI_INTERNAL_API_KEY": TEST_INTERNAL_KEY}):
            # Career schema violations
            bad_careers = [
                {**career_payload(), "interests": ["x"] * 26},
                {**career_payload(), "interests": ["x" * 101]},
                {**career_payload(), "overallPercentage": 100.1},
                {**career_payload(), "overallPercentage": -0.1},
                {**career_payload(), "careerGoal": "g" * 201},
                {**career_payload(), "extraCurricularActivities": "a" * 501},
            ]
            for payload in bad_careers:
                with self.subTest(route="career", payload_keys=list(payload.keys())):
                    res = self.client.post(
                        "/api/ai/career-recommendation",
                        json=payload,
                        headers=self.headers,
                    )
                    self.assertEqual(res.status_code, 422)

            # Dropout risk schema violations
            bad_dropouts = [
                {**dropout_payload(), "age": 4},
                {**dropout_payload(), "age": 101},
                {**dropout_payload(), "grade": 0},
                {**dropout_payload(), "grade": 21},
                {**dropout_payload(), "attendance_percentage": 101.0},
                {**dropout_payload(), "study_hours_per_day": 25.0},
                {**dropout_payload(), "behavior_score": -1.0},
                {**dropout_payload(), "behavior_score": 101.0},
                {**dropout_payload(), "previous_failures": -1},
                {**dropout_payload(), "gender": ""},
                {**dropout_payload(), "parental_support": "p" * 51},
                {**dropout_payload(), "academic_trend": "t" * 51},
            ]
            for payload in bad_dropouts:
                with self.subTest(route="dropout-risk"):
                    res = self.client.post(
                        "/api/ai/dropout-risk",
                        json=payload,
                        headers=self.headers,
                    )
                    self.assertEqual(res.status_code, 422)

            # Dropout explanation schema violations
            bad_explanations = [
                {**dropout_explanation_payload(), "confidence": 105.0},
                {**dropout_explanation_payload(), "confidence": -1.0},
                {**dropout_explanation_payload(), "dropout_risk": ""},
                {**dropout_explanation_payload(), "dropout_risk": "r" * 51},
            ]
            for payload in bad_explanations:
                with self.subTest(route="dropout-explanation"):
                    res = self.client.post(
                        "/api/ai/dropout-explanation",
                        json=payload,
                        headers=self.headers,
                    )
                    self.assertEqual(res.status_code, 422)

    def _run_raw_asgi_request(self, chunks: list[bytes], extra_headers: list[tuple[bytes, bytes]] | None = None):
        headers = [
            (b"x-internal-api-key", TEST_INTERNAL_KEY.encode("utf-8")),
            (b"content-type", b"application/json"),
        ]
        if extra_headers:
            headers.extend(extra_headers)

        async def invoke():
            idx = 0

            async def receive():
                nonlocal idx
                if idx < len(chunks):
                    chunk = chunks[idx]
                    idx += 1
                    return {
                        "type": "http.request",
                        "body": chunk,
                        "more_body": idx < len(chunks),
                    }
                return {"type": "http.request", "body": b"", "more_body": False}

            sent = []

            async def send(message):
                sent.append(message)

            scope = {
                "type": "http",
                "asgi": {"version": "3.0"},
                "http_version": "1.1",
                "method": "POST",
                "scheme": "http",
                "path": "/api/ai/career-recommendation",
                "raw_path": b"/api/ai/career-recommendation",
                "query_string": b"",
                "headers": headers,
                "client": ("127.0.0.1", 12345),
                "server": ("127.0.0.1", 8084),
            }
            await app(scope, receive, send)
            start = next(m for m in sent if m["type"] == "http.response.start")
            body = b"".join(m.get("body", b"") for m in sent if m["type"] == "http.response.body")
            res_headers = {k.decode("latin-1").lower(): v.decode("latin-1") for k, v in start.get("headers", [])}
            return start["status"], res_headers, json.loads(body.decode("utf-8"))

        return asyncio.run(invoke())

    def test_request_body_size_limit_returns_413_and_rejects_bad_content_length(self):
        oversized = b'{"data":"' + (b"a" * (MAX_REQUEST_BODY_BYTES + 1)) + b'"}'
        with patch.dict(os.environ, {"AI_INTERNAL_API_KEY": TEST_INTERNAL_KEY}):
            # Existing oversized Content-Length -> 413 with allowed-origin CORS header
            res = self.client.post(
                "/api/ai/career-recommendation",
                content=oversized,
                headers={
                    **self.headers,
                    "Content-Type": "application/json",
                    "Origin": "http://localhost:5173",
                },
            )
            self.assertEqual(res.status_code, 413)
            self.assertEqual(res.json(), {"detail": "Request body too large."})
            self.assertEqual(
                res.headers.get("access-control-allow-origin"),
                "http://localhost:5173",
            )

            # Malformed / non-numeric Content-Length -> 400
            for bad_value in (b"not-a-number", b"-1", b"+10", b"1_000", b""):
                with self.subTest(content_length=bad_value):
                    status_code, _, data = self._run_raw_asgi_request(
                        [b"{}"],
                        extra_headers=[(b"content-length", bad_value)],
                    )
                    self.assertEqual(status_code, 400)
                    self.assertEqual(data, {"detail": "Invalid Content-Length header."})

            # Duplicate Content-Length headers (even matching values) -> 400
            status_code, _, data = self._run_raw_asgi_request(
                [b"{}"],
                extra_headers=[(b"content-length", b"2"), (b"content-length", b"2")],
            )
            self.assertEqual(status_code, 400)
            self.assertEqual(data, {"detail": "Duplicate Content-Length header."})

            # Chunked/streamed body exceeding 64 KB without Content-Length -> 413
            chunk1 = oversized[:32768]
            chunk2 = oversized[32768:]
            status_code, res_headers, data = self._run_raw_asgi_request(
                [chunk1, chunk2],
                extra_headers=[(b"origin", b"http://localhost:5173")],
            )
            self.assertEqual(status_code, 413)
            self.assertEqual(data, {"detail": "Request body too large."})
            self.assertEqual(
                res_headers.get("access-control-allow-origin"),
                "http://localhost:5173",
            )

            # Chunked/streamed valid body within 64 KB -> normal downstream processing
            valid_bytes = json.dumps(career_payload()).encode("utf-8")
            mid = len(valid_bytes) // 2
            with patch(
                "app.routes.career.ai_service_instance.process_career_assessment",
                return_value=mock_career_response(),
            ):
                status_code, _, data = self._run_raw_asgi_request(
                    [valid_bytes[:mid], valid_bytes[mid:]]
                )
            self.assertEqual(status_code, 200)
            self.assertEqual(data["summary"], "Strong technical background.")

    def test_uvicorn_reload_defaults_to_false(self):
        for env, expected in [
            ({}, False),
            ({"UVICORN_RELOAD": "false"}, False),
            ({"UVICORN_RELOAD": "1"}, False),
            ({"UVICORN_RELOAD": "true"}, True),
            ({"UVICORN_RELOAD": " TRUE "}, True),
        ]:
            with self.subTest(env=env):
                with patch.dict(os.environ, env, clear=True):
                    self.assertEqual(is_reload_enabled(), expected)


if __name__ == "__main__":
    unittest.main()
