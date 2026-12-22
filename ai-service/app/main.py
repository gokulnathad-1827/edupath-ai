import os
import uvicorn
from fastapi import FastAPI
from fastapi.middleware.cors import CORSMiddleware
from fastapi.responses import JSONResponse
from dotenv import load_dotenv

from app.routes.career import router as career_router
from app.routes.dropout import router as dropout_router

load_dotenv()

MAX_REQUEST_BODY_BYTES = 64 * 1024
ALLOWED_CORS_METHODS = ["GET", "POST", "OPTIONS"]
ALLOWED_CORS_HEADERS = ["Content-Type", "Authorization", "X-Internal-API-Key"]


class RequestSizeLimitMiddleware:
    """Pure ASGI middleware enforcing a maximum HTTP request body size."""

    def __init__(self, app, max_bytes: int = MAX_REQUEST_BODY_BYTES):
        self.app = app
        self.max_bytes = max_bytes

    async def __call__(self, scope, receive, send):
        if scope["type"] != "http":
            await self.app(scope, receive, send)
            return

        raw_headers = scope.get("headers", [])
        content_length_values = [
            value for name, value in raw_headers if name.lower() == b"content-length"
        ]
        has_transfer_encoding = any(
            name.lower() == b"transfer-encoding" for name, _ in raw_headers
        )

        if len(content_length_values) > 1:
            response = JSONResponse(
                status_code=400,
                content={"detail": "Duplicate Content-Length header."},
            )
            await response(scope, receive, send)
            return

        if len(content_length_values) == 1:
            raw_content_length = content_length_values[0]
            try:
                decoded = raw_content_length.decode("ascii")
            except UnicodeDecodeError:
                response = JSONResponse(
                    status_code=400,
                    content={"detail": "Invalid Content-Length header."},
                )
                await response(scope, receive, send)
                return

            if not decoded or not all("0" <= ch <= "9" for ch in decoded):
                response = JSONResponse(
                    status_code=400,
                    content={"detail": "Invalid Content-Length header."},
                )
                await response(scope, receive, send)
                return

            content_length = int(decoded)
            if content_length > self.max_bytes:
                response = JSONResponse(
                    status_code=413,
                    content={"detail": "Request body too large."},
                )
                await response(scope, receive, send)
                return

        if (
            scope.get("method") in ("GET", "HEAD", "OPTIONS")
            and not content_length_values
            and not has_transfer_encoding
        ):
            await self.app(scope, receive, send)
            return

        body_parts: list[bytes] = []
        total_bytes = 0
        while True:
            message = await receive()
            message_type = message.get("type")
            if message_type == "http.disconnect":
                return
            if message_type != "http.request":
                continue

            chunk = message.get("body", b"")
            total_bytes += len(chunk)
            if total_bytes > self.max_bytes:
                response = JSONResponse(
                    status_code=413,
                    content={"detail": "Request body too large."},
                )
                await response(scope, receive, send)
                return

            body_parts.append(chunk)
            if not message.get("more_body", False):
                break

        buffered_body = b"".join(body_parts)
        replayed = False

        async def replay_receive():
            nonlocal replayed
            if not replayed:
                replayed = True
                return {
                    "type": "http.request",
                    "body": buffered_body,
                    "more_body": False,
                }
            return await receive()

        await self.app(scope, replay_receive, send)


# Configure CORS for Frontend (http://localhost:5173)
def parse_cors_origins(raw_origins: str) -> list[str]:
    origins = [origin.strip() for origin in raw_origins.split(",") if origin.strip()]
    if any("*" in origin for origin in origins):
        raise ValueError(
            "Wildcard CORS origin '*' is not permitted when allow_credentials is enabled."
        )
    return origins


def is_reload_enabled() -> bool:
    return (os.getenv("UVICORN_RELOAD") or "").strip().lower() == "true"


def create_app() -> FastAPI:
    enable_docs = (os.getenv("ENABLE_API_DOCS") or "").strip().lower() == "true"

    application = FastAPI(
        title="EduPath AI Service",
        description="FastAPI Microservice for AI Career Guidance and Student Support",
        version="1.0.0",
        docs_url="/docs" if enable_docs else None,
        redoc_url="/redoc" if enable_docs else None,
        openapi_url="/openapi.json" if enable_docs else None,
    )

    cors_origins_str = os.getenv("CORS_ORIGINS", "http://localhost:5173,http://127.0.0.1:5173")
    origins = parse_cors_origins(cors_origins_str)

    application.add_middleware(RequestSizeLimitMiddleware, max_bytes=MAX_REQUEST_BODY_BYTES)
    application.add_middleware(
        CORSMiddleware,
        allow_origins=origins,
        allow_credentials=True,
        allow_methods=ALLOWED_CORS_METHODS,
        allow_headers=ALLOWED_CORS_HEADERS,
    )

    # Health endpoint matching Spring Boot Actuator convention
    @application.get("/actuator/health")
    def health_check():
        return {"status": "UP"}

    # Include AI routes
    application.include_router(career_router)
    application.include_router(dropout_router)

    return application


app = create_app()

if __name__ == "__main__":
    port = int(os.getenv("PORT", 8084))
    host = os.getenv("HOST", "0.0.0.0")
    uvicorn.run("app.main:app", host=host, port=port, reload=is_reload_enabled())
