"""API error envelope and FastAPI exception handlers."""

from __future__ import annotations

import logging
from typing import Any

from fastapi import FastAPI, HTTPException, Request
from fastapi.exceptions import RequestValidationError
from fastapi.responses import JSONResponse
from soco.exceptions import MusicServiceAuthException, SoCoException, SoCoUPnPException

from app.logging_config import redact_sensitive

logger = logging.getLogger(__name__)


class ApiError(Exception):
    """Structured application error rendered using the API error envelope."""

    def __init__(self, status_code: int, code: str, message: str) -> None:
        super().__init__(message)
        self.status_code = status_code
        self.code = code
        self.message = message


def error_response(status_code: int, code: str, message: str) -> JSONResponse:
    return JSONResponse(
        status_code=status_code,
        content={"error": {"code": code, "message": message}},
    )


def _http_code_to_error_code(status_code: int) -> str:
    return {
        400: "VALIDATION_ERROR",
        401: "UNAUTHORIZED",
        403: "UNAUTHORIZED",
        404: "NOT_FOUND",
        422: "VALIDATION_ERROR",
        429: "RATE_LIMITED",
        502: "UPNP_ERROR",
        503: "DEVICE_UNREACHABLE",
    }.get(status_code, "INTERNAL_ERROR")


def register_exception_handlers(app: FastAPI) -> None:
    """Register unified error handlers returning {"error": {"code", "message"}}."""

    @app.exception_handler(ApiError)
    async def _handle_api_error(_request: Request, exc: ApiError) -> JSONResponse:
        return error_response(exc.status_code, exc.code, exc.message)

    @app.exception_handler(HTTPException)
    async def _handle_http_error(_request: Request, exc: HTTPException) -> JSONResponse:
        code = _http_code_to_error_code(exc.status_code)
        detail: Any = exc.detail
        message = detail if isinstance(detail, str) else str(detail)
        return error_response(exc.status_code, code, message)

    @app.exception_handler(RequestValidationError)
    async def _handle_validation_error(
        _request: Request, exc: RequestValidationError
    ) -> JSONResponse:
        msgs = []
        for err in exc.errors():
            loc = ".".join(str(p) for p in err.get("loc", ()))
            msg = err.get("msg", "Invalid value")
            msgs.append(f"{loc}: {msg}" if loc else msg)
        summary = "; ".join(msgs) if msgs else "Ungültige Eingabedaten."
        return error_response(422, "VALIDATION_ERROR", summary)

    @app.exception_handler(MusicServiceAuthException)
    async def _handle_music_auth_error(
        _request: Request, _exc: MusicServiceAuthException
    ) -> JSONResponse:
        return error_response(
            401,
            "AMAZON_AUTH_REQUIRED",
            "Bitte melde dich bei Amazon Music an.",
        )

    @app.exception_handler(SoCoUPnPException)
    async def _handle_upnp_error(_request: Request, exc: SoCoUPnPException) -> JSONResponse:
        logger.warning("UPnP error: %s", redact_sensitive(str(exc)))
        return error_response(502, "UPNP_ERROR", redact_sensitive(str(exc)) or "UPnP-Fehler.")

    @app.exception_handler(SoCoException)
    async def _handle_soco_error(_request: Request, exc: SoCoException) -> JSONResponse:
        logger.warning("SoCo error: %s", redact_sensitive(str(exc)))
        return error_response(502, "UPNP_ERROR", redact_sensitive(str(exc)) or "Sonos-Fehler.")

    @app.exception_handler(Exception)
    async def _handle_unexpected(_request: Request, exc: Exception) -> JSONResponse:
        logger.exception("Unhandled error: %s", type(exc).__name__)
        return error_response(500, "INTERNAL_ERROR", "Interner Serverfehler.")
