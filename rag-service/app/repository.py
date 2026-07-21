from __future__ import annotations

from uuid import uuid4

import numpy as np
from psycopg.rows import dict_row
from psycopg_pool import ConnectionPool

from app.schemas import CandidateSet, ChunkDraft, DocumentResponse, PageText, SearchHit

_CANDIDATE_LIMIT = 20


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
                       chunk_count, version, created_at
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
                       chunk_count, version, created_at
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
                    ocr_page_count, chunk_count, embedding_model, version
                ) VALUES (
                    %(id)s, %(user_id)s, %(file_name)s, %(sha256)s, 'READY',
                    %(page_count)s, %(ocr_page_count)s, %(chunk_count)s,
                    %(embedding_model)s, 1
                )
                RETURNING version, created_at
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
            ).fetchone()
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
            createdAt=created_at[1],
            metadata={
                "pages": page_count,
                "hasOcr": ocr_page_count > 0,
                "chunks": len(chunks),
                "documentVersion": int(created_at[0]),
            },
        )

    def hybrid_candidates(
        self,
        user_id: int,
        query: str,
        query_embedding: list[float],
    ) -> CandidateSet:
        with (
            self.pool.connection() as connection,
            connection.cursor(row_factory=dict_row) as cursor,
        ):
            document_count = cursor.execute(
                """
                SELECT count(*) AS document_count
                FROM rag.documents
                WHERE user_id = %(user_id)s AND status = 'READY'
                """,
                {"user_id": user_id},
            ).fetchone()["document_count"]
            vector_rows = cursor.execute(
                """
                SELECT c.id, c.document_id, d.original_filename, c.page_number,
                       c.content,
                       1 - (c.embedding <=> %(embedding)s) AS vector_similarity
                FROM rag.chunks c
                JOIN rag.documents d
                  ON d.id = c.document_id AND d.user_id = c.user_id
                WHERE c.user_id = %(user_id)s AND d.status = 'READY'
                ORDER BY c.embedding <=> %(embedding)s
                LIMIT %(limit)s
                """,
                {
                    "user_id": user_id,
                    "embedding": np.asarray(query_embedding, dtype=np.float32),
                    "limit": _CANDIDATE_LIMIT,
                },
            ).fetchall()
            lexical_rows = cursor.execute(
                """
                WITH query AS (
                    SELECT plainto_tsquery('spanish', %(query)s) AS value
                )
                SELECT c.id, c.document_id, d.original_filename, c.page_number,
                       c.content,
                       ts_rank_cd(c.textsearch, query.value) AS lexical_score
                FROM rag.chunks c
                JOIN rag.documents d
                  ON d.id = c.document_id AND d.user_id = c.user_id
                CROSS JOIN query
                WHERE c.user_id = %(user_id)s
                  AND d.status = 'READY'
                  AND c.textsearch @@ query.value
                ORDER BY lexical_score DESC, c.id ASC
                LIMIT %(limit)s
                """,
                {
                    "user_id": user_id,
                    "query": query,
                    "limit": _CANDIDATE_LIMIT,
                },
            ).fetchall()

        vector_hits = [
            self._vector_hit_from_row(row, rank) for rank, row in enumerate(vector_rows, start=1)
        ]
        lexical_hits = [
            self._lexical_hit_from_row(row, rank) for rank, row in enumerate(lexical_rows, start=1)
        ]
        return CandidateSet(int(document_count), vector_hits, lexical_hits)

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
            metadata={
                "pages": row["page_count"],
                "hasOcr": row["ocr_page_count"] > 0,
                "chunks": row["chunk_count"],
                "documentVersion": row["version"],
            },
        )

    @staticmethod
    def _vector_hit_from_row(row: dict[str, object], rank: int) -> SearchHit:
        return SearchHit(
            chunk_id=int(row["id"]),
            document_id=row["document_id"],
            file_name=str(row["original_filename"]),
            page=int(row["page_number"]),
            content=str(row["content"]),
            vector_rank=rank,
            vector_similarity=float(row["vector_similarity"]),
        )

    @staticmethod
    def _lexical_hit_from_row(row: dict[str, object], rank: int) -> SearchHit:
        return SearchHit(
            chunk_id=int(row["id"]),
            document_id=row["document_id"],
            file_name=str(row["original_filename"]),
            page=int(row["page_number"]),
            content=str(row["content"]),
            lexical_rank=rank,
            lexical_score=float(row["lexical_score"]),
        )
