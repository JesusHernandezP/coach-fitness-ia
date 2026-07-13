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


class DocumentResponse(BaseModel):
    model_config = ConfigDict(populate_by_name=True, serialize_by_alias=True)

    id: UUID
    file_name: str = Field(alias="fileName")
    status: Literal["PROCESSING", "READY", "FAILED"]
    page_count: int = Field(alias="pageCount", ge=0)
    ocr_page_count: int = Field(alias="ocrPageCount", ge=0)
    chunk_count: int = Field(alias="chunkCount", ge=0)
    created_at: datetime = Field(alias="createdAt")
