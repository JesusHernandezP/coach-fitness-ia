from __future__ import annotations

import hashlib
from pathlib import Path
from tempfile import TemporaryDirectory
from typing import Protocol

from fastapi import UploadFile

from app.chunking import chunk_pages
from app.config import Settings
from app.errors import RagHttpError
from app.pdf_ingest import extract_pages
from app.repository import RagRepository
from app.schemas import IngestResult


class PassageEmbedder(Protocol):
    def encode_passages(self, texts: list[str]) -> list[list[float]]: ...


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
