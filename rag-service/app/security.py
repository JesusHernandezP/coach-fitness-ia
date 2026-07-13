from __future__ import annotations

from dataclasses import dataclass
from hmac import compare_digest
from uuid import UUID

from fastapi import Header, Request

from app.errors import RagHttpError


@dataclass(frozen=True)
class InternalRequestContext:
    user_id: int
    request_id: UUID


def internal_context(
    request: Request,
    x_internal_token: str | None = Header(default=None, alias="X-Internal-Token"),
    x_user_id: str | None = Header(default=None, alias="X-User-Id"),
    x_request_id: str | None = Header(default=None, alias="X-Request-Id"),
) -> InternalRequestContext:
    expected_token = request.app.state.settings.internal_token.get_secret_value()
    if x_internal_token is None or not compare_digest(x_internal_token, expected_token):
        raise RagHttpError(401, "INVALID_INTERNAL_TOKEN", "Token interno inválido")
    try:
        user_id = int(x_user_id or "")
    except ValueError as error:
        raise RagHttpError(
            400, "INVALID_USER_HEADER", "X-User-Id debe ser un entero positivo"
        ) from error
    if user_id <= 0:
        raise RagHttpError(400, "INVALID_USER_HEADER", "X-User-Id debe ser positivo")
    try:
        request_id = UUID(x_request_id or "")
    except ValueError as error:
        raise RagHttpError(400, "INVALID_REQUEST_HEADER", "X-Request-Id debe ser UUID") from error
    return InternalRequestContext(user_id=user_id, request_id=request_id)
