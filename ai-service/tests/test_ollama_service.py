import json
import os
import unittest
from unittest.mock import MagicMock, patch

import httpx

from app.schemas.dropout import DropoutRiskRequest
from app.schemas.dropout_explanation import DropoutExplanationRequest
from app.services.ollama_service import OllamaService


def make_sample_request() -> DropoutExplanationRequest:
    return DropoutExplanationRequest(
        dropout_risk="Low",
        confidence=88.5,
        student=DropoutRiskRequest(
            age=15,
            gender="Female",
            grade=10,
            attendance_percentage=94.0,
            previous_percentage=87.0,
            current_percentage=91.0,
            mathematics_score=92.0,
            science_score=90.0,
            english_score=89.0,
            computer_score=93.0,
            assignment_completion_rate=95.0,
            study_hours_per_day=3.5,
            behavior_score=9.0,
            parental_support="High",
            previous_failures=0,
            academic_trend="Improving",
        ),
    )


def make_mock_client(get_response=None, post_response=None, get_side_effect=None, post_side_effect=None):
    mock_client = MagicMock()
    if get_side_effect is not None:
        mock_client.get.side_effect = get_side_effect
    else:
        mock_client.get.return_value = get_response

    if post_side_effect is not None:
        mock_client.post.side_effect = post_side_effect
    else:
        mock_client.post.return_value = post_response

    mock_cm = MagicMock()
    mock_cm.__enter__.return_value = mock_client
    mock_cm.__exit__.return_value = False
    return mock_cm, mock_client


def make_valid_generate_response():
    llm_json = json.dumps(
        {
            "explanation": "Strong attendance and improving marks indicate low dropout risk.",
            "key_factors": ["High attendance", "Consistent study habits"],
            "recommendations": {
                "student": ["Keep up current study schedule."],
                "teacher": ["Offer enrichment activities."],
                "parent": ["Continue encouraging consistent routines."],
                "counselor": ["Check in periodically on goals."],
            },
        }
    )
    mock_response = MagicMock()
    mock_response.raise_for_status.return_value = None
    mock_response.json.return_value = {"response": llm_json}
    return mock_response


