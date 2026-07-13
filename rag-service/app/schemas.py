from __future__ import annotations

from dataclasses import dataclass
from datetime import datetime
from typing import Literal
from uuid import UUID

from pydantic import BaseModel, ConfigDict, Field


@dataclass(frozen=True)
class PageText:
    page_number: int
    text: str
    used_ocr: bool


@dataclass(frozen=True)
class ChunkDraft:
    page_number: int
    chunk_index: int
    content: str


@dataclass(frozen=True)
class IngestResult:
    document: DocumentResponse
    created: bool


@dataclass(frozen=True)
class SearchHit:
    chunk_id: int
    document_id: UUID
    file_name: str
    page: int
    content: str
    vector_rank: int | None = None
    lexical_rank: int | None = None
    vector_similarity: float | None = None
    lexical_score: float | None = None
    rrf_score: float = 0.0


@dataclass(frozen=True)
class CandidateSet:
    document_count: int
    vector_hits: list[SearchHit]
    lexical_hits: list[SearchHit]


@dataclass(frozen=True)
class RetrievalResult:
    status: Literal["GROUNDED", "NO_EVIDENCE", "NO_DOCUMENTS"]
    hits: list[SearchHit]
    vector_similarity_max: float
    lexical_hit_count: int


class DocumentResponse(BaseModel):
    model_config = ConfigDict(populate_by_name=True, serialize_by_alias=True)

    id: UUID
    file_name: str = Field(alias="fileName")
    status: Literal["PROCESSING", "READY", "FAILED"]
    page_count: int = Field(alias="pageCount", ge=0)
    ocr_page_count: int = Field(alias="ocrPageCount", ge=0)
    chunk_count: int = Field(alias="chunkCount", ge=0)
    created_at: datetime = Field(alias="createdAt")
