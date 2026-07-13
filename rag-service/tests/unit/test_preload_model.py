from __future__ import annotations


def test_preload_model_uses_pinned_revision():
    from scripts.preload_model import preload_model

    calls: list[tuple[str, str, bool]] = []

    def factory(model_name: str, *, revision: str, local_files_only: bool):
        calls.append((model_name, revision, local_files_only))
        return object()

    preload_model(
        "intfloat/multilingual-e5-small",
        "614241f622f53c4eeff9890bdc4f31cfecc418b3",
        factory=factory,
    )

    assert calls == [
        (
            "intfloat/multilingual-e5-small",
            "614241f622f53c4eeff9890bdc4f31cfecc418b3",
            False,
        )
    ]
