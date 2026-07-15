from __future__ import annotations

import pytest

from app.chunking import chunk_pages
from app.schemas import PageText


def test_chunks_never_cross_page():
    chunks = chunk_pages(
        [PageText(1, "A " * 900, False), PageText(2, "B " * 900, False)],
        max_chars=1200,
        overlap_chars=200,
    )

    assert all(len(chunk.content) <= 1200 for chunk in chunks)
    assert {chunk.page_number for chunk in chunks} == {1, 2}
    assert all(not ("A" in chunk.content and "B" in chunk.content) for chunk in chunks)


def test_chunk_indexes_are_global_and_deterministic():
    pages = [PageText(4, "Uno. Dos. Tres.", False), PageText(7, "Cuatro.", False)]

    first = chunk_pages(pages, max_chars=10, overlap_chars=2)
    second = chunk_pages(pages, max_chars=10, overlap_chars=2)

    assert first == second
    assert [chunk.chunk_index for chunk in first] == list(range(len(first)))
    assert [chunk.page_number for chunk in first][-1] == 7
    assert all(chunk.content.strip() for chunk in first)


@pytest.mark.parametrize(
    ("max_chars", "overlap_chars"),
    [(0, 0), (10, -1), (10, 10), (10, 11)],
)
def test_invalid_chunk_limits_are_rejected(max_chars, overlap_chars):
    with pytest.raises(ValueError, match="invalid chunk limits"):
        chunk_pages([], max_chars=max_chars, overlap_chars=overlap_chars)
