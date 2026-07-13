from __future__ import annotations

import pytest

from app.retrieval import evidence_status, reciprocal_rank_fusion


def test_rrf_fuses_vector_and_lexical_ranks():
    fused = reciprocal_rank_fusion(vector_ids=[10, 20], lexical_ids=[20, 30], k=60)

    assert [item.chunk_id for item in fused] == [20, 10, 30]
    assert fused[0].score == pytest.approx(1 / 62 + 1 / 61)


def test_rrf_breaks_equal_scores_by_chunk_id():
    fused = reciprocal_rank_fusion(vector_ids=[20], lexical_ids=[10], k=60)

    assert [item.chunk_id for item in fused] == [10, 20]


def test_no_documents_abstains_before_similarity_gate():
    status = evidence_status(
        document_count=0,
        lexical_hits=2,
        max_similarity=0.99,
        minimum=0.78,
    )

    assert status == "NO_DOCUMENTS"


def test_low_vector_without_lexical_hit_abstains():
    status = evidence_status(
        document_count=1,
        lexical_hits=0,
        max_similarity=0.77,
        minimum=0.78,
    )

    assert status == "NO_EVIDENCE"


def test_lexical_hit_survives_low_vector_similarity():
    status = evidence_status(
        document_count=1,
        lexical_hits=1,
        max_similarity=0.70,
        minimum=0.78,
    )

    assert status == "GROUNDED"


def test_similarity_at_threshold_is_grounded():
    status = evidence_status(
        document_count=1,
        lexical_hits=0,
        max_similarity=0.78,
        minimum=0.78,
    )

    assert status == "GROUNDED"
