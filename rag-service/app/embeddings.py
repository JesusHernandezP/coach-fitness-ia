from __future__ import annotations

from collections.abc import Callable, Sequence
from typing import Any

import numpy as np

from app.config import Settings

_EMBEDDING_DIMENSION = 384


class EmbeddingService:
    def __init__(
        self,
        settings: Settings,
        *,
        model_factory: Callable[..., Any] | None = None,
    ) -> None:
        if model_factory is None:
            from sentence_transformers import SentenceTransformer

            model_factory = SentenceTransformer
        self.model = model_factory(
            settings.embedding_model,
            revision=settings.embedding_revision,
            local_files_only=settings.model_local_files_only,
        )

    def assert_ready(self) -> None:
        dimension = self.model.get_sentence_embedding_dimension()
        if dimension != _EMBEDDING_DIMENSION:
            raise RuntimeError(f"Embedding dimension must be {_EMBEDDING_DIMENSION}")

    def encode_passages(self, texts: Sequence[str]) -> list[list[float]]:
        return self._encode([f"passage: {text}" for text in texts])

    def encode_query(self, text: str) -> list[float]:
        return self._encode([f"query: {text}"])[0]

    def _encode(self, texts: list[str]) -> list[list[float]]:
        if not texts:
            return []
        values = np.asarray(
            self.model.encode(
                texts,
                normalize_embeddings=True,
                batch_size=16,
            ),
            dtype=np.float32,
        )
        if values.ndim != 2 or values.shape[1] != _EMBEDDING_DIMENSION:
            raise RuntimeError(f"Embedding dimension must be {_EMBEDDING_DIMENSION}")
        return values.tolist()
