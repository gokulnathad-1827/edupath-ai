import os
import json
import math
import re
import logging
import httpx
from dotenv import load_dotenv

from app.schemas.career import (
    CareerAssessmentRequest,
    CareerRecommendationItem,
    CareerRecommendationResponse,
    LearningRoadmapStep,
)
from app.schemas.dropout_explanation import (
    DropoutExplanationRequest,
    DropoutExplanationResponse,
    RoleRecommendations,
)

load_dotenv()

logger = logging.getLogger("ollama_service")

DEFAULT_DROPOUT_NUM_PREDICT = 500
DEFAULT_CAREER_NUM_PREDICT = 1000

SYSTEM_INSTRUCTION = """You are EduPath AI, an academic support assistant for school students.

The dropout risk and confidence are produced by a Random Forest machine-learning model.

You MUST NOT change, reinterpret, or recalculate the predicted dropout risk or confidence.

Your responsibility is only to explain the prediction and provide practical academic support recommendations.

Use only the student information supplied to you.

Avoid making medical diagnoses.

Use supportive, professional and age-appropriate language."""

CAREER_SYSTEM_INSTRUCTION = """You are EduPath AI, an educational career guidance assistant.

Your task is to analyze a student's interests, academic performance, skills, work style, career goals and extracurricular activities.

Recommend suitable career paths based on the student's information.

Do not guarantee that a career is suitable.
Give educational guidance only.

Avoid making decisions based on sensitive personal characteristics.

Give practical reasoning for every recommendation.
Respond strictly with a valid JSON object matching the requested schema."""


class OllamaServiceError(RuntimeError):
    """Raised when Ollama cannot be reached, rejects auth, or fails to generate."""


class OllamaResponseError(OllamaServiceError):
    """Raised when Ollama returns malformed or incomplete structured JSON."""


