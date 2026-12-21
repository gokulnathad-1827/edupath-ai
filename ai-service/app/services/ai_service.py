from app.schemas.career import CareerAssessmentRequest, CareerRecommendationResponse
from app.services.ollama_service import ollama_service


class AIService:
    """Facade delegating generative AI career guidance to the local Ollama service."""

    def process_career_assessment(self, request: CareerAssessmentRequest) -> CareerRecommendationResponse:
        """
        Generates structured career recommendations via local Ollama (llama3.2:3b)
        using the configured Ollama gateway and bearer token authentication.
        """
        return ollama_service.generate_career_recommendation(request)


ai_service_instance = AIService()
