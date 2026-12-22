import hmac
import os

from fastapi import Header, HTTPException, status


def verify_internal_api_key(
    x_internal_api_key: str | None = Header(default=None, alias="X-Internal-API-Key"),
) -> None:
    """Validate the internal service API key using constant-time comparison."""
    configured_key = (os.getenv("AI_INTERNAL_API_KEY") or "").strip()
    if not configured_key:
        raise HTTPException(
            status_code=status.HTTP_503_SERVICE_UNAVAILABLE,
            detail="Service authentication is not configured.",
        )

    if not x_internal_api_key or not hmac.compare_digest(
        x_internal_api_key.encode("utf-8"),
        configured_key.encode("utf-8"),
    ):
        raise HTTPException(
            status_code=status.HTTP_401_UNAUTHORIZED,
            detail="Authentication required.",
        )
