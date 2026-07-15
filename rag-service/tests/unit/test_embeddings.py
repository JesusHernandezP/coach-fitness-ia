from __future__ import annotations

import numpy as np
import pytest

from app.embeddings import EmbeddingService


@pytest.fixture(scope="session")
def real_embedder():
    from app.config import Settings

    settings = Settings().model_copy(update={"model_local_files_only": False})
    return EmbeddingService(settings)


def test_embedding_contract(real_embedder):
    vectors = real_embedder.encode_passages(["proteína diaria", "descanso"])

    assert len(vectors) == 2
    assert all(len(vector) == 384 for vector in vectors)
    assert all(abs(sum(value * value for value in vector) - 1.0) < 1e-4 for vector in vectors)


def test_embedder_applies_e5_prefixes_and_normalization(settings):
    calls: list[tuple[list[str], bool, int]] = []

    class FakeModel:
        def encode(self, texts, *, normalize_embeddings, batch_size):
            calls.append((texts, normalize_embeddings, batch_size))
            return np.asarray([[1.0] + [0.0] * 383 for _ in texts])

        def get_sentence_embedding_dimension(self):
            return 384

    embedder = EmbeddingService(settings, model_factory=lambda *args, **kwargs: FakeModel())

    assert len(embedder.encode_query("proteína")) == 384
    embedder.encode_passages(["descanso"])

    assert calls == [
        (["query: proteína"], True, 16),
        (["passage: descanso"], True, 16),
    ]


def test_embedder_rejects_wrong_dimension(settings):
    class WrongModel:
        def encode(self, texts, *, normalize_embeddings, batch_size):
            return np.asarray([[1.0, 0.0] for _ in texts])

        def get_sentence_embedding_dimension(self):
            return 2

    embedder = EmbeddingService(settings, model_factory=lambda *args, **kwargs: WrongModel())

    with pytest.raises(RuntimeError, match="dimension must be 384"):
        embedder.encode_query("consulta")