class OllamaService:
    def __init__(self):
        self.base_url = os.getenv("OLLAMA_BASE_URL", "http://localhost:11434").rstrip("/")
        self.model_name = os.getenv("OLLAMA_MODEL", "llama3.2:3b")
        self.api_key = (os.getenv("OLLAMA_API_KEY") or "").strip()
        self.cf_access_client_id = (os.getenv("CF_ACCESS_CLIENT_ID") or "").strip()
        self.cf_access_client_secret = (os.getenv("CF_ACCESS_CLIENT_SECRET") or "").strip()

    def _build_headers(self) -> dict[str, str]:
        """Build optional bearer and Cloudflare Access headers."""
        headers: dict[str, str] = {}
        has_id = bool(self.cf_access_client_id)
        has_secret = bool(self.cf_access_client_secret)

        if has_id != has_secret:
            raise ValueError(
                "Incomplete Cloudflare Access configuration: both "
                "CF_ACCESS_CLIENT_ID and CF_ACCESS_CLIENT_SECRET must be set."
            )

        if has_id and has_secret:
            headers["CF-Access-Client-Id"] = self.cf_access_client_id
            headers["CF-Access-Client-Secret"] = self.cf_access_client_secret

        if self.api_key:
            headers["Authorization"] = f"Bearer {self.api_key}"

        return headers

    def _generate_json(
        self,
        system_instruction: str,
        user_prompt: str,
        headers: dict[str, str],
        num_predict: int,
        temperature: float,
    ) -> dict:
        """Send a JSON-formatted non-streaming generation request to Ollama."""
        payload = {
            "model": self.model_name,
            "system": system_instruction,
            "prompt": user_prompt,
            "format": "json",
            "stream": False,
            "options": {
                "num_predict": num_predict,
                "temperature": temperature,
            },
        }

        logger.info(f"Connecting to Ollama at {self.base_url} using model {self.model_name}")
        with httpx.Client(timeout=300.0) as client:
            res = client.post(f"{self.base_url}/api/generate", json=payload, headers=headers)
            res.raise_for_status()
            response_data = res.json()
            if not isinstance(response_data, dict):
                raise OllamaResponseError("Ollama returned a non-object response envelope.")
            raw_response = response_data.get("response", "")

        return self._parse_json_response(raw_response)

    def check_availability(self) -> bool:
        """Check if local Ollama server is running and accessible."""
        try:
            headers = self._build_headers()
        except ValueError as err:
            logger.error("Ollama Cloudflare Access configuration error: %s", type(err).__name__)
            return False

        try:
            with httpx.Client(timeout=3.0) as client:
                res = client.get(f"{self.base_url}/api/tags", headers=headers)
                return res.status_code == 200
        except Exception:
            return False

    def generate_career_recommendation(
        self,
        request: CareerAssessmentRequest,
    ) -> CareerRecommendationResponse:
        """
        Generates structured career guidance using local Ollama (llama3.2:3b).
        Raises OllamaServiceError / OllamaResponseError on failure instead of
        fabricating recommendations.
        """
        interests_text = ", ".join(request.interests) if request.interests else "Not specified"
        user_prompt = f"""Please analyze this student's profile and provide structured career guidance recommendations.

Student profile:
- Interests: {interests_text}
- Computer Skills: {request.computerSkills or 'Not specified'}
- Mathematics Skills: {request.mathematicsSkills or 'Not specified'}
- Communication Skills: {request.communicationSkills or 'Not specified'}
- Preferred Work Style: {request.preferredWorkStyle or 'Not specified'}
- Overall Academic Percentage: {request.overallPercentage if request.overallPercentage is not None else 'Not specified'}%
- Target Career Goal: {request.careerGoal or 'Not specified'}
- Extracurricular Activities: {request.extraCurricularActivities or 'Not specified'}

Respond strictly with a JSON object containing these exact keys:
{{
  "summary": "Short analysis of the student's profile",
  "topCareerRecommendations": [
    {{
      "career": "Name of recommended career path",
      "matchPercentage": 85,
      "reason": "Practical justification based on the student profile",
      "requiredSkills": ["Skill 1", "Skill 2"]
    }}
  ],
  "recommendedSkillsToLearn": ["Skill 1", "Skill 2", "Skill 3"],
  "learningRoadmap": [
    {{
      "step": 1,
      "title": "Step title",
      "description": "Actionable guidance for this step"
    }}
  ],
  "finalAdvice": "Encouraging final educational advice for the student"
}}"""

        # Build headers outside error translation so incomplete CF Access config raises ValueError
        headers = self._build_headers()

        try:
            parsed_data = self._generate_json(
                system_instruction=CAREER_SYSTEM_INSTRUCTION,
                user_prompt=user_prompt,
                headers=headers,
                num_predict=DEFAULT_CAREER_NUM_PREDICT,
                temperature=0.5,
            )
        except OllamaServiceError:
            raise
        except httpx.HTTPStatusError as err:
            status_code = err.response.status_code if err.response is not None else None
            if status_code in (401, 403):
                logger.error("Ollama gateway authentication failed (status=%s).", status_code)
                raise OllamaServiceError("Ollama authentication failed.") from err
            logger.error("Ollama HTTP error during career recommendation (status=%s).", status_code)
            raise OllamaServiceError("Ollama service returned an error response.") from err
        except httpx.TimeoutException as err:
            logger.warning("Ollama career recommendation request timed out.")
            raise OllamaServiceError("Ollama service timed out.") from err
        except httpx.RequestError as err:
            logger.warning("Ollama connection error during career recommendation: %s", type(err).__name__)
            raise OllamaServiceError("Ollama service is unavailable.") from err
        except ValueError as err:
            logger.error("Ollama returned invalid JSON envelope for career recommendation.")
            raise OllamaResponseError("Ollama returned an invalid response envelope.") from err

        return self._build_career_response(parsed_data)

    def _build_career_response(self, parsed_data: dict) -> CareerRecommendationResponse:
        """Strictly validate and normalize parsed Ollama JSON into CareerRecommendationResponse."""
        if not isinstance(parsed_data, dict) or not parsed_data:
            raise OllamaResponseError("Ollama returned malformed or empty career recommendation JSON.")

        summary = self._ensure_non_empty_str(parsed_data.get("summary"))
        final_advice = self._ensure_non_empty_str(parsed_data.get("finalAdvice"))
        raw_recs = parsed_data.get("topCareerRecommendations")
        raw_roadmap = parsed_data.get("learningRoadmap")
        skills_to_learn = self._ensure_string_list(parsed_data.get("recommendedSkillsToLearn"))

        if not summary:
            raise OllamaResponseError("Ollama response is missing required field 'summary'.")
        if not final_advice:
            raise OllamaResponseError("Ollama response is missing required field 'finalAdvice'.")
        if not isinstance(raw_recs, list) or not raw_recs:
            raise OllamaResponseError("Ollama response is missing required field 'topCareerRecommendations'.")
        if not isinstance(raw_roadmap, list) or not raw_roadmap:
            raise OllamaResponseError("Ollama response is missing required field 'learningRoadmap'.")

        career_items: list[CareerRecommendationItem] = []
        for item in raw_recs:
            if not isinstance(item, dict):
                continue
            career_name = self._ensure_non_empty_str(item.get("career"))
            reason = self._ensure_non_empty_str(item.get("reason"))
            match_pct = self._coerce_int(item.get("matchPercentage"), min_val=0, max_val=100)
            req_skills = self._ensure_string_list(item.get("requiredSkills"))

            if not career_name or not reason or match_pct is None:
                logger.warning("Skipping invalid career recommendation item from Ollama output.")
                continue

            career_items.append(
                CareerRecommendationItem(
                    career=career_name,
                    matchPercentage=match_pct,
                    reason=reason,
                    requiredSkills=req_skills,
                )
            )

        if not career_items:
            raise OllamaResponseError("Ollama returned no valid career recommendation items.")

        roadmap_items: list[LearningRoadmapStep] = []
        for idx, step_item in enumerate(raw_roadmap, start=1):
            if not isinstance(step_item, dict):
                continue
            title = self._ensure_non_empty_str(step_item.get("title"))
            description = self._ensure_non_empty_str(step_item.get("description"))
            step_num = self._coerce_int(step_item.get("step"), min_val=1)
            if step_num is None:
                step_num = idx

            if not title or not description:
                logger.warning("Skipping invalid learning roadmap step from Ollama output.")
                continue

            roadmap_items.append(
                LearningRoadmapStep(
                    step=step_num,
                    title=title,
                    description=description,
                )
            )

        if not roadmap_items:
            raise OllamaResponseError("Ollama returned no valid learning roadmap steps.")

        return CareerRecommendationResponse(
            summary=summary,
            topCareerRecommendations=career_items,
            recommendedSkillsToLearn=skills_to_learn,
            learningRoadmap=roadmap_items,
            finalAdvice=final_advice,
        )

    def explain_dropout_risk(self, request: DropoutExplanationRequest) -> DropoutExplanationResponse:
        """
        Generates explanation and recommendations using local Ollama model (llama3.2:3b).
        Preserves original Random Forest dropout_risk and confidence.
        Includes fallback when Ollama is unavailable.
        """
        student = request.student

        user_prompt = f"""Random Forest Prediction:
Risk: {request.dropout_risk}
Confidence: {request.confidence}%

Student information:
- Age: {student.age}, Gender: {student.gender}, Grade: {student.grade}
- Attendance: {student.attendance_percentage}%
- Academic Performance: Previous {student.previous_percentage}%, Current {student.current_percentage}% (Trend: {student.academic_trend})
- Subject Scores: Math {student.mathematics_score}, Science {student.science_score}, English {student.english_score}, Computer {student.computer_score}
- Engagement: Assignment Completion {student.assignment_completion_rate}%, Study Hours {student.study_hours_per_day} hrs/day
- Behavioral: Score {student.behavior_score}, Parental Support {student.parental_support}, Failures {student.previous_failures}

Provide a concise JSON response with these exact keys:
{{
  "explanation": "Concise 2-sentence explanation of why the model predicted {request.dropout_risk} dropout risk.",
  "key_factors": [
    "Key risk factor 1",
    "Key risk factor 2",
    "Key risk factor 3"
  ],
  "recommendations": {{
    "student": ["Action item for student 1", "Action item for student 2"],
    "teacher": ["Strategy for teacher 1", "Strategy for teacher 2"],
    "parent": ["Support advice for parent 1", "Support advice for parent 2"],
    "counselor": ["Intervention for counselor 1", "Intervention for counselor 2"]
  }}
}}"""

        headers = self._build_headers()

        try:
            parsed_data = self._generate_json(
                system_instruction=SYSTEM_INSTRUCTION,
                user_prompt=user_prompt,
                headers=headers,
                num_predict=DEFAULT_DROPOUT_NUM_PREDICT,
                temperature=0.3,
            )

            # Build RoleRecommendations object
            recs_raw = parsed_data.get("recommendations", {})
            if not isinstance(recs_raw, dict):
                recs_raw = {}

            role_recs = RoleRecommendations(
                student=self._ensure_string_list(recs_raw.get("student")),
                teacher=self._ensure_string_list(recs_raw.get("teacher")),
                parent=self._ensure_string_list(recs_raw.get("parent")),
                counselor=self._ensure_string_list(recs_raw.get("counselor")),
            )

            explanation_text = parsed_data.get(
                "explanation",
                f"The Random Forest model predicted a {request.dropout_risk} dropout risk with {request.confidence}% confidence based on student academic and behavioral metrics."
            )
            key_factors_list = self._ensure_string_list(parsed_data.get("key_factors"))

            return DropoutExplanationResponse(
                dropout_risk=request.dropout_risk,
                confidence=request.confidence,
                explanation=explanation_text,
                key_factors=key_factors_list,
                recommendations=role_recs,
                ai_provider="ollama",
                model=self.model_name,
                ollama_available=True,
            )

        except Exception as err:
            logger.warning("Ollama integration error (%s). Returning fallback response.", type(err).__name__)
            return self._build_fallback_response(request)

    def _parse_json_response(self, text: str) -> dict:
        """Helper to parse JSON object out of response string, cleaning code blocks if present."""
        if not isinstance(text, str) or not text.strip():
            return {}

        cleaned = text.strip()
        # Remove markdown fence if present
        if cleaned.startswith("```"):
            cleaned = re.sub(r"^```(?:json)?\s*", "", cleaned, flags=re.IGNORECASE)
            cleaned = re.sub(r"\s*```$", "", cleaned)
            cleaned = cleaned.strip()

        try:
            parsed = json.loads(cleaned)
            return parsed if isinstance(parsed, dict) else {}
        except json.JSONDecodeError:
            # Attempt to locate JSON block using regex if parsing directly failed
            match = re.search(r"\{.*\}", cleaned, re.DOTALL)
            if match:
                try:
                    parsed = json.loads(match.group(0))
                    return parsed if isinstance(parsed, dict) else {}
                except json.JSONDecodeError:
                    pass
            logger.error("Failed to parse JSON from Ollama output.")
            return {}

    def _ensure_non_empty_str(self, val) -> str | None:
        """Returns trimmed non-empty string if valid, else None."""
        if isinstance(val, str):
            stripped = val.strip()
            return stripped if stripped else None
        return None

    def _coerce_int(self, val, min_val: int | None = None, max_val: int | None = None) -> int | None:
        """Safely parse integer values (including numeric strings like '88%' or 'Step 2')."""
        if isinstance(val, bool) or val is None:
            return None

        parsed_num: float | None = None
        if isinstance(val, (int, float)):
            if not math.isfinite(val):
                return None
            parsed_num = float(val)
        elif isinstance(val, str):
            cleaned = val.strip()
            if not cleaned:
                return None
            match = re.fullmatch(r"(?:step\s*)?(-?\d+(?:\.\d+)?)\s*%?", cleaned, flags=re.IGNORECASE)
            if not match:
                return None
            parsed_num = float(match.group(1))
            if not math.isfinite(parsed_num):
                return None
        else:
            return None

        result = int(round(parsed_num))
        if min_val is not None:
            result = max(min_val, result)
        if max_val is not None:
            result = min(max_val, result)
        return result

    def _ensure_string_list(self, val) -> list[str]:
        """Ensures input value is converted to a list of strings."""
        if isinstance(val, list):
            return [str(item).strip() for item in val if item is not None and str(item).strip()]
        elif isinstance(val, str) and val.strip():
            return [val.strip()]
        return []

    def _build_fallback_response(self, request: DropoutExplanationRequest) -> DropoutExplanationResponse:
        """Returns required graceful fallback response when Ollama is unavailable."""
        return DropoutExplanationResponse(
            dropout_risk=request.dropout_risk,
            confidence=request.confidence,
            explanation="AI explanation service is temporarily unavailable.",
            key_factors=[],
            recommendations=RoleRecommendations(
                student=[],
                teacher=[],
                parent=[],
                counselor=[],
            ),
            ai_provider="ollama",
            model=self.model_name,
            ollama_available=False,
        )


ollama_service = OllamaService()
