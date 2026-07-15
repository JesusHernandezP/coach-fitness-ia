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


class FakeEmbeddingService:
    def assert_ready(self) -> None:
        return None

    def encode_passages(self, texts: list[str]) -> list[list[float]]:
        return [[1.0] + [0.0] * 383 for _ in texts]

    def encode_query(self, _text: str) -> list[float]:
        return [1.0] + [0.0] * 383


class FakeGenerationService:
    def __init__(self) -> None:
        self.call_count = 0

    def generate(self, question, hits, user_context="", history=None):
        from app.schemas import GenerationResult

        self.call_count += 1
        if not hits:
            return GenerationResult(None, [])
        return GenerationResult(
            "Respuesta respaldada por la guía [S1]",
            [("S1", hits[0])],
        )


@pytest.fixture
def authenticated_client(
    settings,
    auth_headers,
    db_connection,
    test_database_url,
):
    from app.db import Database
    from app.main import create_app
    from app.repository import RagRepository
    from app.retrieval import RetrievalService
    from app.services import AnswerService, DocumentService

    database = Database(test_database_url)
    database.open()
    embeddings = FakeEmbeddingService()
    repository = RagRepository(database.pool, embedding_model="test-model@revision")
    application = create_app(settings)
    application.state.database = database
    application.state.embeddings = embeddings
    application.state.repository = repository
    application.state.document_service = DocumentService(settings, repository, embeddings)
    application.state.retrieval_service = RetrievalService(settings, repository, embeddings)
    generation = FakeGenerationService()
    application.state.generation_service = generation
    application.state.answer_service = AnswerService(
        settings,
        application.state.retrieval_service,
        generation,
    )
    try:
        with TestClient(application, headers=auth_headers) as test_client:
            yield test_client
    finally:
        database.close()


@pytest.fixture
def rag_repository(db_connection, test_database_url):
    from app.db import Database
    from app.repository import RagRepository

    database = Database(test_database_url)
    database.open()
    try:
        yield RagRepository(database.pool, embedding_model="test-model@revision")
    finally:
        database.close()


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
