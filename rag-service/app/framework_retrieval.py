from __future__ import annotations

from typing import Any

from app.schemas import RetrievalResult, SearchHit


class FrameworkRetrievalService:
    def __init__(self, retriever: Any) -> None:
        self.retriever = retriever

    def retrieve(self, user_id: int, query: str, top_k: int = 5) -> RetrievalResult:
        try:
            raw_result = self.retriever.retrieve(query)
        except TypeError:
            raw_result = self.retriever.retrieve(user_id, query, top_k)
        if isinstance(raw_result, RetrievalResult):
            return raw_result
        raw_hits = list(raw_result or [])
        if not raw_hits:
            return RetrievalResult("NO_EVIDENCE", [], 0.0, 0)

        hits = [_coerce_hit(hit) for hit in raw_hits[:top_k]]
        max_score = max((hit.rrf_score for hit in hits), default=0.0)
        return RetrievalResult("GROUNDED", hits, max_score, len(hits))


def _coerce_hit(hit: Any) -> SearchHit:
    if isinstance(hit, SearchHit):
        return hit
    return SearchHit(
        chunk_id=hit["chunk_id"],
        document_id=hit["document_id"],
        file_name=hit["file_name"],
        page=hit["page"],
        content=hit["content"],
        rrf_score=hit.get("score", 0.0),
    )
