from __future__ import annotations

from typing import Annotated

from fastapi import APIRouter, Depends, File, Request, Response, UploadFile

from app.errors import RagHttpError
from app.repository import RagRepository
from app.schemas import DocumentResponse
from app.security import InternalRequestContext, internal_context
from app.services import DocumentService

router = APIRouter(prefix="/internal/v1", tags=["documents"])


def get_repository(request: Request) -> RagRepository:
    repository = getattr(request.app.state, "repository", None)
    if repository is None:
        raise RagHttpError(503, "DATABASE_UNAVAILABLE", "Base de datos no disponible")
    return repository


def get_document_service(request: Request) -> DocumentService:
    service = getattr(request.app.state, "document_service", None)
    if service is None:
        raise RagHttpError(503, "SERVICE_UNAVAILABLE", "Servicio de documentos no disponible")
    return service


@router.post("/documents", response_model=DocumentResponse, status_code=201)
def upload_document(
    response: Response,
    file: Annotated[UploadFile, File()],
    context: Annotated[InternalRequestContext, Depends(internal_context)],
    service: Annotated[DocumentService, Depends(get_document_service)],
) -> DocumentResponse:
    result = service.ingest(context.user_id, file)
    response.status_code = 201 if result.created else 200
    return result.document


@router.get("/documents", response_model=list[DocumentResponse])
def list_documents(
    context: Annotated[InternalRequestContext, Depends(internal_context)],
    repository: Annotated[RagRepository, Depends(get_repository)],
) -> list[DocumentResponse]:
    return repository.list_documents(context.user_id, limit=100)
