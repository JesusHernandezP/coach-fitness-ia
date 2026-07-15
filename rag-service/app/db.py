from __future__ import annotations

from pgvector.psycopg import register_vector
from psycopg_pool import ConnectionPool

from app.errors import RagHttpError


class Database:
    def __init__(self, dsn: str) -> None:
        self.pool = ConnectionPool(
            conninfo=dsn,
            min_size=1,
            max_size=5,
            configure=register_vector,
            open=False,
        )

    def open(self) -> None:
        self.pool.open(wait=True)

    def close(self) -> None:
        self.pool.close()

    def assert_ready(self) -> None:
        with self.pool.connection() as connection:
            connection.execute("SELECT 1").fetchone()
            has_vector = connection.execute(
                "SELECT EXISTS (SELECT 1 FROM pg_extension WHERE extname='vector')"
            ).fetchone()[0]
        if not has_vector:
            raise RagHttpError(503, "DATABASE_UNAVAILABLE", "Extensión vector no disponible")
