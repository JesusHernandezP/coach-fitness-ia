from uuid import UUID

from app.framework_generation import FrameworkGenerationService
from app.schemas import SearchHit


class ChainStub:
    def invoke(self, payload):
        return {
            "answer": "Reparte la proteína durante el día",
            "citation_ids": ["S1"],
        }


def test_framework_generation_appends_visible_citations():
    hit = SearchHit(
        chunk_id=1,
        document_id=UUID("5d7a9fa4-bef7-4f7e-a88c-c5209862c942"),
        file_name="guia.pdf",
        page=2,
        content="Reparte la proteína durante el día.",
        rrf_score=0.031,
    )
    service = FrameworkGenerationService(chain=ChainStub())

    result = service.generate("proteína", [hit])

    assert result.answer == "Reparte la proteína durante el día [S1]"
    assert [source_id for source_id, _ in result.sources] == ["S1"]
