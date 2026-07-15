from __future__ import annotations

from datetime import UTC, datetime


def test_repository_saves_and_lists_only_requested_user(db_connection, test_database_url):
    from app.db import Database
    from app.repository import RagRepository
    from app.schemas import ChunkDraft, PageText

    database = Database(test_database_url)
    database.open()
    try:
        repository = RagRepository(database.pool, embedding_model="test-model@revision")
        document = repository.save_document(
            user_id=7,
            file_name="guide.pdf",
            sha256="a" * 64,
            pages=[PageText(page_number=1, text="Proteína diaria", used_ocr=False)],
            chunks=[ChunkDraft(page_number=1, chunk_index=0, content="Proteína diaria")],
            embeddings=[[1.0] + [0.0] * 383],
        )

        assert document.file_name == "guide.pdf"
        assert document.created_at <= datetime.now(UTC)
        assert [item.id for item in repository.list_documents(7)] == [document.id]
        assert repository.list_documents(8) == []
        assert repository.find_duplicate(7, "a" * 64).id == document.id
        assert repository.find_duplicate(8, "a" * 64) is None
    finally:
        database.close()


def test_repository_rejects_mismatched_embedding_count(db_connection, test_database_url):
    import pytest

    from app.db import Database
    from app.repository import RagRepository
    from app.schemas import ChunkDraft, PageText

    database = Database(test_database_url)
    database.open()
    try:
        repository = RagRepository(database.pool, embedding_model="test-model@revision")
        with pytest.raises(ValueError, match="one embedding per chunk"):
            repository.save_document(
                user_id=7,
                file_name="guide.pdf",
                sha256="b" * 64,
                pages=[PageText(page_number=1, text="texto", used_ocr=False)],
                chunks=[ChunkDraft(page_number=1, chunk_index=0, content="texto")],
                embeddings=[],
            )
    finally:
        database.close()
