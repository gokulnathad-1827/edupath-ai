from pydantic import BaseModel, Field


class DropoutRiskRequest(BaseModel):
    age: int = Field(..., ge=5, le=100)
    gender: str = Field(..., min_length=1, max_length=50)
    grade: int = Field(..., ge=1, le=20)

    attendance_percentage: float = Field(..., ge=0.0, le=100.0)
    previous_percentage: float = Field(..., ge=0.0, le=100.0)
    current_percentage: float = Field(..., ge=0.0, le=100.0)

    mathematics_score: float = Field(..., ge=0.0, le=100.0)
    science_score: float = Field(..., ge=0.0, le=100.0)
    english_score: float = Field(..., ge=0.0, le=100.0)
    computer_score: float = Field(..., ge=0.0, le=100.0)

    assignment_completion_rate: float = Field(..., ge=0.0, le=100.0)
    study_hours_per_day: float = Field(..., ge=0.0, le=24.0)

    behavior_score: float = Field(..., ge=0.0, le=100.0)
    parental_support: str = Field(..., min_length=1, max_length=50)
    previous_failures: int = Field(..., ge=0, le=50)
    academic_trend: str = Field(..., min_length=1, max_length=50)


class DropoutRiskResponse(BaseModel):
    dropout_risk: str
    confidence: float
