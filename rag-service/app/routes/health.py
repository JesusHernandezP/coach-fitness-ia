from fastapi import APIRouter, Request

from app.errors import RagHttpError

router = APIRouter(tags=["health"])


@router.get("/healthz")
def healthz() -> dict[str, str]:
    return {"status": "ok"}


@router.get("/readyz")
def readyz(request: Request) -> dict[str, str]:
    database = getattr(request.app.state, "database", None)
    if database is None:
        raise RagHttpError(503, "DATABASE_UNAVAILABLE", "Base de datos no disponible")
    try:
        database.assert_ready()
    except RagHttpError:
        raise
    except Exception as error:
        raise RagHttpError(503, "DATABASE_UNAVAILABLE", "Base de datos no disponible") from error

    embeddings = getattr(request.app.state, "embeddings", None)
    if embeddings is None:
        raise RagHttpError(503, "MODEL_UNAVAILABLE", "Modelo de embeddings no disponible")
    try:
        embeddings.assert_ready()
    except Exception as error:
        raise RagHttpError(
            503, "MODEL_UNAVAILABLE", "Modelo de embeddings no disponible"
        ) from error
    return {"status": "ready"}
