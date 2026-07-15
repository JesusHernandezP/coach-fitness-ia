from __future__ import annotations

from uuid import UUID

import pytest

from evals.run_smoke import (
    EvaluationAnswer,
    EvaluationHit,
    EvaluationSearch,
    GoldenCase,
    enforce_thresholds,
    evaluate,
    load_cases,
)

_DOCUMENT_ID = UUID("5d7a9fa4-bef7-4f7e-a88c-c5209862c942")


class EvaluationClientStub:
    def search(self, question: str, top_k: int) -> EvaluationSearch:
        if "teléfono" in question:
            return EvaluationSearch("NO_EVIDENCE", [], 5)
        page = 2 if "proteína" in question else 3
        return EvaluationSearch(
            "GROUNDED",
            [EvaluationHit(_DOCUMENT_ID, page, page)],
            10,
        )

    def answer(self, question: str) -> EvaluationAnswer:
        page = 2 if "proteína" in question else 3
        return EvaluationAnswer(
            "GROUNDED",
            [EvaluationHit(_DOCUMENT_ID, page, page)],
        )


@pytest.fixture
def cases():
    return [
        GoldenCase("proteína", [2], True),
        GoldenCase("hidratación", [3], True),
        GoldenCase("teléfono", [], False),
    ]


def test_retrieval_only_metrics_are_deterministic(cases):
    metrics = evaluate(EvaluationClientStub(), cases, mode="retrieval-only")

    assert metrics == {
        "page_hit_at_3": 1.0,
        "valid_citation_rate": 1.0,
        "abstention_rate": 1.0,
        "mean_latency_ms": 10.0,
    }


def test_live_metrics_validate_citation_pages(cases):
    metrics = evaluate(EvaluationClientStub(), cases, mode="live")

    assert metrics["valid_citation_rate"] == 1.0


@pytest.mark.parametrize(
    ("metric", "value", "message"),
    [
        ("page_hit_at_3", 0.79, "page_hit_at_3 below 0.80"),
        ("valid_citation_rate", 0.99, "valid_citation_rate below 1.00"),
        ("abstention_rate", 0.99, "abstention_rate below 1.00"),
    ],
)
def test_thresholds_fail_closed(metric, value, message):
    metrics = {
        "page_hit_at_3": 1.0,
        "valid_citation_rate": 1.0,
        "abstention_rate": 1.0,
        "mean_latency_ms": 10.0,
    }
    metrics[metric] = value

    with pytest.raises(SystemExit, match=message):
        enforce_thresholds(metrics)


def test_golden_corpus_has_five_frozen_cases():
    loaded = load_cases()

    assert len(loaded) == 5
    assert loaded[-1] == GoldenCase(
        "¿Cuál es el teléfono del autor?",
        [],
        False,
    )


def test_smoke_eval_accepts_framework_engine():
    from evals.run_smoke import build_argument_parser

    parser = build_argument_parser()
    args = parser.parse_args(["--mode", "retrieval-only", "--engine", "framework"])

    assert args.engine == "framework"
