import sys
from types import SimpleNamespace
from uuid import UUID

import pytest

sys.modules.setdefault("pytesseract", SimpleNamespace(image_to_string=lambda *args, **kwargs: ""))
sys.modules.setdefault("numpy", SimpleNamespace(asarray=lambda data, dtype=None: data, float32="float32"))
sys.modules.setdefault("psycopg.rows", SimpleNamespace(dict_row=object()))
sys.modules.setdefault("psycopg_pool", SimpleNamespace(ConnectionPool=object))

from app.framework_service import FrameworkAnswerService
from app.schemas import AnswerRequest, AnswerResponse
from app.services import AnswerService


@pytest.fixture
def framework_answer_service():
    class FrameworkAnswerServiceStub:
        def answer(self, user_id, request_id, request):
            return AnswerResponse.abstention(
                "NO_EVIDENCE",
                request_id,
                latency_ms=0,
                prompt_version="rag-answer-v1",
                rag_engine="framework",
            )

    return FrameworkAnswerServiceStub()


@pytest.fixture
def custom_answer_service(settings):
    class RetrievalStub:
        def retrieve(self, user_id, query, top_k):
            raise AssertionError("custom retrieval should not run")

    class GenerationStub:
        def generate(self, **kwargs):
            raise AssertionError("custom generation should not run")

    return AnswerService(
        settings=settings,
        retrieval=RetrievalStub(),
        generator=GenerationStub(),
    )


def test_answer_service_routes_framework_requests_to_framework_engine(
    custom_answer_service,
    framework_answer_service,
):
    service = AnswerService(
        settings=custom_answer_service.settings,
        retrieval=custom_answer_service.retrieval,
        generator=custom_answer_service.generator,
        framework_service=framework_answer_service,
    )

    response = service.answer(
        7,
        UUID("1a42f2ca-1ea4-4b35-a78f-75927880c78c"),
        AnswerRequest(question="proteína", ragEngine="framework"),
    )

    assert response.rag_engine == "framework"


def test_framework_answer_service_maps_grounded_framework_result(settings):
    class RetrieverStub:
        def retrieve(self, user_id, query, top_k=5):
            from app.schemas import RetrievalResult, SearchHit

            hit = SearchHit(
                chunk_id=1,
                document_id=UUID("5d7a9fa4-bef7-4f7e-a88c-c5209862c942"),
                file_name="guia.pdf",
                page=2,
                content="Reparte la proteína durante el día.",
                rrf_score=0.031,
            )
            return RetrievalResult("GROUNDED", [hit], 0.91, 1)

    class GeneratorStub:
        def generate(self, question, hits, user_context="", history=None):
            from app.schemas import GenerationResult

            return GenerationResult("Reparte la proteína [S1]", [("S1", hits[0])])

    service = FrameworkAnswerService(
        settings=settings,
        retrieval=RetrieverStub(),
        generator=GeneratorStub(),
    )

    response = service.answer(
        7,
        UUID("1a42f2ca-1ea4-4b35-a78f-75927880c78c"),
        AnswerRequest(question="proteína", ragEngine="framework"),
    )

    assert response.grounding_status == "GROUNDED"
    assert response.rag_engine == "framework"
    assert response.citations[0].source_id == "S1"
