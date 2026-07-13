from __future__ import annotations

import pytest

from app.errors import RagHttpError
from app.pdf_ingest import extract_pages, normalize_text


def test_text_pdf_preserves_one_based_pages(text_pdf):
    pages = extract_pages(text_pdf, max_pages=50)

    assert [page.page_number for page in pages] == [1, 2]
    assert "proteína" in pages[1].text.lower()
    assert all(not page.used_ocr for page in pages)


@pytest.mark.ocr
def test_scanned_page_uses_ocr(scanned_pdf):
    pages = extract_pages(scanned_pdf, max_pages=50)

    assert pages[0].used_ocr is True
    assert "hidratación" in pages[0].text.lower()


def test_pdf_over_page_limit_is_rejected(text_pdf):
    with pytest.raises(RagHttpError) as error:
        extract_pages(text_pdf, max_pages=1)

    assert error.value.status == 422
    assert error.value.code == "PAGE_LIMIT_EXCEEDED"


def test_normalize_text_preserves_paragraphs_and_removes_nul():
    raw = "Primera\r\nlinea\x00  con   espacios\r\n\r\nSegundo párrafo"

    assert normalize_text(raw) == "Primera\nlinea con espacios\n\nSegundo párrafo"
