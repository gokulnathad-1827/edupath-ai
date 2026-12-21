# EduPath AI Microservice (`ai-service`)

A lightweight **FastAPI** Python microservice for EduPath AI providing:

- **Local Ollama (`llama3.2:3b`)** career recommendations (via the secure local Ollama gateway)
- **Local Random Forest ML model** dropout risk prediction (`model/edupath_dropout_risk_random_forest.pkl`)
- **Local Ollama (`llama3.2:3b`)** dropout risk explanations and role-based recommendations

No external cloud LLM API (such as Gemini) is required.

---

## 📁 Directory Structure

```text
ai-service/
│
├── app/
│   ├── __init__.py
│   ├── main.py
│   ├── routes/
│   │   ├── __init__.py
│   │   ├── career.py
│   │   └── dropout.py
│   ├── schemas/
│   │   ├── __init__.py
│   │   ├── career.py
│   │   ├── dropout.py
│   │   └── dropout_explanation.py
│   └── services/
│       ├── __init__.py
│       ├── ai_service.py
│       ├── dropout_service.py
│       └── ollama_service.py
│
├── model/
│   └── edupath_dropout_risk_random_forest.pkl
├── tests/
│   └── test_ollama_service.py
├── Dockerfile
├── requirements.txt
├── .gitignore
└── README.md
```

---

## ⚙️ Environment Configuration (`.env`)

Configure in a local gitignored `ai-service/.env` file (or process environment):

- **Service Port**: `PORT=8084`
- **Service Host**: `HOST=0.0.0.0`
- **CORS Allowed Origins**: `CORS_ORIGINS=http://localhost:5173,http://127.0.0.1:5173`
- **Ollama Gateway URL**: `OLLAMA_BASE_URL=http://127.0.0.1:11435` *(defaults to `http://localhost:11434` if unset; set to `:11435` to route through the secure gateway)*
- **Ollama Model**: `OLLAMA_MODEL=llama3.2:3b`
- **Ollama Gateway Bearer Token**: `OLLAMA_API_KEY=<same value as OLLAMA_GATEWAY_TOKEN>` *(required when using `ollama-gateway`; minimum 32 chars)*
- **Optional Cloudflare Access (both required if used)**:
  - `CF_ACCESS_CLIENT_ID=<client-id>`
  - `CF_ACCESS_CLIENT_SECRET=<client-secret>`

---

## 🚀 How to Run in PowerShell

### 1. Navigate to `ai-service`
```powershell
cd ai-service
```

### 2. Install Dependencies
```powershell
pip install -r requirements.txt
```

### 3. Start the FastAPI Server
```powershell
uvicorn app.main:app --host 0.0.0.0 --port 8084 --reload
```

### 4. Run Unit Tests
```powershell
python -m unittest discover -s tests -v
```

---

## 🧪 API Endpoints & Sample Requests

### 1. Health Check
- **URL**: `GET http://localhost:8084/actuator/health`
- **Response**:
```json
{
  "status": "UP"
}
```

### 2. Career Recommendation (Local Ollama)
- **URL**: `POST http://localhost:8084/api/ai/career-recommendation`
- **Headers**: `Content-Type: application/json`
- **Returns**: `200 OK` matching `CareerRecommendationResponse`, or `503 Service Unavailable` if Ollama/gateway is unreachable, rejects auth, times out, or returns invalid/incomplete JSON.
- **Sample Request Body**:
```json
{
  "interests": [
    "Mathematics",
    "Computer Science",
    "Problem Solving"
  ],
  "computerSkills": "Advanced",
  "mathematicsSkills": "Good",
  "communicationSkills": "Good",
  "preferredWorkStyle": "Individual",
  "overallPercentage": 85,
  "careerGoal": "I want to become an AI Engineer",
  "extraCurricularActivities": "Hackathons and coding competitions"
}
```

### 3. Dropout Risk Prediction (Random Forest ML Model)
- **URL**: `POST http://localhost:8084/api/ai/dropout-risk`
- **Headers**: `Content-Type: application/json`
- **Returns**: `{"dropout_risk": "<Low|Medium|High>", "confidence": <float>}` from `model/edupath_dropout_risk_random_forest.pkl`.

### 4. Dropout Risk Explanation (Local Ollama)
- **URL**: `POST http://localhost:8084/api/ai/dropout-explanation`
- **Headers**: `Content-Type: application/json`
- **Returns**: Structured explanation and role-based recommendations while preserving the ML model's `dropout_risk` and `confidence`. Returns graceful fallback (`ollama_available: false`) if Ollama is unavailable.
