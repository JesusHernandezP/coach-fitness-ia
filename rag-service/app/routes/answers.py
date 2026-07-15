from __future__ import annotations

from typing import Annotated

from fastapi import APIRouter, Depends, Request

from app.errors import RagHttpError
from app.schemas import AnswerRequest, AnswerResponse
from app.security import InternalRequestContext, internal_context
from app.services import AnswerService

router = APIRouter(prefix="/internal/v1", tags=["answers"])


def get_answer_service(request: Request) -> AnswerService:
    service = getattr(request.app.state, "answer_service", None)
    if service is None:
        raise RagHttpError(503, "SERVICE_UNAVAILABLE", "Servicio de respuestas no disponible")
    return service


@router.post("/answers", response_model=AnswerResponse)
def answer(
    request: AnswerRequest,
    context: Annotated[InternalRequestContext, Depends(internal_context)],
    service: Annotated[AnswerService, Depends(get_answer_service)],
) -> AnswerResponse:
    return service.answer(context.user_id, context.request_id, request)
