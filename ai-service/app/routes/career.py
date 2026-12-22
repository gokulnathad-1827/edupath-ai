import logging
from fastapi import APIRouter, Depends, HTTPException, status
from app.schemas.career import CareerAssessmentRequest, CareerRecommendationResponse
from app.security import verify_internal_api_key
from app.services.ai_service import ai_service_instance
from app.services.ollama_service import OllamaServiceError

logger = logging.getLogger("career_route")
router = APIRouter(
    prefix="/api/ai",
    tags=["Career AI"],
    dependencies=[Depends(verify_internal_api_key)],
)


@router.post("/career-recommendation", response_model=CareerRecommendationResponse)
def get_career_recommendation(request: CareerAssessmentRequest):
    """
    POST /api/ai/career-recommendation
    Analyzes student assessment input using local Ollama (llama3.2:3b) and returns structured guidance.
    """
    try:
        return ai_service_instance.process_career_assessment(request)
    except ValueError as val_err:
        logger.error("Configuration error in career recommendation: %s", type(val_err).__name__)
        raise HTTPException(
            status_code=status.HTTP_500_INTERNAL_SERVER_ERROR,
            detail="AI service configuration error.",
        )
    except OllamaServiceError as ollama_err:
        logger.warning("Career recommendation failed: %s", type(ollama_err).__name__)
        raise HTTPException(
            status_code=status.HTTP_503_SERVICE_UNAVAILABLE,
            detail="AI service is temporarily unavailable.",
        )
    except Exception as exc:
        logger.error("Unexpected error in career recommendation: %s", type(exc).__name__)
        raise HTTPException(
            status_code=status.HTTP_503_SERVICE_UNAVAILABLE,
            detail="AI service is temporarily unavailable.",
        )
