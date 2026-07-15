from uuid import UUID

from llama_index.core.retrievers import BaseRetriever
from llama_index.core.schema import TextNode

from app.framework_ingest import build_framework_documents
from app.framework_retrieval import FrameworkRetrievalService, PostgresLlamaIndexRetriever
from app.schemas import ChunkDraft, RetrievalResult, SearchHit


class RetrieverStub:
    def retrieve(self, query):
        return [
            {
                "chunk_id": 7,
                "document_id": UUID("5d7a9fa4-bef7-4f7e-a88c-c5209862c942"),
                "file_name": "guia.pdf",
                "page": 4,
                "content": "Prioriza carbohidratos alrededor del entrenamiento.",
                "score": 0.91,
            }
        ]


def test_framework_retrieval_maps_hits_to_grounded_result():
    service = FrameworkRetrievalService(retriever=RetrieverStub())

    result = service.retrieve(7, "carbohidratos", 5)

    assert result.status == "GROUNDED"
    assert result.hits[0].page == 4


def test_framework_retrieval_returns_no_evidence_without_hits():
    class EmptyRetrieverStub:
        def retrieve(self, query):
            return []

    service = FrameworkRetrievalService(retriever=EmptyRetrieverStub())

    result = service.retrieve(7, "carbohidratos", 5)

    assert result.status == "NO_EVIDENCE"
    assert result.hits == []
    assert result.vector_similarity_max == 0.0
    assert result.lexical_hit_count == 0


def test_framework_retrieval_accepts_runtime_retrieval_result_shape():
    class ExistingRetrievalServiceStub:
        def retrieve(self, user_id, query, top_k=5):
            hit = SearchHit(
                chunk_id=7,
                document_id=UUID("5d7a9fa4-bef7-4f7e-a88c-c5209862c942"),
                file_name="guia.pdf",
                page=4,
                content="Prioriza carbohidratos alrededor del entrenamiento.",
                rrf_score=0.91,
            )
            return RetrievalResult("GROUNDED", [hit], 0.91, 1)

    service = FrameworkRetrievalService(retriever=ExistingRetrievalServiceStub())

    result = service.retrieve(7, "carbohidratos", 5)

    assert result.status == "GROUNDED"
    assert result.hits[0].chunk_id == 7


def test_framework_ingest_preserves_real_chunk_identity_metadata():
    document_id = UUID("5d7a9fa4-bef7-4f7e-a88c-c5209862c942")
    chunks = [
        ChunkDraft(page_number=2, chunk_index=1, content="Proteína"),
    ]

    nodes = build_framework_documents("guia.pdf", chunks, document_id=document_id)

    assert len(nodes) == 1
    assert nodes[0].metadata["document_id"] == str(document_id)
    assert nodes[0].metadata["file_name"] == "guia.pdf"
    assert nodes[0].metadata["page"] == 2
    assert nodes[0].metadata["chunk_id"] == 1
    assert isinstance(nodes[0], TextNode)


def test_framework_runtime_retriever_uses_llamaindex_contract():
    retriever = PostgresLlamaIndexRetriever(RetrieverStub(), user_id=7, top_k=5)

    assert isinstance(retriever, BaseRetriever)
    nodes = retriever.retrieve("carbohidratos")
    assert nodes[0].node.metadata["chunk_id"] == 7
