from __future__ import annotations

from pathlib import Path

from alembic import command
from alembic.config import Config


def test_migration_creates_owned_schema(db_connection):
    assert db_connection.execute("SELECT to_regclass('rag.documents')").fetchone()[0]
    assert db_connection.execute("SELECT to_regclass('rag.chunks')").fetchone()[0]
    dimensions = db_connection.execute(
        "SELECT atttypmod FROM pg_attribute "
        "WHERE attrelid='rag.chunks'::regclass AND attname='embedding'"
    ).fetchone()[0]
    assert dimensions == 384


def test_downgrade_never_removes_vector_extension(test_database_url):
    config = Config(str(Path(__file__).parents[2] / "alembic.ini"))
    config.set_main_option("sqlalchemy.url", test_database_url)

    command.downgrade(config, "base")
    try:
        import psycopg

        with psycopg.connect(test_database_url) as connection:
            installed = connection.execute(
                "SELECT EXISTS (SELECT 1 FROM pg_extension WHERE extname='vector')"
            ).fetchone()[0]
        assert installed is True
    finally:
        command.upgrade(config, "head")