class TestOllamaServiceCloudflareAccess(unittest.TestCase):
    def _create_service(self, env_overrides: dict[str, str]) -> OllamaService:
        base_env = {
            "OLLAMA_BASE_URL": "https://ollama.example.com/",
            "OLLAMA_MODEL": "llama3.2:3b",
        }
        base_env.update(env_overrides)
        with patch.dict(os.environ, base_env, clear=True):
            return OllamaService()

    def test_local_ollama_without_cloudflare_credentials(self):
        service = self._create_service({"OLLAMA_BASE_URL": "http://localhost:11434"})
        self.assertEqual(service._build_headers(), {})

        tags_response = MagicMock(status_code=200)
        cm_get, client_get = make_mock_client(get_response=tags_response)
        with patch("app.services.ollama_service.httpx.Client", return_value=cm_get) as mock_client_cls:
            available = service.check_availability()
        self.assertTrue(available)
        mock_client_cls.assert_called_once_with(timeout=3.0)
        client_get.get.assert_called_once_with("http://localhost:11434/api/tags", headers={})

        gen_response = make_valid_generate_response()
        cm_post, client_post = make_mock_client(post_response=gen_response)
        sample_request = make_sample_request()
        with patch("app.services.ollama_service.httpx.Client", return_value=cm_post) as mock_client_cls:
            result = service.explain_dropout_risk(sample_request)

        mock_client_cls.assert_called_once_with(timeout=300.0)
        client_post.post.assert_called_once()
        args, kwargs = client_post.post.call_args
        self.assertEqual(args[0], "http://localhost:11434/api/generate")
        self.assertEqual(kwargs["headers"], {})
        self.assertEqual(kwargs["json"]["model"], "llama3.2:3b")
        self.assertFalse(kwargs["json"]["stream"])
        self.assertEqual(kwargs["json"]["format"], "json")
        self.assertEqual(kwargs["json"]["options"], {"num_predict": 500, "temperature": 0.3})
        self.assertTrue(result.ollama_available)
        self.assertEqual(result.dropout_risk, "Low")
        self.assertEqual(result.confidence, 88.5)
        self.assertEqual(result.ai_provider, "ollama")
        self.assertEqual(result.key_factors, ["High attendance", "Consistent study habits"])

    def test_cloudflare_access_with_both_credentials(self):
        client_id = "test-cf-client-id-value"
        client_secret = "test-cf-client-secret-value"
        expected_headers = {
            "CF-Access-Client-Id": client_id,
            "CF-Access-Client-Secret": client_secret,
        }

        service = self._create_service(
            {
                "CF_ACCESS_CLIENT_ID": f"  {client_id}  ",
                "CF_ACCESS_CLIENT_SECRET": f"  {client_secret}  ",
            }
        )
        self.assertEqual(service._build_headers(), expected_headers)

        tags_response = MagicMock(status_code=200)
        cm_get, client_get = make_mock_client(get_response=tags_response)
        with patch("app.services.ollama_service.httpx.Client", return_value=cm_get):
            available = service.check_availability()
        self.assertTrue(available)
        client_get.get.assert_called_once_with(
            "https://ollama.example.com/api/tags",
            headers=expected_headers,
        )

        gen_response = make_valid_generate_response()
        cm_post, client_post = make_mock_client(post_response=gen_response)
        with patch("app.services.ollama_service.httpx.Client", return_value=cm_post):
            with self.assertLogs("ollama_service", level="INFO") as captured:
                result = service.explain_dropout_risk(make_sample_request())

        client_post.post.assert_called_once()
        args, kwargs = client_post.post.call_args
        self.assertEqual(args[0], "https://ollama.example.com/api/generate")
        self.assertEqual(kwargs["headers"], expected_headers)
        self.assertTrue(result.ollama_available)

        combined_logs = "\n".join(captured.output)
        self.assertNotIn(client_id, combined_logs)
        self.assertNotIn(client_secret, combined_logs)

    def test_incomplete_cloudflare_credentials_only_id_set(self):
        client_id = "only-id-configured"
        service = self._create_service(
            {
                "CF_ACCESS_CLIENT_ID": client_id,
                "CF_ACCESS_CLIENT_SECRET": "   ",
            }
        )

        with self.assertRaisesRegex(ValueError, "Incomplete Cloudflare Access configuration"):
            service._build_headers()

        with patch("app.services.ollama_service.httpx.Client") as mock_client_cls:
            with self.assertLogs("ollama_service", level="ERROR") as captured:
                available = service.check_availability()
        self.assertFalse(available)
        mock_client_cls.assert_not_called()
        self.assertNotIn(client_id, "\n".join(captured.output))

        with patch("app.services.ollama_service.httpx.Client") as mock_client_cls:
            with self.assertRaisesRegex(ValueError, "Incomplete Cloudflare Access configuration") as exc_ctx:
                service.explain_dropout_risk(make_sample_request())
        mock_client_cls.assert_not_called()
        self.assertNotIn(client_id, str(exc_ctx.exception))

    def test_incomplete_cloudflare_credentials_only_secret_set(self):
        client_secret = "only-secret-configured"
        service = self._create_service(
            {
                "CF_ACCESS_CLIENT_SECRET": client_secret,
            }
        )

        with self.assertRaisesRegex(ValueError, "Incomplete Cloudflare Access configuration"):
            service._build_headers()

        with patch("app.services.ollama_service.httpx.Client") as mock_client_cls:
            with self.assertLogs("ollama_service", level="ERROR") as captured:
                available = service.check_availability()
        self.assertFalse(available)
        mock_client_cls.assert_not_called()
        self.assertNotIn(client_secret, "\n".join(captured.output))

        with patch("app.services.ollama_service.httpx.Client") as mock_client_cls:
            with self.assertRaisesRegex(ValueError, "Incomplete Cloudflare Access configuration") as exc_ctx:
                service.explain_dropout_risk(make_sample_request())
        mock_client_cls.assert_not_called()
        self.assertNotIn(client_secret, str(exc_ctx.exception))

    def test_existing_fallback_behaviour_on_ollama_error(self):
        service = self._create_service(
            {
                "CF_ACCESS_CLIENT_ID": "test-id",
                "CF_ACCESS_CLIENT_SECRET": "test-secret",
            }
        )
        cm_get, _ = make_mock_client(get_side_effect=httpx.ConnectError("Connection refused"))
        with patch("app.services.ollama_service.httpx.Client", return_value=cm_get):
            self.assertFalse(service.check_availability())

        cm_post, _ = make_mock_client(post_side_effect=httpx.ConnectError("Connection refused"))
        sample_request = make_sample_request()
        with patch("app.services.ollama_service.httpx.Client", return_value=cm_post):
            with self.assertLogs("ollama_service", level="WARNING") as captured:
                result = service.explain_dropout_risk(sample_request)

        self.assertFalse(result.ollama_available)
        self.assertEqual(result.dropout_risk, sample_request.dropout_risk)
        self.assertEqual(result.confidence, sample_request.confidence)
        self.assertEqual(result.explanation, "AI explanation service is temporarily unavailable.")
        self.assertEqual(result.key_factors, [])
        self.assertEqual(result.recommendations.student, [])
        self.assertEqual(result.recommendations.teacher, [])
        self.assertEqual(result.recommendations.parent, [])
        self.assertEqual(result.recommendations.counselor, [])
        self.assertEqual(result.ai_provider, "ollama")
        self.assertEqual(result.model, "llama3.2:3b")

        combined_logs = "\n".join(captured.output)
        self.assertNotIn("test-id", combined_logs)
        self.assertNotIn("test-secret", combined_logs)

    def test_bearer_api_key_authentication(self):
        api_key = "test-ollama-api-key-value"
        expected_headers = {"Authorization": f"Bearer {api_key}"}

        service = self._create_service({"OLLAMA_API_KEY": f"  {api_key}  "})
        self.assertEqual(service._build_headers(), expected_headers)

        tags_response = MagicMock(status_code=200)
        cm_get, client_get = make_mock_client(get_response=tags_response)
        with patch("app.services.ollama_service.httpx.Client", return_value=cm_get):
            self.assertTrue(service.check_availability())
        client_get.get.assert_called_once_with(
            "https://ollama.example.com/api/tags",
            headers=expected_headers,
        )

        gen_response = make_valid_generate_response()
        cm_post, client_post = make_mock_client(post_response=gen_response)
        with patch("app.services.ollama_service.httpx.Client", return_value=cm_post):
            with self.assertLogs("ollama_service", level="INFO") as captured:
                result = service.explain_dropout_risk(make_sample_request())

        self.assertTrue(result.ollama_available)
        _, kwargs = client_post.post.call_args
        self.assertEqual(kwargs["headers"], expected_headers)
        self.assertNotIn(api_key, "\n".join(captured.output))

    def test_both_bearer_and_cloudflare_access_headers(self):
        api_key = "combined-ollama-api-key"
        client_id = "combined-cf-client-id"
        client_secret = "combined-cf-client-secret"
        expected_headers = {
            "CF-Access-Client-Id": client_id,
            "CF-Access-Client-Secret": client_secret,
            "Authorization": f"Bearer {api_key}",
        }

        service = self._create_service(
            {
                "OLLAMA_API_KEY": api_key,
                "CF_ACCESS_CLIENT_ID": client_id,
                "CF_ACCESS_CLIENT_SECRET": client_secret,
            }
        )
        self.assertEqual(service._build_headers(), expected_headers)

        tags_response = MagicMock(status_code=200)
        cm_get, client_get = make_mock_client(get_response=tags_response)
        with patch("app.services.ollama_service.httpx.Client", return_value=cm_get):
            self.assertTrue(service.check_availability())
        client_get.get.assert_called_once_with(
            "https://ollama.example.com/api/tags",
            headers=expected_headers,
        )

        gen_response = make_valid_generate_response()
        cm_post, client_post = make_mock_client(post_response=gen_response)
        with patch("app.services.ollama_service.httpx.Client", return_value=cm_post):
            with self.assertLogs("ollama_service", level="INFO") as captured:
                result = service.explain_dropout_risk(make_sample_request())

        self.assertTrue(result.ollama_available)
        _, kwargs = client_post.post.call_args
        self.assertEqual(kwargs["headers"], expected_headers)

        combined_logs = "\n".join(captured.output)
        self.assertNotIn(api_key, combined_logs)
        self.assertNotIn(client_id, combined_logs)
        self.assertNotIn(client_secret, combined_logs)


if __name__ == "__main__":
    unittest.main()
