from __future__ import annotations

import re

from app.schemas import ChunkDraft, PageText

_BOUNDARY = re.compile(r"\n\n+|(?<=[.!?])\s+")


def chunk_pages(
    pages: list[PageText],
    max_chars: int = 1200,
    overlap_chars: int = 200,
) -> list[ChunkDraft]:
    if max_chars <= 0 or overlap_chars < 0 or overlap_chars >= max_chars:
        raise ValueError("invalid chunk limits")

    chunks: list[ChunkDraft] = []
    chunk_index = 0
    for page in pages:
        text = page.text.strip()
        start = 0
        while start < len(text):
            end = _choose_end(text, start, max_chars)
            content = text[start:end].strip()
            if content:
                chunks.append(ChunkDraft(page.page_number, chunk_index, content))
                chunk_index += 1
            if end >= len(text):
                break
            start = _next_start(text, start, end, overlap_chars)
    return chunks


def _choose_end(text: str, start: int, max_chars: int) -> int:
    hard_end = min(start + max_chars, len(text))
    if hard_end >= len(text):
        return hard_end

    offsets = [match.end() for match in _BOUNDARY.finditer(text[start:hard_end])]
    useful_offsets = [offset for offset in offsets if offset >= max_chars // 2]
    if useful_offsets:
        return start + useful_offsets[-1]

    space = text.rfind(" ", start + max_chars // 2, hard_end)
    return space if space > start else hard_end


def _next_start(text: str, start: int, end: int, overlap_chars: int) -> int:
    overlap_start = max(start + 1, end - overlap_chars)
    next_space = text.find(" ", overlap_start, end)
    return next_space + 1 if next_space >= 0 else overlap_start
