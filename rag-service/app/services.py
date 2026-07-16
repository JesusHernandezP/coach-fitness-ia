from __future__ import annotations

import hashlib
import time
from pathlib import Path
from tempfile import TemporaryDirectory
from typing import Protocol
from uuid import UUID

from fastapi import UploadFile

from app.chunking import chunk_pages
from app.config import Settings
from app.engines import resolve_rag_engine
from app.errors import RagHttpError
from app.observability import log_operation
from app.pdf_ingest import extract_pages
from app.repository import RagRepository
from app.schemas import (
    AnswerRequest,
    AnswerResponse,
    CitationResponse,
    GenerationResult,
    IngestResult,
    RetrievalResult,
    SearchHit,
)


class PassageEmbedder(Protocol):
    def encode_passages(self, texts: list[str]) -> list[list[float]]: ...


class AnswerRetriever(Protocol):
    def retrieve(self, user_id: int, query: str, top_k: int = 5) -> RetrievalResult: ...


class AnswerGenerator(Protocol):
    def generate(
        self,
        question: str,
        hits: list[SearchHit],
        user_context: str = "",
        history=None,
    ) -> GenerationResult: ...


def copy_bounded(upload: UploadFile, destination: Path, max_bytes: int) -> str:
    digest = hashlib.sha256()
    total = 0
    with destination.open("wb") as target:
        while block := upload.file.read(64 * 1024):
            total += len(block)
            if total > max_bytes:
                raise RagHttpError(413, "FILE_TOO_LARGE", "El PDF supera 15 MB")
            digest.update(block)
            target.write(block)
    return digest.hexdigest()


class DocumentService:
    def __init__(
        self,
        settings: Settings,
        repository: RagRepository,
        embeddings: PassageEmbedder,
    ) -> None:
        self.settings = settings
        self.repository = repository
        self.embeddings = embeddings

    def ingest(self, user_id: int, upload: UploadFile) -> IngestResult:
        started = time.monotonic_ns()
        try:
            result = self._ingest(user_id, upload)
        except RagHttpError as error:
            log_operation(
                operation="ingest",
                status="ERROR",
                duration_ms=elapsed_ms(started),
                error_code=error.code,
            )
            raise
        except Exception:
            log_operation(
                operation="ingest",
                status="ERROR",
                duration_ms=elapsed_ms(started),
                error_code="INTERNAL_ERROR",
            )
            raise
        log_operation(
            operation="ingest",
            status="CREATED" if result.created else "DUPLICATE",
            duration_ms=elapsed_ms(started),
            page_count=result.document.page_count,
            ocr_page_count=result.document.ocr_page_count,
            chunk_count=result.document.chunk_count,
        )
        return result

    def _ingest(self, user_id: int, upload: UploadFile) -> IngestResult:
        file_name = _safe_pdf_name(upload)
        with TemporaryDirectory(prefix="fitnesscoach-rag-") as directory:
            path = Path(directory) / "upload.pdf"
            sha256 = copy_bounded(upload, path, self.settings.max_file_bytes)
            if _file_signature(path) != b"%PDF-":
                raise RagHttpError(400, "INVALID_PDF", "Firma PDF inválida")

            duplicate = self.repository.find_duplicate(user_id, sha256)
            if duplicate is not None:
                return IngestResult(duplicate, created=False)

            pages = extract_pages(path, self.settings.max_pages)
            chunks = chunk_pages(
                pages,
                max_chars=self.settings.chunk_max_chars,
                overlap_chars=self.settings.chunk_overlap_chars,
            )
            if not chunks:
                raise RagHttpError(422, "NO_EXTRACTABLE_TEXT", "No se pudo extraer texto")
            embeddings = self.embeddings.encode_passages([chunk.content for chunk in chunks])
            document = self.repository.save_document(
                user_id,
                file_name,
                sha256,
                pages,
                chunks,
                embeddings,
            )
            return IngestResult(document, created=True)


def _safe_pdf_name(upload: UploadFile) -> str:
    raw_name = (upload.filename or "").replace("\\", "/")
    file_name = Path(raw_name).name.strip()
    if (
        upload.content_type != "application/pdf"
        or not file_name.lower().endswith(".pdf")
        or len(file_name) > 255
    ):
        raise RagHttpError(400, "INVALID_PDF", "El archivo debe ser PDF")
    return file_name


