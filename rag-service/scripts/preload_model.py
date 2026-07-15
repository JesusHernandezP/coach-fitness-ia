from __future__ import annotations

import os
from collections.abc import Callable
from typing import Any

DEFAULT_MODEL = "intfloat/multilingual-e5-small"
DEFAULT_REVISION = "614241f622f53c4eeff9890bdc4f31cfecc418b3"


def preload_model(
    model_name: str,
    revision: str,
    *,
    factory: Callable[..., Any] | None = None,
) -> object:
    if factory is None:
        from sentence_transformers import SentenceTransformer

        factory = SentenceTransformer
    return factory(model_name, revision=revision, local_files_only=False)


def main() -> None:
    preload_model(
        os.getenv("RAG_EMBEDDING_MODEL", DEFAULT_MODEL),
        os.getenv("RAG_EMBEDDING_REVISION", DEFAULT_REVISION),
    )


if __name__ == "__main__":
    main()
