from __future__ import annotations


def test_answer_endpoint_returns_frozen_grounded_shape(authenticated_client, text_pdf):
    upload = authenticated_client.post(
        "/internal/v1/documents",
        files={"file": ("guia.pdf", text_pdf.read_bytes(), "application/pdf")},
    )
    assert upload.status_code == 201

    response = authenticated_client.post(
        "/internal/v1/answers",
        json={
            "question": "¿Cómo reparto la proteína?",
            "userContext": "Objetivo: mantener peso",
            "history": [{"role": "user", "content": "Quiero cuidar mi alimentación"}],
            "topK": 5,
        },
    )

    assert response.status_code == 200
    body = response.json()
    assert body["groundingStatus"] == "GROUNDED"
    assert body["answer"].endswith("[S1]")
    assert body["traceId"] == "1a42f2ca-1ea4-4b35-a78f-75927880c78c"
    assert body["promptVersion"] == "rag-answer-v1"
    assert body["model"] == "llama-3.3-70b-versatile"
    assert body["latencyMs"] >= 0
    assert body["citations"][0]["documentId"] == upload.json()["id"]
    assert body["citations"][0]["sourceId"] == "S1"
    assert len(body["citations"][0]["snippet"]) <= 280


def test_answer_endpoint_abstains_without_documents(authenticated_client):
    response = authenticated_client.post(
        "/internal/v1/answers",
        json={"question": "¿Cuánta proteína?", "topK": 5},
    )

    assert response.status_code == 200
    assert response.json()["answer"] is None
    assert response.json()["groundingStatus"] == "NO_DOCUMENTS"
    assert response.json()["citations"] == []
    assert response.json()["model"] is None


def test_answer_endpoint_rejects_non_contract_top_k(authenticated_client):
    response = authenticated_client.post(
        "/internal/v1/answers",
        json={"question": "¿Cuánta proteína?", "topK": 4},
    )

    assert response.status_code == 422


def test_answer_endpoint_rejects_user_identity_in_body(authenticated_client):
    response = authenticated_client.post(
        "/internal/v1/answers",
        json={"question": "¿Cuánta proteína?", "topK": 5, "userId": 999},
    )

    assert response.status_code == 422
