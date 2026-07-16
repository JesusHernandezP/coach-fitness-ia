from __future__ import annotations

from dataclasses import dataclass
from datetime import datetime
from typing import Literal
from uuid import UUID

from pydantic import BaseModel, ConfigDict, Field

from app.engines import RagEngine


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


@dataclass(frozen=True)
class GenerationResult:
    answer: str | None
    sources: list[tuple[str, SearchHit]]


class DocumentResponse(BaseModel):
    model_config = ConfigDict(populate_by_name=True, serialize_by_alias=True)

    id: UUID
    file_name: str = Field(alias="fileName")
    status: Literal["PROCESSING", "READY", "FAILED"]
    page_count: int = Field(alias="pageCount", ge=0)
    ocr_page_count: int = Field(alias="ocrPageCount", ge=0)
    chunk_count: int = Field(alias="chunkCount", ge=0)
    created_at: datetime = Field(alias="createdAt")
    metadata: dict[str, int | bool]


class HistoryMessage(BaseModel):
    model_config = ConfigDict(str_strip_whitespace=True, extra="forbid")

    role: Literal["user", "assistant"]
    content: str = Field(min_length=1, max_length=2000)


class AnswerRequest(BaseModel):
    model_config = ConfigDict(
        populate_by_name=True,
        str_strip_whitespace=True,
        extra="forbid",
    )

    question: str = Field(min_length=1, max_length=2000)
    user_context: str = Field("", alias="userContext", max_length=6000)
    history: list[HistoryMessage] = Field(default_factory=list, max_length=6)
    top_k: Literal[5] = Field(5, alias="topK")
    rag_engine: RagEngine = Field("custom", alias="ragEngine")


class CitationResponse(BaseModel):
    model_config = ConfigDict(populate_by_name=True, serialize_by_alias=True)

    document_id: UUID = Field(alias="documentId")
    file_name: str = Field(alias="fileName")
    page: int
    chunk_id: int = Field(alias="chunkId")
    source_id: str = Field(alias="sourceId")
    snippet: str
    score: float

    def __eq__(self, other: object) -> bool:
        if isinstance(other, dict):
            return self.model_dump(by_alias=True) == other
        return super().__eq__(other)

    @classmethod
    def from_hit(
        cls,
        source_id: str,
        hit: SearchHit,
        snippet_chars: int,
    ) -> CitationResponse:
        return cls(
            documentId=hit.document_id,
            fileName=hit.file_name,
            page=hit.page,
            chunkId=hit.chunk_id,
            sourceId=source_id,
            snippet=hit.content[:snippet_chars],
            score=hit.rrf_score,
        )


class AnswerResponse(BaseModel):
    model_config = ConfigDict(populate_by_name=True, serialize_by_alias=True)

    answer: str | None
    grounding_status: Literal["GROUNDED", "NO_EVIDENCE", "NO_DOCUMENTS"] = Field(
        alias="groundingStatus"
    )
    citations: list[CitationResponse]
    trace_id: UUID = Field(alias="traceId")
    latency_ms: int = Field(alias="latencyMs", ge=0)
    prompt_version: str = Field(alias="promptVersion")
    model: str | None
    rag_engine: RagEngine = Field("custom", alias="ragEngine")
    retrieval_mode: str | None = Field(None, alias="retrievalMode")
    retrieved_chunk_count: int = Field(0, alias="retrievedChunkCount", ge=0)

    @classmethod
    def abstention(
        cls,
        status: Literal["NO_EVIDENCE", "NO_DOCUMENTS"],
        trace_id: UUID,
        latency_ms: int,
        prompt_version: str,
        rag_engine: RagEngine = "custom",
        retrieval_mode: str | None = None,
        retrieved_chunk_count: int = 0,
    ) -> AnswerResponse:
        return cls(
            answer=None,
            groundingStatus=status,
            citations=[],
            traceId=trace_id,
            latencyMs=latency_ms,
            promptVersion=prompt_version,
            model=None,
            ragEngine=rag_engine,
            retrievalMode=retrieval_mode,
            retrievedChunkCount=retrieved_chunk_count,
        )

    @classmethod
    def grounded(
        cls,
        answer: str,
        citations: list[CitationResponse],
        trace_id: UUID,
        latency_ms: int,
        prompt_version: str,
        model: str,
        rag_engine: RagEngine = "custom",
        retrieval_mode: str | None = None,
        retrieved_chunk_count: int = 0,
    ) -> AnswerResponse:
        return cls(
            answer=answer,
            groundingStatus="GROUNDED",
            citations=citations,
            traceId=trace_id,
            latencyMs=latency_ms,
            promptVersion=prompt_version,
            model=model,
            ragEngine=rag_engine,
            retrievalMode=retrieval_mode,
            retrievedChunkCount=retrieved_chunk_count,
        )
