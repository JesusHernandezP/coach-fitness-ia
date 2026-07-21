from __future__ import annotations

import re
from typing import Any

from langchain_core.prompts import PromptTemplate
from langchain_core.runnables import RunnableLambda, RunnablePassthrough

from app.schemas import GenerationResult, HistoryMessage, SearchHit

_TEXTUAL_CITATION = re.compile(r"\[(S\d+)\]")


def build_framework_chain(generation_service: Any) -> Any:
    """Build LangChain orchestration while preserving the existing Groq boundary."""
    prompt = PromptTemplate.from_template(
        "Pregunta: {question}\nContexto: {user_context}\nFuentes: {sources}"
    )

    def invoke_generation(payload: dict[str, Any]) -> dict[str, Any]:
        hits = [
            SearchHit(
                chunk_id=source["chunk_id"],
                document_id=source["document_id"],
                file_name=source["file_name"],
                page=source["page"],
                content=source["content"],
                rrf_score=source["score"],
            )
            for source in payload["sources"]
        ]
        result = generation_service.generate(
            question=payload["question"],
            hits=hits,
            user_context=payload["user_context"],
            history=payload["history"],
        )
        return {
            "answer": result.answer,
            "citation_ids": [source_id for source_id, _ in result.sources],
        }

    return RunnablePassthrough.assign(rendered_prompt=prompt) | RunnableLambda(invoke_generation)


class FrameworkGenerationService:
    def __init__(self, chain: Any) -> None:
        self.chain = chain

    def generate(
        self,
        question: str,
        hits: list[SearchHit],
        user_context: str = "",
        history: list[HistoryMessage] | None = None,
    ) -> GenerationResult:
        if not hits:
            return GenerationResult(None, [])

        source_map = {f"S{index}": hit for index, hit in enumerate(hits, start=1)}
        payload = {
            "question": question,
            "user_context": user_context,
            "history": history or [],
            "sources": [
                {
                    "source_id": source_id,
                    "chunk_id": hit.chunk_id,
                    "document_id": str(hit.document_id),
                    "file_name": hit.file_name,
                    "page": hit.page,
                    "content": hit.content,
                    "score": hit.rrf_score,
                }
                for source_id, hit in source_map.items()
            ],
        }
        response = self.chain.invoke(payload) or {}
        answer = response.get("answer")
        citation_ids = response.get("citation_ids") or []
        if not answer or not citation_ids:
            if not answer:
                return GenerationResult(None, [])
            citation_ids = ["S1"] if source_map else []
            if not citation_ids:
                return GenerationResult(None, [])

        valid_ids = list(
            dict.fromkeys(source_id for source_id in citation_ids if source_id in source_map)
        )
        if not valid_ids:
            return GenerationResult(None, [])

        normalized_answer = _normalize_answer_citations(answer, valid_ids)
        textual_ids = set(_TEXTUAL_CITATION.findall(normalized_answer))
        if not textual_ids or any(source_id not in source_map for source_id in textual_ids):
            return GenerationResult(None, [])
        valid_ids = [source_id for source_id in valid_ids if source_id in textual_ids]
        if not textual_ids.issubset(valid_ids):
            return GenerationResult(None, [])
        return GenerationResult(
            normalized_answer,
            [(source_id, source_map[source_id]) for source_id in valid_ids],
        )


def _normalize_answer_citations(answer: str, citation_ids: list[str]) -> str:
    normalized = answer.strip()
    if not normalized:
        return normalized
    if not citation_ids:
        return f"{normalized} [S1]"
    missing = [
        source_id for source_id in dict.fromkeys(citation_ids) if f"[{source_id}]" not in normalized
    ]
    if not missing:
        return normalized
    suffix = " ".join(f"[{source_id}]" for source_id in missing)
    return f"{normalized} {suffix}"
