from __future__ import annotations

from uuid import uuid4

import numpy as np
from psycopg.rows import dict_row
from psycopg_pool import ConnectionPool

from app.schemas import ChunkDraft, DocumentResponse, PageText


class RagRepository:
    def __init__(self, pool: ConnectionPool, embedding_model: str) -> None:
        self.pool = pool
        self.embedding_model = embedding_model

    def list_documents(self, user_id: int, limit: int = 100) -> list[DocumentResponse]:
        with (
            self.pool.connection() as connection,
            connection.cursor(row_factory=dict_row) as cursor,
        ):
            rows = cursor.execute(
                """
                SELECT id, original_filename, status, page_count, ocr_page_count,
                       chunk_count, created_at
                FROM rag.documents
                WHERE user_id = %(user_id)s
                ORDER BY created_at DESC
                LIMIT %(limit)s
                """,
                {"user_id": user_id, "limit": limit},
            ).fetchall()
        return [self._document_from_row(row) for row in rows]

    def find_duplicate(self, user_id: int, sha256: str) -> DocumentResponse | None:
        with (
            self.pool.connection() as connection,
            connection.cursor(row_factory=dict_row) as cursor,
        ):
            row = cursor.execute(
                """
                SELECT id, original_filename, status, page_count, ocr_page_count,
                       chunk_count, created_at
                FROM rag.documents
                WHERE user_id = %(user_id)s AND sha256 = %(sha256)s
                """,
                {"user_id": user_id, "sha256": sha256},
            ).fetchone()
        return self._document_from_row(row) if row else None

    def save_document(
        self,
        user_id: int,
        file_name: str,
        sha256: str,
        pages: list[PageText],
        chunks: list[ChunkDraft],
        embeddings: list[list[float]],
    ) -> DocumentResponse:
        if len(chunks) != len(embeddings):
            raise ValueError("one embedding per chunk is required")
        if not pages or not chunks:
            raise ValueError("document requires pages and chunks")

        document_id = uuid4()
        page_count = len(pages)
        ocr_page_count = sum(page.used_ocr for page in pages)
        with self.pool.connection() as connection, connection.transaction():
            created_at = connection.execute(
                """
                INSERT INTO rag.documents (
                    id, user_id, original_filename, sha256, status, page_count,
                    ocr_page_count, chunk_count, embedding_model
                ) VALUES (
                    %(id)s, %(user_id)s, %(file_name)s, %(sha256)s, 'READY',
                    %(page_count)s, %(ocr_page_count)s, %(chunk_count)s,
                    %(embedding_model)s
                )
                RETURNING created_at
                """,
                {
                    "id": document_id,
                    "user_id": user_id,
                    "file_name": file_name,
                    "sha256": sha256,
                    "page_count": page_count,
                    "ocr_page_count": ocr_page_count,
                    "chunk_count": len(chunks),
                    "embedding_model": self.embedding_model,
                },
            ).fetchone()[0]
            for chunk, embedding in zip(chunks, embeddings, strict=True):
                connection.execute(
                    """
                    INSERT INTO rag.chunks (
                        document_id, user_id, page_number, chunk_index, content, embedding
                    ) VALUES (
                        %(document_id)s, %(user_id)s, %(page_number)s,
                        %(chunk_index)s, %(content)s, %(embedding)s
                    )
                    """,
                    {
                        "document_id": document_id,
                        "user_id": user_id,
                        "page_number": chunk.page_number,
                        "chunk_index": chunk.chunk_index,
                        "content": chunk.content,
                        "embedding": np.asarray(embedding, dtype=np.float32),
                    },
                )
        return DocumentResponse(
            id=document_id,
            fileName=file_name,
            status="READY",
            pageCount=page_count,
            ocrPageCount=ocr_page_count,
            chunkCount=len(chunks),
            createdAt=created_at,
        )

    @staticmethod
    def _document_from_row(row: dict[str, object]) -> DocumentResponse:
        return DocumentResponse(
            id=row["id"],
            fileName=row["original_filename"],
            status=row["status"],
            pageCount=row["page_count"],
            ocrPageCount=row["ocr_page_count"],
            chunkCount=row["chunk_count"],
            createdAt=row["created_at"],
        )
