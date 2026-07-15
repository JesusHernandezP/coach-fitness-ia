from __future__ import annotations

from collections.abc import AsyncIterator
from contextlib import asynccontextmanager

from fastapi import FastAPI
from fastapi.exceptions import RequestValidationError

from app.config import Settings, get_settings
from app.db import Database
from app.embeddings import EmbeddingService
from app.errors import (
    RagHttpError,
    rag_http_error_handler,
    request_validation_error_handler,
)
from app.framework_generation import FrameworkGenerationService, build_framework_chain
from app.framework_retrieval import FrameworkRetrievalService
from app.framework_service import FrameworkAnswerService
from app.generation import GenerationService, GroqGenerationProvider
from app.repository import RagRepository
from app.retrieval import RetrievalService
from app.routes import answers, documents, health, search
from app.services import AnswerService, DocumentService


def runtime_lifespan(settings: Settings):
    @asynccontextmanager
    async def lifespan(application: FastAPI) -> AsyncIterator[None]:
        database = Database(settings.database_url)
        try:
            database.open()
            embeddings = EmbeddingService(settings)
            repository = RagRepository(
                database.pool,
                embedding_model=f"{settings.embedding_model}@{settings.embedding_revision}",
            )
            application.state.database = database
            application.state.embeddings = embeddings
            application.state.repository = repository
            application.state.document_service = DocumentService(
                settings,
                repository,
                embeddings,
            )
            application.state.retrieval_service = RetrievalService(
                settings,
                repository,
                embeddings,
            )
            application.state.generation_service = GenerationService(
                GroqGenerationProvider(settings)
            )
            framework_chain = build_framework_chain(application.state.generation_service)
            application.state.framework_retrieval_service = FrameworkRetrievalService(
                application.state.retrieval_service
            )
            application.state.framework_generation_service = FrameworkGenerationService(
                framework_chain
            )
            application.state.framework_answer_service = FrameworkAnswerService(
                settings,
                application.state.framework_retrieval_service,
                application.state.framework_generation_service,
            )
            application.state.answer_service = AnswerService(
                settings,
                application.state.retrieval_service,
                application.state.generation_service,
                framework_service=application.state.framework_answer_service,
            )
            yield
        finally:
            database.close()

    return lifespan


def create_app(
    settings: Settings | None = None,
    *,
    initialize_dependencies: bool = False,
) -> FastAPI:
    resolved_settings = settings or get_settings()
    lifespan = runtime_lifespan(resolved_settings) if initialize_dependencies else None
    application = FastAPI(
        title="Fitness AI Coach RAG",
        version="1.0.0",
        lifespan=lifespan,
    )
    application.state.settings = resolved_settings
    application.include_router(health.router)
    application.include_router(documents.router)
    application.include_router(search.router)
    application.include_router(answers.router)
    application.add_exception_handler(RagHttpError, rag_http_error_handler)
    application.add_exception_handler(
        RequestValidationError,
        request_validation_error_handler,
    )
    return application


app = create_app(initialize_dependencies=True)
