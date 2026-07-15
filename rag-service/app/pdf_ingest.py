from __future__ import annotations

import re
from pathlib import Path

import pypdfium2 as pdfium
import pytesseract

from app.errors import RagHttpError
from app.schemas import PageText

_HORIZONTAL_SPACE = re.compile(r"[^\S\n]+")
_EXCESS_BLANK_LINES = re.compile(r"\n{3,}")
_OCR_SCALE = 300 / 72


def normalize_text(raw_text: str) -> str:
    normalized = raw_text.replace("\x00", "").replace("\r\n", "\n").replace("\r", "\n")
    lines = [_HORIZONTAL_SPACE.sub(" ", line).strip() for line in normalized.split("\n")]
    return _EXCESS_BLANK_LINES.sub("\n\n", "\n".join(lines)).strip()


def alphanumeric_count(text: str) -> int:
    return sum(character.isalnum() for character in text)


def extract_pages(path: Path, max_pages: int) -> list[PageText]:
    try:
        document = pdfium.PdfDocument(path)
    except pdfium.PdfiumError as error:
        raise RagHttpError(400, "INVALID_PDF", "El archivo no es un PDF válido") from error

    try:
        if len(document) == 0 or len(document) > max_pages:
            raise RagHttpError(
                422,
                "PAGE_LIMIT_EXCEEDED",
                "PDF fuera del límite de páginas",
            )

        pages = [_extract_page(document[index], index + 1) for index in range(len(document))]
        if not any(alphanumeric_count(page.text) >= 40 for page in pages):
            raise RagHttpError(
                422,
                "NO_EXTRACTABLE_TEXT",
                "No se pudo extraer texto",
            )
        return pages
    finally:
        document.close()


def _extract_page(page: pdfium.PdfPage, page_number: int) -> PageText:
    try:
        text_page = page.get_textpage()
        try:
            text = normalize_text(text_page.get_text_range())
        finally:
            text_page.close()

        used_ocr = alphanumeric_count(text) < 40
        if used_ocr:
            text = _ocr_page(page)
        return PageText(page_number, text, used_ocr)
    finally:
        page.close()


def _ocr_page(page: pdfium.PdfPage) -> str:
    bitmap = page.render(scale=_OCR_SCALE)
    try:
        image = bitmap.to_pil()
        try:
            return normalize_text(pytesseract.image_to_string(image, lang="spa+eng"))
        finally:
            image.close()
    finally:
        bitmap.close()
