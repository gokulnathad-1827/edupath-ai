import logging
from fastapi import APIRouter, Depends, HTTPException

from app.schemas.dropout import (
    DropoutRiskRequest,
    DropoutRiskResponse
)
from app.schemas.dropout_explanation import (
    DropoutExplanationRequest,
    DropoutExplanationResponse
)
from app.security import verify_internal_api_key

from app.services.dropout_service import dropout_risk_service
from app.services.ollama_service import ollama_service

logger = logging.getLogger("dropout_route")

router = APIRouter(
    prefix="/api/ai",
    tags=["Dropout Risk"],
    dependencies=[Depends(verify_internal_api_key)],
)


@router.post(
    "/dropout-risk",
    response_model=DropoutRiskResponse
)
def predict_dropout_risk(
    request: DropoutRiskRequest
):
    try:
        result = dropout_risk_service.predict(
            request.model_dump()
        )
        return result
    except Exception as exc:
        logger.error("Dropout risk prediction failed: %s", type(exc).__name__)
        raise HTTPException(
            status_code=500,
            detail="Dropout risk prediction failed."
        )


@router.post(
    "/dropout-explanation",
    response_model=DropoutExplanationResponse
)
def generate_dropout_explanation(
    request: DropoutExplanationRequest
):
    """
    POST /api/ai/dropout-explanation
    Generates structured AI explanation and recommendations using local Ollama model (llama3.2:3b).
    """
    try:
        return ollama_service.explain_dropout_risk(request)
    except Exception as exc:
        logger.error("Dropout explanation generation failed: %s", type(exc).__name__)
        raise HTTPException(
            status_code=500,
            detail="Dropout explanation generation failed."
        )
