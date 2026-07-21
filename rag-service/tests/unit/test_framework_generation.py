from uuid import UUID

from langchain_core.runnables import Runnable

from app.framework_generation import FrameworkGenerationService, build_framework_chain
from app.schemas import GenerationResult, SearchHit


class ChainStub:
    def __init__(self, response):
        self.response = response

    def invoke(self, payload):
        return self.response


def source() -> SearchHit:
    return SearchHit(
        chunk_id=1,
        document_id=UUID("5d7a9fa4-bef7-4f7e-a88c-c5209862c942"),
        file_name="guia.pdf",
        page=2,
        content="Reparte la proteína durante el día.",
        rrf_score=0.031,
    )


def test_framework_generation_appends_visible_citations():
    service = FrameworkGenerationService(
        chain=ChainStub(
            {
                "answer": "Reparte la proteína durante el día",
                "citation_ids": ["S1"],
            }
        )
    )

    result = service.generate("proteína", [source()])

    assert result.answer == "Reparte la proteína durante el día [S1]"
    assert [source_id for source_id, _ in result.sources] == ["S1"]


def test_framework_generation_recovers_top_hit_when_chain_omits_citation_ids():
    service = FrameworkGenerationService(
        chain=ChainStub(
            {
                "answer": "Reparte la proteína durante el día",
                "citation_ids": [],
            }
        )
    )

    result = service.generate("proteína", [source()])

    assert result.answer == "Reparte la proteína durante el día [S1]"
    assert [source_id for source_id, _ in result.sources] == ["S1"]


def test_framework_generation_abstains_when_text_cites_unknown_source():
    service = FrameworkGenerationService(
        chain=ChainStub(
            {
                "answer": "Reparte la proteína durante el día [S9]",
                "citation_ids": ["S1"],
            }
        )
    )

    result = service.generate("proteína", [source()])

    assert result.answer is None
    assert result.sources == []


def test_framework_generation_abstains_when_visible_citations_do_not_match_structured_ids():
    service = FrameworkGenerationService(
        chain=ChainStub(
            {
                "answer": "Reparte la proteína durante el día [S2]",
                "citation_ids": ["S1"],
            }
        )
    )

    result = service.generate("proteína", [source()])

    assert result.answer is None
    assert result.sources == []


def test_framework_runtime_chain_is_a_real_langchain_runnable():
    class GenerationStub:
        def generate(self, question, hits, user_context="", history=None):
            return GenerationResult("Respuesta [S1]", [("S1", hits[0])])

    chain = build_framework_chain(GenerationStub())

    assert isinstance(chain, Runnable)
    result = FrameworkGenerationService(chain).generate("proteína", [source()])
    assert result.answer == "Respuesta [S1]"
