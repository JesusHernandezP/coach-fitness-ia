from __future__ import annotations

from pathlib import Path

import pytest


def test_document_upload_is_idempotent(authenticated_client, text_pdf):
    files = {"file": ("guia.pdf", text_pdf.read_bytes(), "application/pdf")}

    first = authenticated_client.post("/internal/v1/documents", files=files)
    second = authenticated_client.post("/internal/v1/documents", files=files)

    assert first.status_code == 201
    assert second.status_code == 200
    assert second.json()["id"] == first.json()["id"]
    listed = authenticated_client.get("/internal/v1/documents")
    assert listed.status_code == 200
    assert [item["id"] for item in listed.json()] == [first.json()["id"]]


@pytest.mark.parametrize(
    ("file_name", "content", "content_type"),
    [
        ("guide.txt", b"%PDF-example", "text/plain"),
        ("guide.pdf", b"not-a-pdf", "application/pdf"),
    ],
)
def test_invalid_pdf_is_rejected(
    authenticated_client,
    file_name,
    content,
    content_type,
):
    response = authenticated_client.post(
        "/internal/v1/documents",
        files={"file": (file_name, content, content_type)},
    )

    assert response.status_code == 400
    assert response.json()["code"] == "INVALID_PDF"


def test_file_larger_than_configured_limit_is_rejected(authenticated_client, settings):
    settings.max_file_bytes = 32

    response = authenticated_client.post(
        "/internal/v1/documents",
        files={"file": ("guide.pdf", b"%PDF-" + b"x" * 64, "application/pdf")},
    )

    assert response.status_code == 413
    assert response.json()["code"] == "FILE_TOO_LARGE"


def test_pdf_over_page_limit_is_rejected(authenticated_client, settings, text_pdf):
    settings.max_pages = 1

    response = authenticated_client.post(
        "/internal/v1/documents",
        files={"file": ("guide.pdf", text_pdf.read_bytes(), "application/pdf")},
    )

    assert response.status_code == 422
    assert response.json()["code"] == "PAGE_LIMIT_EXCEEDED"


def test_temporary_directory_is_removed_when_extraction_fails(
    authenticated_client,
    text_pdf,
    monkeypatch,
):
    from app import services

    captured_path: list[Path] = []

    def fail_extraction(path: Path, _max_pages: int):
        captured_path.append(path)
        assert path.is_file()
        raise RuntimeError("synthetic extraction failure")

    monkeypatch.setattr(services, "extract_pages", fail_extraction)

    with pytest.raises(RuntimeError, match="synthetic extraction failure"):
        authenticated_client.post(
            "/internal/v1/documents",
            files={"file": ("guide.pdf", text_pdf.read_bytes(), "application/pdf")},
        )

    assert captured_path
    assert not captured_path[0].parent.exists()
