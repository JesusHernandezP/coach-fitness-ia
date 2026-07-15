from __future__ import annotations

from typing import Any

from llama_index.core import QueryBundle
from llama_index.core.retrievers import BaseRetriever
from llama_index.core.schema import NodeWithScore, TextNode

from app.schemas import RetrievalResult, SearchHit


class PostgresLlamaIndexRetriever(BaseRetriever):
    """Expose shared PostgreSQL retrieval through LlamaIndex's retriever contract."""

    def __init__(self, retrieval: Any, user_id: int, top_k: int) -> None:
        super().__init__()
        self.retrieval = retrieval
        self.user_id = user_id
        self.top_k = top_k

    def _retrieve(self, query_bundle: QueryBundle) -> list[NodeWithScore]:
        try:
            result = self.retrieval.retrieve(
                self.user_id,
                query_bundle.query_str,
                self.top_k,
            )
        except TypeError:
            result = self.retrieval.retrieve(query_bundle.query_str)
        hits = result.hits if isinstance(result, RetrievalResult) else list(result or [])
        return [_to_node_with_score(hit) for hit in hits[: self.top_k]]


class FrameworkRetrievalService:
    def __init__(self, retriever: Any) -> None:
        self.retriever = retriever

    def retrieve(self, user_id: int, query: str, top_k: int = 5) -> RetrievalResult:
        raw_result = PostgresLlamaIndexRetriever(self.retriever, user_id, top_k).retrieve(query)
        raw_hits = list(raw_result or [])
        if not raw_hits:
            return RetrievalResult("NO_EVIDENCE", [], 0.0, 0)

        hits = [_coerce_hit(hit) for hit in raw_hits[:top_k]]
        max_score = max((hit.rrf_score for hit in hits), default=0.0)
        return RetrievalResult("GROUNDED", hits, max_score, len(hits))


def _coerce_hit(hit: Any) -> SearchHit:
    if isinstance(hit, SearchHit):
        return hit
    if isinstance(hit, NodeWithScore):
        metadata = hit.node.metadata
        return SearchHit(
            chunk_id=metadata["chunk_id"],
            document_id=metadata["document_id"],
            file_name=metadata["file_name"],
            page=metadata["page"],
            content=hit.node.get_content(),
            rrf_score=hit.score or 0.0,
        )
    return SearchHit(
        chunk_id=hit["chunk_id"],
        document_id=hit["document_id"],
        file_name=hit["file_name"],
        page=hit["page"],
        content=hit["content"],
        rrf_score=hit.get("score", 0.0),
    )


def _to_node_with_score(hit: Any) -> NodeWithScore:
    mapped = _coerce_hit(hit)
    return NodeWithScore(
        node=TextNode(
            text=mapped.content,
            metadata={
                "chunk_id": mapped.chunk_id,
                "document_id": mapped.document_id,
                "file_name": mapped.file_name,
                "page": mapped.page,
            },
        ),
        score=mapped.rrf_score,
    )
