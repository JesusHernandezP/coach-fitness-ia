from __future__ import annotations

import os

import pytest
from fastapi.testclient import TestClient

os.environ.setdefault(
    "RAG_DATABASE_URL", "postgresql://postgres:testpass@postgres:5432/fitnesscoach_test"
)
os.environ.setdefault("RAG_INTERNAL_TOKEN", "test-internal-token-32-characters")
os.environ.setdefault("GROQ_API_KEY", "test-not-called")


@pytest.fixture
def settings():
    from app.config import Settings

    return Settings()


@pytest.fixture
def client(settings):
    from app.main import create_app

    with TestClient(create_app(settings)) as test_client:
        yield test_client


@pytest.fixture
def auth_headers() -> dict[str, str]:
    return {
        "X-Internal-Token": "test-internal-token-32-characters",
        "X-User-Id": "7",
        "X-Request-Id": "1a42f2ca-1ea4-4b35-a78f-75927880c78c",
    }
