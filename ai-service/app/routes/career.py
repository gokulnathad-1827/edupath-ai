import logging
from fastapi import APIRouter, HTTPException, status
from app.schemas.career import CareerAssessmentRequest, CareerRecommendationResponse
from app.services.ai_service import ai_service_instance
from app.services.ollama_service import OllamaServiceError

logger = logging.getLogger("career_route")
router = APIRouter(prefix="/api/ai", tags=["Career AI"])


@router.post("/career-recommendation", response_model=CareerRecommendationResponse)
def get_career_recommendation(request: CareerAssessmentRequest):
    """
    POST /api/ai/career-recommendation
    Analyzes student assessment input using local Ollama (llama3.2:3b) and returns structured guidance.
    """
    try:
        return ai_service_instance.process_career_assessment(request)
    except ValueError as val_err:
        # Invalid Ollama header/environment configuration (e.g., partial CF Access pair)
        raise HTTPException(
            status_code=status.HTTP_500_INTERNAL_SERVER_ERROR,
            detail=str(val_err)
        )
    except OllamaServiceError as ollama_err:
        # Ollama unavailable, auth failure, timeout, or malformed/incomplete output
        logger.warning("Career recommendation failed: %s", ollama_err)
        raise HTTPException(
            status_code=status.HTTP_503_SERVICE_UNAVAILABLE,
            detail=str(ollama_err)
        )
    except Exception as exc:
        # Log error type without exposing sensitive headers, tokens, or payloads
        logger.error("Unexpected error in career recommendation: %s", type(exc).__name__)
        raise HTTPException(
            status_code=status.HTTP_503_SERVICE_UNAVAILABLE,
            detail="AI service is temporarily unavailable"
        )
