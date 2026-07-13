from __future__ import annotations


def test_healthz_is_public(client):
    response = client.get("/healthz")

    assert response.status_code == 200
    assert response.json() == {"status": "ok"}


def test_readyz_reports_unavailable_dependencies(client):
    response = client.get("/readyz")

    assert response.status_code == 503
    assert response.json()["code"] == "DATABASE_UNAVAILABLE"


def test_internal_route_rejects_wrong_token(client):
    response = client.get(
        "/internal/v1/documents",
        headers={
            "X-Internal-Token": "wrong",
            "X-User-Id": "7",
            "X-Request-Id": "1a42f2ca-1ea4-4b35-a78f-75927880c78c",
        },
    )

    assert response.status_code == 401
    assert response.json()["code"] == "INVALID_INTERNAL_TOKEN"


def test_internal_route_rejects_non_positive_user(client):
    response = client.get(
        "/internal/v1/documents",
        headers={
            "X-Internal-Token": "test-internal-token-32-characters",
            "X-User-Id": "0",
            "X-Request-Id": "1a42f2ca-1ea4-4b35-a78f-75927880c78c",
        },
    )

    assert response.status_code == 400
    assert response.json()["code"] == "INVALID_USER_HEADER"


def test_internal_route_rejects_invalid_request_id(client, auth_headers):
    auth_headers["X-Request-Id"] = "not-a-uuid"

    response = client.get("/internal/v1/documents", headers=auth_headers)

    assert response.status_code == 400
    assert response.json()["code"] == "INVALID_REQUEST_HEADER"
