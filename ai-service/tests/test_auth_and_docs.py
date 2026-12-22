import os
import unittest
from unittest.mock import patch

from fastapi.testclient import TestClient

from app.main import app, create_app
from app.schemas.career import CareerRecommendationResponse
from app.schemas.dropout_explanation import DropoutExplanationResponse, RoleRecommendations

TEST_INTERNAL_KEY = "test-only-internal-api-key-value-abc123"


def career_payload() -> dict:
    return {
        "interests": ["Computer Science"],
        "computerSkills": "Good",
        "mathematicsSkills": "Good",
        "communicationSkills": "Good",
        "preferredWorkStyle": "Team",
        "overallPercentage": 85.0,
        "careerGoal": "Software Engineer",
        "extraCurricularActivities": "Robotics",
    }


def dropout_payload() -> dict:
    return {
        "age": 15,
        "gender": "Female",
        "grade": 10,
        "attendance_percentage": 92.0,
        "previous_percentage": 84.0,
        "current_percentage": 88.0,
        "mathematics_score": 86.0,
        "science_score": 85.0,
        "english_score": 82.0,
        "computer_score": 91.0,
        "assignment_completion_rate": 90.0,
        "study_hours_per_day": 3.0,
        "behavior_score": 8.5,
        "parental_support": "High",
        "previous_failures": 0,
        "academic_trend": "Improving",
    }


def dropout_explanation_payload() -> dict:
    return {
        "dropout_risk": "Low",
        "confidence": 87.5,
        "student": dropout_payload(),
    }


def mock_career_response() -> CareerRecommendationResponse:
    return CareerRecommendationResponse(
        summary="Strong technical background.",
        topCareerRecommendations=[
            {
                "career": "Software Engineer",
                "matchPercentage": 90,
                "reason": "Strong CS interest.",
                "requiredSkills": ["Python", "SQL"],
            }
        ],
        recommendedSkillsToLearn=["Python", "APIs"],
        learningRoadmap=[
            {"step": 1, "title": "Foundations", "description": "Practice coding."}
        ],
        finalAdvice="Keep learning.",
    )


def mock_explanation_response() -> DropoutExplanationResponse:
    return DropoutExplanationResponse(
        dropout_risk="Low",
        confidence=87.5,
        explanation="Consistent attendance and marks.",
        key_factors=["Good attendance"],
        recommendations=RoleRecommendations(
            student=["Keep up the pace."],
            teacher=["Encourage projects."],
            parent=["Maintain routines."],
            counselor=["Periodic check-ins."],
        ),
        ai_provider="ollama",
        model="llama3.2:3b",
        ollama_available=True,
    )


class TestAiServiceAuthAndDocs(unittest.TestCase):
    def setUp(self):
        self.client = TestClient(app)
        self.endpoints = [
            ("/api/ai/career-recommendation", career_payload()),
            ("/api/ai/dropout-risk", dropout_payload()),
            ("/api/ai/dropout-explanation", dropout_explanation_payload()),
        ]

    def test_health_endpoint_remains_public_even_when_key_unset(self):
        with patch.dict(os.environ, {}, clear=True):
            res = self.client.get("/actuator/health")
        self.assertEqual(res.status_code, 200)
        self.assertEqual(res.json(), {"status": "UP"})

    def test_docs_endpoints_disabled_by_default_on_real_app(self):
        for path in ("/docs", "/redoc", "/openapi.json"):
            with self.subTest(path=path):
                res = self.client.get(path)
                self.assertEqual(res.status_code, 404)

    def test_docs_endpoints_enabled_only_when_explicitly_configured(self):
        with patch.dict(os.environ, {"ENABLE_API_DOCS": "true"}):
            docs_app = create_app()
        docs_client = TestClient(docs_app)

        for path in ("/docs", "/redoc", "/openapi.json"):
            with self.subTest(path=path):
                res = docs_client.get(path)
                self.assertEqual(res.status_code, 200)

    def test_missing_api_key_returns_401_on_all_protected_endpoints(self):
        with patch.dict(os.environ, {"AI_INTERNAL_API_KEY": TEST_INTERNAL_KEY}):
            for path, payload in self.endpoints:
                with self.subTest(path=path):
                    res = self.client.post(path, json=payload)
                    self.assertEqual(res.status_code, 401)
                    self.assertEqual(res.json(), {"detail": "Authentication required."})
                    self.assertNotIn(TEST_INTERNAL_KEY, res.text)

    def test_incorrect_api_key_returns_401_without_leaking_keys(self):
        wrong_key = "wrong-supplied-internal-key-xyz"
        with patch.dict(os.environ, {"AI_INTERNAL_API_KEY": TEST_INTERNAL_KEY}):
            for path, payload in self.endpoints:
                with self.subTest(path=path):
                    res = self.client.post(
                        path,
                        json=payload,
                        headers={"X-Internal-API-Key": wrong_key},
                    )
                    self.assertEqual(res.status_code, 401)
                    self.assertEqual(res.json(), {"detail": "Authentication required."})
                    self.assertNotIn(TEST_INTERNAL_KEY, res.text)
                    self.assertNotIn(wrong_key, res.text)

    def test_missing_or_blank_server_key_fails_closed_with_503(self):
        for server_env in ({}, {"AI_INTERNAL_API_KEY": "   "}):
            with patch.dict(os.environ, server_env, clear=True):
                for path, payload in self.endpoints:
                    with self.subTest(env=server_env, path=path):
                        res = self.client.post(
                            path,
                            json=payload,
                            headers={"X-Internal-API-Key": TEST_INTERNAL_KEY},
                        )
                        self.assertEqual(res.status_code, 503)
                        self.assertEqual(
                            res.json(),
                            {"detail": "Service authentication is not configured."},
                        )

    def test_valid_api_key_reaches_all_route_handlers(self):
        headers = {"X-Internal-API-Key": TEST_INTERNAL_KEY}
        with patch.dict(os.environ, {"AI_INTERNAL_API_KEY": TEST_INTERNAL_KEY}):
            with patch(
                "app.routes.career.ai_service_instance.process_career_assessment",
                return_value=mock_career_response(),
            ):
                career_res = self.client.post(
                    "/api/ai/career-recommendation",
                    json=career_payload(),
                    headers=headers,
                )
            self.assertEqual(career_res.status_code, 200)
            self.assertEqual(career_res.json()["summary"], "Strong technical background.")

            with patch(
                "app.routes.dropout.dropout_risk_service.predict",
                return_value={"dropout_risk": "Low", "confidence": 87.5},
            ):
                risk_res = self.client.post(
                    "/api/ai/dropout-risk",
                    json=dropout_payload(),
                    headers=headers,
                )
            self.assertEqual(risk_res.status_code, 200)
            self.assertEqual(risk_res.json(), {"dropout_risk": "Low", "confidence": 87.5})

            with patch(
                "app.routes.dropout.ollama_service.explain_dropout_risk",
                return_value=mock_explanation_response(),
            ):
                exp_res = self.client.post(
                    "/api/ai/dropout-explanation",
                    json=dropout_explanation_payload(),
                    headers=headers,
                )
            self.assertEqual(exp_res.status_code, 200)
            self.assertEqual(exp_res.json()["ai_provider"], "ollama")


if __name__ == "__main__":
    unittest.main()
