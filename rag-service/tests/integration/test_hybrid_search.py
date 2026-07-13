from __future__ import annotations

import pytest

from app.retrieval import RetrievalService
from app.schemas import ChunkDraft, PageText


class FixedQueryEmbedder:
    def encode_query(self, _text: str) -> list[float]:
        return [1.0] + [0.0] * 383


def _save_document(rag_repository, *, content: str, embedding: list[float]):
    return rag_repository.save_document(
        user_id=7,
        file_name="guide.pdf",
        sha256="c" * 64,
        pages=[PageText(1, content, False)],
        chunks=[ChunkDraft(1, 0, content)],
        embeddings=[embedding],
    )


def test_repository_returns_ranked_vector_and_lexical_candidates(rag_repository):
    document = _save_document(
        rag_repository,
        content="La proteína diaria ayuda a conservar la masa muscular.",
        embedding=[1.0] + [0.0] * 383,
    )

    candidates = rag_repository.hybrid_candidates(
        user_id=7,
        query="proteína diaria",
        query_embedding=[1.0] + [0.0] * 383,
    )

    assert candidates.document_count == 1
    assert candidates.vector_hits[0].document_id == document.id
    assert candidates.vector_hits[0].vector_rank == 1
    assert candidates.vector_hits[0].vector_similarity == pytest.approx(1.0)
    assert candidates.lexical_hits[0].document_id == document.id
    assert candidates.lexical_hits[0].lexical_rank == 1
    assert candidates.lexical_hits[0].lexical_score > 0


def test_retrieval_merges_shared_candidate_ranks(rag_repository, settings):
    _save_document(
        rag_repository,
        content="La proteína diaria ayuda a conservar la masa muscular.",
        embedding=[1.0] + [0.0] * 383,
    )
    retrieval = RetrievalService(settings, rag_repository, FixedQueryEmbedder())

    result = retrieval.retrieve(7, "proteína diaria", top_k=5)

    assert result.status == "GROUNDED"
    assert len(result.hits) == 1
    assert result.hits[0].vector_rank == 1
    assert result.hits[0].lexical_rank == 1
    assert result.hits[0].rrf_score > 0


def test_search_endpoint_returns_diagnostic_aliases(authenticated_client, text_pdf):
    upload = authenticated_client.post(
        "/internal/v1/documents",
        files={"file": ("guide.pdf", text_pdf.read_bytes(), "application/pdf")},
    )
    assert upload.status_code == 201

    response = authenticated_client.post(
        "/internal/v1/search",
        json={"query": "proteína", "topK": 5},
    )

    assert response.status_code == 200
    assert response.json()["status"] == "GROUNDED"
    hit = response.json()["hits"][0]
    assert hit["documentId"] == upload.json()["id"]
    assert hit["chunkId"] > 0
    assert hit["page"] == 2
    assert hit["lexicalRank"] == 1
    assert hit["rrfScore"] > 0


def test_search_without_documents_returns_no_documents(authenticated_client):
    response = authenticated_client.post(
        "/internal/v1/search",
        json={"query": "proteína", "topK": 5},
    )

    assert response.status_code == 200
    assert response.json() == {"status": "NO_DOCUMENTS", "hits": []}
