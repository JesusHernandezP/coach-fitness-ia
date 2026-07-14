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
from app.framework_generation import FrameworkGenerationService
from app.framework_retrieval import FrameworkRetrievalService
from app.framework_service import FrameworkAnswerService
from app.generation import GenerationService, GroqGenerationProvider
from app.repository import RagRepository
from app.retrieval import RetrievalService
from app.routes import answers, documents, health, search
from app.services import AnswerService, DocumentService


def runtime_lifespan(settings: Settings):
    class _FrameworkChainAdapter:
        def __init__(self, generation_service: GenerationService) -> None:
            self.generation_service = generation_service

        def invoke(self, payload):
            from app.schemas import HistoryMessage

            hits = []
            for source in payload.get("sources", []):
                from uuid import UUID
                from app.schemas import SearchHit

                hits.append(
                    SearchHit(
                        chunk_id=source["chunk_id"],
                        document_id=UUID(str(source["document_id"])),
                        file_name=source["file_name"],
                        page=source["page"],
                        content=source["content"],
                        rrf_score=source.get("score", 0.0),
                    )
                )
            history = [
                message
                if isinstance(message, HistoryMessage)
                else HistoryMessage.model_validate(message)
                for message in payload.get("history", [])
            ]
            result = self.generation_service.generate(
                question=payload["question"],
                hits=hits,
                user_context=payload.get("user_context", ""),
                history=history,
            )
            citation_ids = [source_id for source_id, _ in result.sources]
            return {"answer": result.answer, "citation_ids": citation_ids}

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
            framework_chain = _FrameworkChainAdapter(application.state.generation_service)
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
