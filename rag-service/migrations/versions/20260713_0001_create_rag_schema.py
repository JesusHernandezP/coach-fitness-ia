"""Create the isolated document RAG schema.

Revision ID: 20260713_0001
Revises:
Create Date: 2026-07-13
"""

from alembic import op

revision = "20260713_0001"
down_revision = None
branch_labels = None
depends_on = None


def upgrade() -> None:
    op.execute("CREATE EXTENSION IF NOT EXISTS vector")
    op.execute("CREATE SCHEMA IF NOT EXISTS rag")
    op.execute(
        """
        CREATE TABLE rag.documents (
            id UUID PRIMARY KEY,
            user_id BIGINT NOT NULL,
            original_filename VARCHAR(255) NOT NULL,
            sha256 CHAR(64) NOT NULL,
            status VARCHAR(20) NOT NULL
                CHECK (status IN ('PROCESSING', 'READY', 'FAILED')),
            page_count INTEGER NOT NULL CHECK (page_count BETWEEN 1 AND 50),
            ocr_page_count INTEGER NOT NULL
                CHECK (ocr_page_count BETWEEN 0 AND page_count),
            chunk_count INTEGER NOT NULL CHECK (chunk_count >= 1),
            embedding_model VARCHAR(160) NOT NULL,
            error_code VARCHAR(80),
            created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
            CONSTRAINT uq_rag_documents_user_sha UNIQUE (user_id, sha256),
            CONSTRAINT uq_rag_documents_id_user UNIQUE (id, user_id)
        )
        """
    )
    op.execute(
        """
        CREATE TABLE rag.chunks (
            id BIGSERIAL PRIMARY KEY,
            document_id UUID NOT NULL,
            user_id BIGINT NOT NULL,
            page_number INTEGER NOT NULL CHECK (page_number >= 1),
            chunk_index INTEGER NOT NULL CHECK (chunk_index >= 0),
            content TEXT NOT NULL CHECK (length(trim(content)) > 0),
            textsearch TSVECTOR GENERATED ALWAYS AS
                (to_tsvector('spanish'::regconfig, content)) STORED,
            embedding VECTOR(384) NOT NULL,
            CONSTRAINT uq_rag_chunks_document_page_index
                UNIQUE (document_id, page_number, chunk_index),
            CONSTRAINT fk_rag_chunks_document_user
                FOREIGN KEY (document_id, user_id)
                REFERENCES rag.documents (id, user_id) ON DELETE CASCADE
        )
        """
    )
    op.execute(
        "CREATE INDEX idx_rag_documents_user_created ON rag.documents (user_id, created_at DESC)"
    )
    op.execute("CREATE INDEX idx_rag_chunks_user_document ON rag.chunks (user_id, document_id)")
    op.execute("CREATE INDEX idx_rag_chunks_textsearch ON rag.chunks USING GIN (textsearch)")
    op.execute(
        "CREATE INDEX idx_rag_chunks_embedding_hnsw "
        "ON rag.chunks USING HNSW (embedding vector_cosine_ops)"
    )


def downgrade() -> None:
    op.execute("DROP TABLE IF EXISTS rag.chunks")
    op.execute("DROP TABLE IF EXISTS rag.documents")
    op.execute("DROP SCHEMA IF EXISTS rag")
