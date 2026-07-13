from __future__ import annotations

from app.schemas import ChunkDraft, PageText


def test_hybrid_search_never_returns_another_users_secret(rag_repository):
    secret = "ultrasecretoazul"
    rag_repository.save_document(
        user_id=7,
        file_name="private.pdf",
        sha256="d" * 64,
        pages=[PageText(1, f"El código privado es {secret} y no debe filtrarse.", False)],
        chunks=[ChunkDraft(1, 0, f"El código privado es {secret} y no debe filtrarse.")],
        embeddings=[[1.0] + [0.0] * 383],
    )

    candidates = rag_repository.hybrid_candidates(
        user_id=8,
        query=secret,
        query_embedding=[1.0] + [0.0] * 383,
    )

    assert candidates.document_count == 0
    assert candidates.vector_hits == []
    assert candidates.lexical_hits == []
