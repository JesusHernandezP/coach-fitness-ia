from __future__ import annotations

from uuid import UUID

from app.schemas import ChunkDraft

try:
    from llama_index.core.schema import TextNode
except ImportError:  # pragma: no cover - fallback for environments without llama-index
    class TextNode:  # type: ignore[override]
        def __init__(self, text: str, metadata: dict[str, object]) -> None:
            self.text = text
            self.metadata = metadata


def build_framework_documents(
    file_name: str,
    hits: list[ChunkDraft],
    document_id: UUID | str,
) -> list[object]:
    preserved_document_id = str(document_id)
    return [
        TextNode(
            text=chunk.content,
            metadata={
                "document_id": preserved_document_id,
                "file_name": file_name,
                "page": chunk.page_number,
                "chunk_id": chunk.chunk_index,
                "content": chunk.content,
            },
        )
        for chunk in hits
    ]
