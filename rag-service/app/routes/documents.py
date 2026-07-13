from typing import Annotated

from fastapi import APIRouter, Depends

from app.security import InternalRequestContext, internal_context

router = APIRouter(prefix="/internal/v1", tags=["documents"])


@router.get("/documents")
def list_documents(
    _context: Annotated[InternalRequestContext, Depends(internal_context)],
) -> list[object]:
    return []
