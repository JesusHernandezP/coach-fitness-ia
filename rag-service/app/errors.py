from __future__ import annotations

from datetime import UTC, datetime
from http import HTTPStatus
from uuid import UUID, uuid4

from fastapi import Request
from fastapi.exceptions import RequestValidationError
from fastapi.responses import JSONResponse


class RagHttpError(Exception):
    def __init__(self, status: int, code: str, message: str) -> None:
        super().__init__(message)
        self.status = status
        self.code = code
        self.message = message


def request_trace_id(request: Request) -> UUID:
    raw_value = request.headers.get("X-Request-Id")
    if raw_value:
        try:
            return UUID(raw_value)
        except ValueError:
            pass
    return uuid4()


async def rag_http_error_handler(request: Request, error: RagHttpError) -> JSONResponse:
    try:
        reason = HTTPStatus(error.status).phrase
    except ValueError:
        reason = "Error"
    return JSONResponse(
        status_code=error.status,
        content={
            "timestamp": datetime.now(UTC).isoformat(),
            "status": error.status,
            "error": reason,
            "code": error.code,
            "message": error.message,
            "path": request.url.path,
            "traceId": str(request_trace_id(request)),
        },
    )


async def request_validation_error_handler(
    request: Request, error: RequestValidationError
) -> JSONResponse:
    return JSONResponse(
        status_code=422,
        content={
            "timestamp": datetime.now(UTC).isoformat(),
            "status": 422,
            "error": "Unprocessable Entity",
            "code": "REQUEST_VALIDATION_ERROR",
            "message": "Invalid request payload",
            "path": request.url.path,
            "traceId": str(request_trace_id(request)),
            "details": error.errors(),
        },
    )
