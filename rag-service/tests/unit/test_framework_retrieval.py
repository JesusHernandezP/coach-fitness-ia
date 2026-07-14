from uuid import UUID

from app.framework_retrieval import FrameworkRetrievalService


class RetrieverStub:
    def retrieve(self, query):
        return [
            {
                "chunk_id": 7,
                "document_id": UUID("5d7a9fa4-bef7-4f7e-a88c-c5209862c942"),
                "file_name": "guia.pdf",
                "page": 4,
                "content": "Prioriza carbohidratos alrededor del entrenamiento.",
                "score": 0.91,
            }
        ]


def test_framework_retrieval_maps_hits_to_grounded_result():
    service = FrameworkRetrievalService(retriever=RetrieverStub())

    result = service.retrieve(7, "carbohidratos", 5)

    assert result.status == "GROUNDED"
    assert result.hits[0].page == 4
