from __future__ import annotations

from collections import defaultdict
from dataclasses import dataclass, replace
from typing import Literal, Protocol

from app.config import Settings
from app.repository import RagRepository
from app.schemas import CandidateSet, RetrievalResult, SearchHit


@dataclass(frozen=True)
class RrfScore:
    chunk_id: int
    score: float


class QueryEmbedder(Protocol):
    def encode_query(self, text: str) -> list[float]: ...


def reciprocal_rank_fusion(
    vector_ids: list[int],
    lexical_ids: list[int],
    k: int = 60,
) -> list[RrfScore]:
    if k < 0:
        raise ValueError("k must be non-negative")
    scores: dict[int, float] = defaultdict(float)
    for rank, chunk_id in enumerate(vector_ids, start=1):
        scores[chunk_id] += 1 / (k + rank)
    for rank, chunk_id in enumerate(lexical_ids, start=1):
        scores[chunk_id] += 1 / (k + rank)
    return [
        RrfScore(chunk_id, score)
        for chunk_id, score in sorted(
            scores.items(),
            key=lambda item: (-item[1], item[0]),
        )
    ]


def evidence_status(
    document_count: int,
    lexical_hits: int,
    max_similarity: float,
    minimum: float,
) -> Literal["GROUNDED", "NO_EVIDENCE", "NO_DOCUMENTS"]:
    if document_count == 0:
        return "NO_DOCUMENTS"
    if lexical_hits == 0 and max_similarity < minimum:
        return "NO_EVIDENCE"
    return "GROUNDED"


class RetrievalService:
    def __init__(
        self,
        settings: Settings,
        repository: RagRepository,
        embeddings: QueryEmbedder,
    ) -> None:
        self.settings = settings
        self.repository = repository
        self.embeddings = embeddings

    def retrieve(self, user_id: int, query: str, top_k: int = 5) -> RetrievalResult:
        if not 1 <= top_k <= 10:
            raise ValueError("top_k must be between 1 and 10")
        embedding = self.embeddings.encode_query(query)
        candidates = self.repository.hybrid_candidates(user_id, query, embedding)
        max_similarity = max(
            (hit.vector_similarity or 0.0 for hit in candidates.vector_hits),
            default=0.0,
        )
        status = evidence_status(
            candidates.document_count,
            len(candidates.lexical_hits),
            max_similarity,
            self.settings.min_vector_similarity,
        )
        if status != "GROUNDED":
            return RetrievalResult(
                status,
                [],
                max_similarity,
                len(candidates.lexical_hits),
            )

        hits_by_id = _merge_candidate_hits(candidates)
        fused = reciprocal_rank_fusion(
            [hit.chunk_id for hit in candidates.vector_hits],
            [hit.chunk_id for hit in candidates.lexical_hits],
        )
        hits = [replace(hits_by_id[item.chunk_id], rrf_score=item.score) for item in fused[:top_k]]
        return RetrievalResult(
            "GROUNDED",
            hits,
            max_similarity,
            len(candidates.lexical_hits),
        )


def _merge_candidate_hits(candidates: CandidateSet) -> dict[int, SearchHit]:
    hits_by_id = {hit.chunk_id: hit for hit in candidates.vector_hits}
    for lexical_hit in candidates.lexical_hits:
        existing = hits_by_id.get(lexical_hit.chunk_id)
        if existing is None:
            hits_by_id[lexical_hit.chunk_id] = lexical_hit
            continue
        hits_by_id[lexical_hit.chunk_id] = replace(
            existing,
            lexical_rank=lexical_hit.lexical_rank,
            lexical_score=lexical_hit.lexical_score,
        )
    return hits_by_id
