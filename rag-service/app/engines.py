from typing import Literal

RagEngine = Literal["custom", "framework"]


def resolve_rag_engine(value: str | None) -> RagEngine:
    if value == "framework":
        return "framework"
    return "custom"
