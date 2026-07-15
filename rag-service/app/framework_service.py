from __future__ import annotations

import time
from uuid import UUID

from app.config import Settings
from app.schemas import AnswerRequest, AnswerResponse, CitationResponse


class FrameworkAnswerService:
    prompt_version = "rag-answer-v1"

    def __init__(self, settings: Settings, retrieval, generator) -> None:
        self.settings = settings
        self.retrieval = retrieval
        self.generator = generator

    def answer(
        self,
        user_id: int,
        request_id: UUID,
        request: AnswerRequest,
    ) -> AnswerResponse:
        started = time.monotonic_ns()
        retrieval = self.retrieval.retrieve(user_id, request.question, request.top_k)
        if retrieval.status != "GROUNDED":
            status = "NO_DOCUMENTS" if retrieval.status == "NO_DOCUMENTS" else "NO_EVIDENCE"
            return AnswerResponse.abstention(
                status,
                request_id,
                latency_ms=_elapsed_ms(started),
                prompt_version=self.prompt_version,
                rag_engine="framework",
                retrieval_mode="llamaindex",
                retrieved_chunk_count=len(retrieval.hits),
            )

        generated = self.generator.generate(
            question=request.question,
            user_context=request.user_context,
            history=request.history,
            hits=retrieval.hits,
        )
        if generated.answer is None or not generated.sources:
            return AnswerResponse.abstention(
                "NO_EVIDENCE",
                request_id,
                latency_ms=_elapsed_ms(started),
                prompt_version=self.prompt_version,
                rag_engine="framework",
                retrieval_mode="llamaindex",
                retrieved_chunk_count=len(retrieval.hits),
            )

        citations = [
            CitationResponse.from_hit(
                source_id,
                hit,
                snippet_chars=self.settings.citation_snippet_chars,
            )
            for source_id, hit in generated.sources
        ]
        return AnswerResponse.grounded(
            generated.answer,
            citations,
            request_id,
            latency_ms=_elapsed_ms(started),
            prompt_version=self.prompt_version,
            model=self.settings.groq_model,
            rag_engine="framework",
            retrieval_mode="llamaindex",
            retrieved_chunk_count=len(retrieval.hits),
        )


def _elapsed_ms(started: int) -> int:
    return (time.monotonic_ns() - started) // 1_000_000
