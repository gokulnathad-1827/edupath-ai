import json
import os
import unittest
from unittest.mock import MagicMock, patch

import httpx

from fastapi import FastAPI
from fastapi.testclient import TestClient

from app.routes.career import router as career_router
from app.schemas.career import CareerAssessmentRequest, CareerRecommendationResponse
from app.schemas.dropout import DropoutRiskRequest
from app.schemas.dropout_explanation import DropoutExplanationRequest
from app.services.ai_service import AIService
from app.services.ollama_service import (
    OllamaResponseError,
    OllamaService,
    OllamaServiceError,
)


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


def make_sample_career_request() -> CareerAssessmentRequest:
    return CareerAssessmentRequest(
        interests=["Mathematics", "Computer Science"],
        computerSkills="Advanced",
        mathematicsSkills="Good",
        communicationSkills="Good",
        preferredWorkStyle="Individual",
        overallPercentage=86.5,
        careerGoal="Software / AI Engineer",
        extraCurricularActivities="Coding club and hackathons",
    )


def make_career_generate_response(raw_response: str):
    mock_response = MagicMock()
    mock_response.raise_for_status.return_value = None
    mock_response.json.return_value = {"response": raw_response}
    return mock_response


class TestOllamaCareerRecommendation(unittest.TestCase):
    def _create_service(self, env_overrides: dict[str, str] | None = None) -> OllamaService:
        base_env = {
            "OLLAMA_BASE_URL": "http://127.0.0.1:11435",
            "OLLAMA_MODEL": "llama3.2:3b",
            "OLLAMA_API_KEY": "test-gateway-bearer-token-value-1234",
        }
        if env_overrides:
            base_env.update(env_overrides)
        with patch.dict(os.environ, base_env, clear=True):
            return OllamaService()

    def test_valid_json_response_uses_gateway_auth_and_schema(self):
        token = "test-gateway-bearer-token-value-1234"
        service = self._create_service({"OLLAMA_API_KEY": token})
        payload_dict = {
            "summary": "Strong quantitative and programming profile.",
            "topCareerRecommendations": [
                {
                    "career": "Software Engineer",
                    "matchPercentage": 91,
                    "reason": "High computer skills and hackathon participation.",
                    "requiredSkills": ["Python", "Data Structures", "Git"],
                }
            ],
            "recommendedSkillsToLearn": ["Python", "SQL", "System Design"],
            "learningRoadmap": [
                {
                    "step": 1,
                    "title": "Core Programming",
                    "description": "Practice Python and algorithmic problem solving.",
                },
                {
                    "step": 2,
                    "title": "Build Projects",
                    "description": "Ship small full-stack or ML portfolio apps.",
                },
            ],
            "finalAdvice": "Keep building hands-on projects and exploring internships.",
        }
        mock_res = make_career_generate_response(json.dumps(payload_dict))
        cm_post, client_post = make_mock_client(post_response=mock_res)

        with patch("app.services.ollama_service.httpx.Client", return_value=cm_post) as mock_client_cls:
            with self.assertLogs("ollama_service", level="INFO") as captured:
                result = service.generate_career_recommendation(make_sample_career_request())

        self.assertIsInstance(result, CareerRecommendationResponse)
        self.assertEqual(result.summary, payload_dict["summary"])
        self.assertEqual(len(result.topCareerRecommendations), 1)
        self.assertEqual(result.topCareerRecommendations[0].matchPercentage, 91)
        self.assertEqual(result.recommendedSkillsToLearn, ["Python", "SQL", "System Design"])
        self.assertEqual(len(result.learningRoadmap), 2)
        self.assertEqual(result.learningRoadmap[0].step, 1)
        self.assertEqual(result.finalAdvice, payload_dict["finalAdvice"])

        mock_client_cls.assert_called_once_with(timeout=300.0)
        args, kwargs = client_post.post.call_args
        self.assertEqual(args[0], "http://127.0.0.1:11435/api/generate")
        self.assertEqual(kwargs["headers"], {"Authorization": f"Bearer {token}"})
        self.assertEqual(kwargs["json"]["model"], "llama3.2:3b")
        self.assertFalse(kwargs["json"]["stream"])
        self.assertEqual(kwargs["json"]["format"], "json")
        self.assertEqual(kwargs["json"]["options"]["num_predict"], 1000)
        self.assertNotIn(token, "\n".join(captured.output))

    def test_markdown_code_fenced_json_is_parsed(self):
        service = self._create_service()
        inner_json = json.dumps(
            {
                "summary": "Balanced analytical profile.",
                "topCareerRecommendations": [
                    {
                        "career": "Data Analyst",
                        "matchPercentage": 84,
                        "reason": "Strong math foundation.",
                        "requiredSkills": ["SQL", "Excel", "Python"],
                    }
                ],
                "recommendedSkillsToLearn": ["SQL", "Statistics"],
                "learningRoadmap": [
                    {
                        "step": 1,
                        "title": "Learn SQL",
                        "description": "Master queries and joins.",
                    }
                ],
                "finalAdvice": "Practice with public datasets.",
            }
        )
        fenced = f"```json\n{inner_json}\n```"
        cm_post, _ = make_mock_client(post_response=make_career_generate_response(fenced))

        with patch("app.services.ollama_service.httpx.Client", return_value=cm_post):
            result = service.generate_career_recommendation(make_sample_career_request())

        self.assertIsInstance(result, CareerRecommendationResponse)
        self.assertEqual(result.topCareerRecommendations[0].career, "Data Analyst")
        self.assertEqual(result.topCareerRecommendations[0].matchPercentage, 84)

    def test_numeric_values_returned_as_strings_are_coerced(self):
        service = self._create_service()
        payload = {
            "summary": "Solid technical aptitude.",
            "topCareerRecommendations": [
                {
                    "career": "AI Engineer",
                    "matchPercentage": "92%",
                    "reason": "Strong coding skills.",
                    "requiredSkills": ["Python", "ML"],
                },
                {
                    "career": "Systems Developer",
                    "matchPercentage": "115.4",
                    "reason": "Strong fundamentals.",
                    "requiredSkills": "C++",
                },
            ],
            "recommendedSkillsToLearn": ["Python", "Linear Algebra"],
            "learningRoadmap": [
                {
                    "step": "1",
                    "title": "Foundations",
                    "description": "Study core math.",
                },
                {
                    "step": "Step 2",
                    "title": "Applied ML",
                    "description": "Train baseline models.",
                },
            ],
            "finalAdvice": "Stay consistent.",
        }
        cm_post, _ = make_mock_client(post_response=make_career_generate_response(json.dumps(payload)))

        with patch("app.services.ollama_service.httpx.Client", return_value=cm_post):
            result = service.generate_career_recommendation(make_sample_career_request())

        self.assertEqual(result.topCareerRecommendations[0].matchPercentage, 92)
        self.assertEqual(result.topCareerRecommendations[1].matchPercentage, 100)
        self.assertEqual(result.topCareerRecommendations[1].requiredSkills, ["C++"])
        self.assertEqual(result.learningRoadmap[0].step, 1)
        self.assertEqual(result.learningRoadmap[1].step, 2)

    def test_missing_or_invalid_response_fields_raise_error(self):
        service = self._create_service()
        invalid_payloads = [
            "not valid json at all",
            json.dumps(["a", "list", "not", "object"]),
            json.dumps({}),
            json.dumps(
                {
                    "summary": "",
                    "topCareerRecommendations": [],
                    "learningRoadmap": [],
                    "finalAdvice": "Missing fields",
                }
            ),
            json.dumps(
                {
                    "summary": "Has summary",
                    "topCareerRecommendations": [
                        {
                            "career": "Engineer",
                            "matchPercentage": "not-a-number",
                            "reason": "Invalid percentage",
                            "requiredSkills": ["Python"],
                        }
                    ],
                    "learningRoadmap": [
                        {"step": 1, "title": "Start", "description": "Begin"}
                    ],
                    "finalAdvice": "Keep learning.",
                }
            ),
            json.dumps(
                {
                    "summary": "Has summary",
                    "topCareerRecommendations": [
                        {
                            "career": "Engineer",
                            "matchPercentage": 80,
                            "reason": "Valid career item",
                            "requiredSkills": ["Python"],
                        }
                    ],
                    "learningRoadmap": [],
                    "finalAdvice": "Keep learning.",
                }
            ),
            json.dumps(
                {
                    "summary": "Has summary",
                    "topCareerRecommendations": [
                        {
                            "career": "Engineer",
                            "matchPercentage": 80,
                            "reason": "Valid career item",
                            "requiredSkills": ["Python"],
                        }
                    ],
                    "learningRoadmap": [
                        {"step": 1, "title": "Start", "description": "Begin"}
                    ],
                }
            ),
        ]

        for raw in invalid_payloads:
            with self.subTest(raw=raw[:60]):
                cm_post, _ = make_mock_client(post_response=make_career_generate_response(raw))
                with patch("app.services.ollama_service.httpx.Client", return_value=cm_post):
                    with self.assertRaises(OllamaResponseError):
                        service.generate_career_recommendation(make_sample_career_request())

    def test_connection_failure_and_timeout_raise_service_error(self):
        service = self._create_service()
        for side_effect, expected_msg in [
            (httpx.ConnectError("Connection refused"), "unavailable"),
            (httpx.ReadTimeout("Timed out"), "timed out"),
        ]:
            with self.subTest(error=type(side_effect).__name__):
                cm_post, _ = make_mock_client(post_side_effect=side_effect)
                with patch("app.services.ollama_service.httpx.Client", return_value=cm_post):
                    with self.assertRaisesRegex(OllamaServiceError, expected_msg):
                        service.generate_career_recommendation(make_sample_career_request())

    def test_authentication_failure_does_not_leak_token(self):
        token = "super-secret-gateway-token-9876543210"
        service = self._create_service({"OLLAMA_API_KEY": token})

        for status_code in (401, 403):
            with self.subTest(status_code=status_code):
                req = httpx.Request("POST", "http://127.0.0.1:11435/api/generate")
                res = httpx.Response(status_code, request=req, json={"detail": "Unauthorized"})
                http_err = httpx.HTTPStatusError("Unauthorized", request=req, response=res)
                mock_response = MagicMock()
                mock_response.raise_for_status.side_effect = http_err
                cm_post, _ = make_mock_client(post_response=mock_response)

                with patch("app.services.ollama_service.httpx.Client", return_value=cm_post):
                    with self.assertLogs("ollama_service", level="ERROR") as captured:
                        with self.assertRaisesRegex(OllamaServiceError, "authentication failed") as exc_ctx:
                            service.generate_career_recommendation(make_sample_career_request())

                self.assertNotIn(token, str(exc_ctx.exception))
                self.assertNotIn(token, "\n".join(captured.output))

    def test_ai_service_delegates_without_gemini_env_and_route_returns_schema(self):
        expected = CareerRecommendationResponse(
            summary="Analytical thinker.",
            topCareerRecommendations=[
                {
                    "career": "Backend Developer",
                    "matchPercentage": 88,
                    "reason": "Strong CS interest.",
                    "requiredSkills": ["Python", "APIs"],
                }
            ],
            recommendedSkillsToLearn=["Python", "Databases"],
            learningRoadmap=[
                {"step": 1, "title": "Learn FastAPI", "description": "Build REST APIs."}
            ],
            finalAdvice="Focus on fundamentals.",
        )

        # Ensure neither GEMINI_API_KEY nor GEMINI_MODEL is needed
        with patch.dict(os.environ, {}, clear=True):
            with patch(
                "app.services.ai_service.ollama_service.generate_career_recommendation",
                return_value=expected,
            ) as mock_gen:
                ai_svc = AIService()
                result = ai_svc.process_career_assessment(make_sample_career_request())
        mock_gen.assert_called_once()
        self.assertEqual(result, expected)

        test_app = FastAPI()
        test_app.include_router(career_router)
        client = TestClient(test_app)
        req_body = make_sample_career_request().model_dump()
        internal_headers = {"X-Internal-API-Key": "test-internal-service-key"}

        with patch.dict(os.environ, {"AI_INTERNAL_API_KEY": "test-internal-service-key"}):
            with patch("app.routes.career.ai_service_instance.process_career_assessment", return_value=expected):
                ok_res = client.post("/api/ai/career-recommendation", json=req_body, headers=internal_headers)
            self.assertEqual(ok_res.status_code, 200)
            self.assertEqual(ok_res.json(), expected.model_dump())

            with patch(
                "app.routes.career.ai_service_instance.process_career_assessment",
                side_effect=OllamaServiceError("Ollama service is unavailable."),
            ):
                fail_res = client.post("/api/ai/career-recommendation", json=req_body, headers=internal_headers)
            self.assertEqual(fail_res.status_code, 503)
            self.assertEqual(fail_res.json()["detail"], "AI service is temporarily unavailable.")


if __name__ == "__main__":
    unittest.main()
