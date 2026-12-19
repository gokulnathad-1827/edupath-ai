import hmac
import json
import logging
import os
import time
from contextlib import asynccontextmanager

import httpx
import uvicorn
from fastapi import FastAPI, Request
from fastapi.responses import JSONResponse

OLLAMA_UPSTREAM_URL = "http://127.0.0.1:11434"
GATEWAY_HOST = "127.0.0.1"
GATEWAY_PORT = 11435
MIN_TOKEN_LENGTH = 32
MAX_BODY_BYTES = 1_048_576  # 1 MiB
TAGS_TIMEOUT = httpx.Timeout(10.0, connect=3.0)
GENERATE_TIMEOUT = httpx.Timeout(300.0, connect=5.0)
ALLOWED_ROUTES = {("GET", "/api/tags"), ("POST", "/api/generate")}

logger = logging.getLogger("ollama_gateway")
if not logger.handlers:
    logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s %(name)s: %(message)s")


def validate_gateway_token(raw_token: str | None) -> str:
    """Validate that OLLAMA_GATEWAY_TOKEN is present and meets minimum length."""
    token = (raw_token or "").strip()
    if len(token) < MIN_TOKEN_LENGTH:
        raise RuntimeError(
            f"OLLAMA_GATEWAY_TOKEN must be set and at least {MIN_TOKEN_LENGTH} characters long."
        )
    return token


def _extract_bearer_token(auth_header: str | None) -> str | None:
    """Strictly parse an Authorization: Bearer <token> header."""
    if not auth_header:
        return None
    parts = auth_header.split(" ")
    if len(parts) != 2 or parts[0].lower() != "bearer":
        return None
    token = parts[1]
    if not token or any(ch.isspace() for ch in token):
        return None
    return token


def _is_authorized(auth_header: str | None, expected_token: str) -> bool:
    """Constant-time bearer token check."""
    provided = _extract_bearer_token(auth_header)
    if provided is None:
        return False
    return hmac.compare_digest(provided.encode("utf-8"), expected_token.encode("utf-8"))


async def _read_bounded_body(request: Request, max_bytes: int) -> bytes | None:
    """Read request body up to max_bytes; return None if exceeded."""
    content_length = request.headers.get("content-length")
    if content_length is not None:
        try:
            if int(content_length) > max_bytes:
                return None
        except ValueError:
            return None

    chunks: list[bytes] = []
    total = 0
    async for chunk in request.stream():
        total += len(chunk)
        if total > max_bytes:
            return None
        chunks.append(chunk)
    return b"".join(chunks)


def _forward_upstream_response(upstream_res: httpx.Response) -> JSONResponse:
    """Return upstream JSON response safely without leaking internal headers."""
    try:
        data = upstream_res.json()
    except ValueError:
        logger.warning("Upstream returned non-JSON response (status=%s)", upstream_res.status_code)
        return JSONResponse(status_code=502, content={"detail": "Invalid upstream response"})
    return JSONResponse(status_code=upstream_res.status_code, content=data)


def create_app(
    token: str | None = None,
    max_body_bytes: int = MAX_BODY_BYTES,
) -> FastAPI:
    """Create the authenticated loopback-only Ollama gateway FastAPI application."""

    @asynccontextmanager
    async def lifespan(app: FastAPI):
        configured = token if token is not None else os.getenv("OLLAMA_GATEWAY_TOKEN")
        app.state.gateway_token = validate_gateway_token(configured)
        logger.info("Ollama gateway initialized on %s:%s", GATEWAY_HOST, GATEWAY_PORT)
        yield

    gateway_app = FastAPI(
        title="Ollama Local Auth Gateway",
        docs_url=None,
        redoc_url=None,
        openapi_url=None,
        lifespan=lifespan,
    )
    gateway_app.state.gateway_token = None
    gateway_app.state.max_body_bytes = max_body_bytes

    @gateway_app.middleware("http")
    async def auth_and_allowlist_middleware(request: Request, call_next):
        start = time.monotonic()
        method = request.method.upper()
        path = request.url.path

        expected_token = gateway_app.state.gateway_token
        if not expected_token:
            expected_token = validate_gateway_token(
                token if token is not None else os.getenv("OLLAMA_GATEWAY_TOKEN")
            )
            gateway_app.state.gateway_token = expected_token

        if not _is_authorized(request.headers.get("authorization"), expected_token):
            response = JSONResponse(
                status_code=401,
                content={"detail": "Unauthorized"},
                headers={"WWW-Authenticate": "Bearer"},
            )
        elif (method, path) not in ALLOWED_ROUTES:
            response = JSONResponse(
                status_code=403,
                content={"detail": "Endpoint not allowed"},
            )
        else:
            response = await call_next(request)

        elapsed_ms = (time.monotonic() - start) * 1000.0
        logger.info("%s %s -> %s (%.1fms)", method, path, response.status_code, elapsed_ms)
        return response

    @gateway_app.get("/api/tags")
    async def proxy_tags():
        try:
            async with httpx.AsyncClient(timeout=TAGS_TIMEOUT) as client:
                upstream_res = await client.get(f"{OLLAMA_UPSTREAM_URL}/api/tags")
            return _forward_upstream_response(upstream_res)
        except httpx.TimeoutException:
            return JSONResponse(status_code=504, content={"detail": "Ollama upstream timed out"})
        except httpx.RequestError:
            return JSONResponse(status_code=502, content={"detail": "Ollama upstream is unavailable"})
        except Exception:
            logger.error("Unexpected error while proxying GET /api/tags")
            return JSONResponse(status_code=500, content={"detail": "Gateway internal error"})

    @gateway_app.post("/api/generate")
    async def proxy_generate(request: Request):
        content_type = (request.headers.get("content-type") or "").lower()
        if not content_type.startswith("application/json"):
            return JSONResponse(
                status_code=415,
                content={"detail": "Content-Type must be application/json"},
            )

        raw_body = await _read_bounded_body(request, gateway_app.state.max_body_bytes)
        if raw_body is None:
            return JSONResponse(
                status_code=413,
                content={"detail": "Request body too large"},
            )

        try:
            payload = json.loads(raw_body)
        except ValueError:
            return JSONResponse(
                status_code=400,
                content={"detail": "Invalid JSON payload"},
            )

        if not isinstance(payload, dict):
            return JSONResponse(
                status_code=400,
                content={"detail": "JSON payload must be an object"},
            )

        try:
            async with httpx.AsyncClient(timeout=GENERATE_TIMEOUT) as client:
                upstream_res = await client.post(
                    f"{OLLAMA_UPSTREAM_URL}/api/generate",
                    json=payload,
                    headers={"Content-Type": "application/json"},
                )
            return _forward_upstream_response(upstream_res)
        except httpx.TimeoutException:
            return JSONResponse(status_code=504, content={"detail": "Ollama upstream timed out"})
        except httpx.RequestError:
            return JSONResponse(status_code=502, content={"detail": "Ollama upstream is unavailable"})
        except Exception:
            logger.error("Unexpected error while proxying POST /api/generate")
            return JSONResponse(status_code=500, content={"detail": "Gateway internal error"})

    return gateway_app


app = create_app()


if __name__ == "__main__":
    validate_gateway_token(os.getenv("OLLAMA_GATEWAY_TOKEN"))
    uvicorn.run(
        app,
        host=GATEWAY_HOST,
        port=GATEWAY_PORT,
        access_log=False,
    )
