from fastapi import FastAPI

from app.config import Settings, get_settings
from app.errors import RagHttpError, rag_http_error_handler
from app.routes import documents, health


def create_app(settings: Settings | None = None) -> FastAPI:
    application = FastAPI(title="Fitness AI Coach RAG", version="1.0.0")
    application.state.settings = settings or get_settings()
    application.include_router(health.router)
    application.include_router(documents.router)
    application.add_exception_handler(RagHttpError, rag_http_error_handler)
    return application


app = create_app()