def _file_signature(path: Path) -> bytes:
    with path.open("rb") as source:
        return source.read(5)


def elapsed_ms(started_ns: int) -> int:
    return (time.monotonic_ns() - started_ns) // 1_000_000


class AnswerService:
    prompt_version = "rag-answer-v1"

    def __init__(
        self,
        settings: Settings,
        retrieval: AnswerRetriever,
        generator: AnswerGenerator,
        framework_service=None,
    ) -> None:
        self.settings = settings
        self.retrieval = retrieval
        self.generator = generator
        self.framework_service = framework_service

    def answer(
        self,
        user_id: int,
        request_id: UUID,
        request: AnswerRequest,
    ) -> AnswerResponse:
        started = time.monotonic_ns()
        try:
            response = self._answer(user_id, request_id, request, started)
        except RagHttpError as error:
            log_operation(
                operation="answer",
                status="ERROR",
                duration_ms=elapsed_ms(started),
                trace_id=str(request_id),
                prompt_version=self.prompt_version,
                error_code=error.code,
            )
            raise
        except Exception:
            log_operation(
                operation="answer",
                status="ERROR",
                duration_ms=elapsed_ms(started),
                trace_id=str(request_id),
                prompt_version=self.prompt_version,
                error_code="INTERNAL_ERROR",
            )
            raise
        log_operation(
            operation="answer",
            status=response.grounding_status,
            duration_ms=elapsed_ms(started),
            trace_id=str(request_id),
            model=response.model,
            prompt_version=self.prompt_version,
        )
        return response

    def _answer(
        self,
        user_id: int,
        request_id: UUID,
        request: AnswerRequest,
        started: int,
    ) -> AnswerResponse:
        if resolve_rag_engine(request.rag_engine) == "framework":
            if not self.settings.framework_enabled or self.framework_service is None:
                raise RagHttpError(
                    503,
                    "FRAMEWORK_ENGINE_UNAVAILABLE",
                    "Motor framework no disponible",
                )
            return self.framework_service.answer(user_id, request_id, request)
        retrieval = self.retrieval.retrieve(user_id, request.question, request.top_k)
        if retrieval.status != "GROUNDED":
            status = "NO_DOCUMENTS" if retrieval.status == "NO_DOCUMENTS" else "NO_EVIDENCE"
            return AnswerResponse.abstention(
                status,
                request_id,
                elapsed_ms(started),
                self.prompt_version,
                retrieval_mode="hybrid",
                retrieved_chunk_count=len(retrieval.hits),
            )
        if retrieval.vector_similarity_max < self.settings.min_vector_similarity:
            return AnswerResponse.abstention(
                "NO_EVIDENCE",
                request_id,
                elapsed_ms(started),
                self.prompt_version,
                retrieval_mode="hybrid",
                retrieved_chunk_count=len(retrieval.hits),
            )

        generated = self.generator.generate(
            question=request.question,
            user_context=request.user_context,
            history=request.history,
            hits=retrieval.hits,
        )
        if generated.answer is None or not generated.sources:
            return AnswerResponse.abstention(
                "NO_EVIDENCE",
                request_id,
                elapsed_ms(started),
                self.prompt_version,
                retrieval_mode="hybrid",
                retrieved_chunk_count=len(retrieval.hits),
            )
        retrieved_hits = {(hit.document_id, hit.chunk_id): hit for hit in retrieval.hits}
        citations = []
        for source_id, hit in generated.sources:
            grounded_hit = retrieved_hits.get((hit.document_id, hit.chunk_id))
            if grounded_hit is None:
                continue
            citations.append(
                CitationResponse.from_hit(
                    source_id,
                    grounded_hit,
                    snippet_chars=self.settings.citation_snippet_chars,
                )
            )
        if not citations:
            return AnswerResponse.abstention(
                "NO_EVIDENCE",
                request_id,
                elapsed_ms(started),
                self.prompt_version,
                retrieval_mode="hybrid",
                retrieved_chunk_count=len(retrieval.hits),
            )
        return AnswerResponse.grounded(
            generated.answer,
            citations,
            request_id,
            elapsed_ms(started),
            self.prompt_version,
            self.settings.groq_model,
            retrieval_mode="hybrid",
            retrieved_chunk_count=len(retrieval.hits),
        )
