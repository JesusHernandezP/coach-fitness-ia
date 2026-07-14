from uuid import UUID

from app.framework_generation import FrameworkGenerationService
from app.schemas import SearchHit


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
