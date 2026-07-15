from __future__ import annotations

from typing import Annotated, Literal
from uuid import UUID

from fastapi import APIRouter, Depends, Request
from pydantic import BaseModel, ConfigDict, Field

from app.errors import RagHttpError
from app.retrieval import RetrievalService
from app.schemas import RetrievalResult
from app.security import InternalRequestContext, internal_context

router = APIRouter(prefix="/internal/v1", tags=["search"])


class SearchHitResponse(BaseModel):
    model_config = ConfigDict(populate_by_name=True, serialize_by_alias=True)

    document_id: UUID = Field(alias="documentId")
    file_name: str = Field(alias="fileName")
    page: int
    chunk_id: int = Field(alias="chunkId")
    snippet: str
    vector_rank: int | None = Field(alias="vectorRank")
    lexical_rank: int | None = Field(alias="lexicalRank")
    vector_similarity: float | None = Field(alias="vectorSimilarity")
    lexical_score: float | None = Field(alias="lexicalScore")
    rrf_score: float = Field(alias="rrfScore")


class SearchResponse(BaseModel):
    status: Literal["GROUNDED", "NO_EVIDENCE", "NO_DOCUMENTS"]
    hits: list[SearchHitResponse]

    @classmethod
    def from_result(cls, result: RetrievalResult, snippet_chars: int) -> SearchResponse:
        return cls(
            status=result.status,
            hits=[
                SearchHitResponse(
                    documentId=hit.document_id,
                    fileName=hit.file_name,
                    page=hit.page,
                    chunkId=hit.chunk_id,
                    snippet=hit.content[:snippet_chars],
                    vectorRank=hit.vector_rank,
                    lexicalRank=hit.lexical_rank,
                    vectorSimilarity=hit.vector_similarity,
                    lexicalScore=hit.lexical_score,
                    rrfScore=hit.rrf_score,
                )
                for hit in result.hits
            ],
        )


class SearchRequest(BaseModel):
    model_config = ConfigDict(
        populate_by_name=True,
        str_strip_whitespace=True,
        extra="forbid",
    )

    query: str = Field(min_length=1, max_length=2000)
    top_k: int = Field(5, alias="topK", ge=1, le=10)


def get_retrieval_service(request: Request) -> RetrievalService:
    retrieval = getattr(request.app.state, "retrieval_service", None)
    if retrieval is None:
        raise RagHttpError(503, "SERVICE_UNAVAILABLE", "Servicio de búsqueda no disponible")
    return retrieval


@router.post("/search", response_model=SearchResponse)
def search(
    request: SearchRequest,
    context: Annotated[InternalRequestContext, Depends(internal_context)],
    retrieval: Annotated[RetrievalService, Depends(get_retrieval_service)],
) -> SearchResponse:
    result = retrieval.retrieve(context.user_id, request.query, request.top_k)
    return SearchResponse.from_result(
        result,
        snippet_chars=retrieval.settings.citation_snippet_chars,
    )
