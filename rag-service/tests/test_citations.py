from __future__ import annotations

from uuid import UUID, uuid4

from app.schemas import AnswerRequest, GenerationResult, RetrievalResult, SearchHit


class StubRetrievalService:
    def __init__(self, result: RetrievalResult) -> None:
        self.result = result

    def retrieve(self, user_id: int, query: str, top_k: int = 5) -> RetrievalResult:
        return self.result


class StubGenerationService:
    def __init__(self, result: GenerationResult) -> None:
        self.result = result

    def generate(self, question, hits, user_context="", history=None):
        return self.result


def make_hit(
    *,
    chunk_id: int = 11,
    document_id: UUID | None = None,
    file_name: str = "guia-nutricion.pdf",
    page: int = 4,
    content: str = "Consumir proteína suficiente favorece el mantenimiento muscular.",
    vector_similarity: float | None = 0.92,
    rrf_score: float = 0.75,
) -> SearchHit:
    return SearchHit(
        chunk_id=chunk_id,
        document_id=document_id or uuid4(),
        file_name=file_name,
        page=page,
        content=content,
        vector_rank=1,
        lexical_rank=1,
        vector_similarity=vector_similarity,
        lexical_score=0.8,
        rrf_score=rrf_score,
    )


def test_grounded_answer_returns_citations_with_document_chunk_and_excerpt(settings):
    from app.services import AnswerService

    hit = make_hit()
    retrieval = StubRetrievalService(
        RetrievalResult(
            status="GROUNDED",
            hits=[hit],
            vector_similarity_max=0.92,
            lexical_hit_count=1,
        )
    )
    generator = StubGenerationService(
        GenerationResult(
            answer="La guía recomienda priorizar proteína diaria.",
            sources=[("S1", hit)],
        )
    )

    response = AnswerService(settings, retrieval, generator).answer(
        user_id=7,
        request_id=uuid4(),
        request=AnswerRequest(question="¿Qué recomienda la guía sobre proteína?"),
    )

    assert response.grounding_status == "GROUNDED"
    assert [citation.model_dump(by_alias=True) for citation in response.citations] == [
        {
            "documentId": hit.document_id,
            "fileName": "guia-nutricion.pdf",
            "page": 4,
            "chunkId": 11,
            "sourceId": "S1",
            "snippet": "Consumir proteína suficiente favorece el mantenimiento muscular.",
            "score": 0.75,
        }
    ]


def test_answer_abstains_when_similarity_is_below_threshold_or_no_valid_citation_survives(
    settings,
):
    from app.services import AnswerService

    below_threshold_hit = make_hit(vector_similarity=0.4)
    low_similarity_response = AnswerService(
        settings,
        StubRetrievalService(
            RetrievalResult(
                status="GROUNDED",
                hits=[below_threshold_hit],
                vector_similarity_max=0.4,
                lexical_hit_count=1,
            )
        ),
        StubGenerationService(
            GenerationResult(
                answer="Respuesta no respaldada.",
                sources=[("S1", below_threshold_hit)],
            )
        ),
    ).answer(
        user_id=7,
        request_id=uuid4(),
        request=AnswerRequest(question="Pregunta"),
    )

    assert low_similarity_response.grounding_status == "NO_EVIDENCE"
    assert low_similarity_response.answer is None
    assert low_similarity_response.citations == []

    retrieved_hit = make_hit(chunk_id=22, vector_similarity=0.91)
    foreign_hit = make_hit(chunk_id=99, vector_similarity=0.95)
    invalid_citation_response = AnswerService(
        settings,
        StubRetrievalService(
            RetrievalResult(
                status="GROUNDED",
                hits=[retrieved_hit],
                vector_similarity_max=0.91,
                lexical_hit_count=1,
            )
        ),
        StubGenerationService(
            GenerationResult(
                answer="Respuesta con cita inválida.",
                sources=[("S9", foreign_hit)],
            )
        ),
    ).answer(
        user_id=7,
        request_id=uuid4(),
        request=AnswerRequest(question="Pregunta"),
    )

    assert invalid_citation_response.grounding_status == "NO_EVIDENCE"
    assert invalid_citation_response.answer is None
    assert invalid_citation_response.citations == []
