from __future__ import annotations

from io import BytesIO

from fastapi import UploadFile

from app.errors import RagHttpError
from app.schemas import ChunkDraft, PageText


def test_successful_ingestion_returns_durable_metadata(
    authenticated_client,
    auth_headers,
    db_connection,
    monkeypatch,
):
    from app.routes import documents as document_routes

    def fake_extract_pages(*_args, **_kwargs):
        return [
            PageText(page_number=1, text="Plan semanal con proteínas.", used_ocr=False),
            PageText(page_number=2, text="Receta escaneada con equivalencias.", used_ocr=True),
        ]

    monkeypatch.setattr("app.services.extract_pages", fake_extract_pages)

    response = authenticated_client.post(
        "/internal/v1/documents",
        files={"file": ("guia.pdf", b"%PDF-1.4\nfake", "application/pdf")},
        headers=auth_headers,
    )

    assert response.status_code == 201
    assert response.json() == {
        "id": response.json()["id"],
        "fileName": "guia.pdf",
        "status": "READY",
        "pageCount": 2,
        "ocrPageCount": 1,
        "chunkCount": 2,
        "createdAt": response.json()["createdAt"],
        "metadata": {
            "pages": 2,
            "hasOcr": True,
            "chunks": 2,
            "documentVersion": 1,
        },
    }

    row = db_connection.execute(
        """
        SELECT page_count, ocr_page_count, chunk_count, version
        FROM rag.documents
        WHERE original_filename = 'guia.pdf'
        """
    ).fetchone()
    assert row == (2, 1, 2, 1)


def test_failed_ingestion_returns_stable_error_code_and_no_active_chunks(
    authenticated_client,
    auth_headers,
    db_connection,
    monkeypatch,
):
    def fake_extract_pages(*_args, **_kwargs):
        raise RagHttpError(422, "DOCUMENT_TEXT_EXTRACTION_FAILED", "No se pudo extraer texto")

    monkeypatch.setattr("app.services.extract_pages", fake_extract_pages)

    response = authenticated_client.post(
        "/internal/v1/documents",
        files={"file": ("vacio.pdf", b"%PDF-1.4\nfake", "application/pdf")},
        headers=auth_headers,
    )

    assert response.status_code == 422
    assert response.json()["code"] == "DOCUMENT_TEXT_EXTRACTION_FAILED"

    counts = db_connection.execute(
        """
        SELECT
            (SELECT count(*) FROM rag.documents WHERE status = 'READY') AS ready_documents,
            (SELECT count(*) FROM rag.chunks) AS chunks
        """
    ).fetchone()
    assert counts == (0, 0)
