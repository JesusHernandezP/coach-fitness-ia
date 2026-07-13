from __future__ import annotations

import os
from collections.abc import Iterator
from pathlib import Path

import psycopg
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


@pytest.fixture
def text_pdf() -> Path:
    return Path(__file__).parent / "fixtures" / "text-guide.pdf"


@pytest.fixture
def scanned_pdf() -> Path:
    return Path(__file__).parent / "fixtures" / "scanned-guide.pdf"


@pytest.fixture(scope="session")
def test_database_url() -> str:
    return os.environ["RAG_DATABASE_URL"]


@pytest.fixture(scope="session")
def migrated_database(test_database_url: str) -> Iterator[None]:
    from alembic import command
    from alembic.config import Config

    config = Config(str(Path(__file__).parents[1] / "alembic.ini"))
    config.set_main_option("sqlalchemy.url", test_database_url)
    command.upgrade(config, "head")
    yield


@pytest.fixture
def db_connection(migrated_database: None, test_database_url: str):
    with psycopg.connect(test_database_url, autocommit=True) as connection:
        connection.execute("TRUNCATE rag.chunks, rag.documents CASCADE")
        yield connection
        connection.execute("TRUNCATE rag.chunks, rag.documents CASCADE")
