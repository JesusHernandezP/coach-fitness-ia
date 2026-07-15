from __future__ import annotations

import argparse
import json
import statistics
import time
from dataclasses import dataclass
from pathlib import Path
from typing import TYPE_CHECKING, Protocol
from uuid import UUID, uuid4

from starlette.datastructures import Headers
from starlette.datastructures import UploadFile

from app.config import Settings

if TYPE_CHECKING:
    from app.db import Database
    from app.retrieval import RetrievalService
    from app.services import AnswerService

_EVAL_DIRECTORY = Path(__file__).parent
_GOLDEN_PATH = _EVAL_DIRECTORY / "golden.jsonl"
_GUIDE_PATH = _EVAL_DIRECTORY / "fitness-guide.pdf"
_RESULT_PATH = _EVAL_DIRECTORY / "results" / "latest.json"
_RESERVED_USER_ID = 9_000_034


@dataclass(frozen=True)
class GoldenCase:
    question: str
    expected_pages: list[int]
    answerable: bool


@dataclass(frozen=True)
class EvaluationHit:
    document_id: UUID
    chunk_id: int
    page: int


@dataclass(frozen=True)
class EvaluationSearch:
    status: str
    hits: list[EvaluationHit]
    latency_ms: int


@dataclass(frozen=True)
class EvaluationAnswer:
    grounding_status: str
    citations: list[EvaluationHit]


class EvaluationClient(Protocol):
    def search(self, question: str, top_k: int) -> EvaluationSearch: ...

    def answer(self, question: str) -> EvaluationAnswer: ...


def load_cases(path: Path = _GOLDEN_PATH) -> list[GoldenCase]:
    return [
        GoldenCase(
            question=payload["question"],
            expected_pages=payload["expected_pages"],
            answerable=payload["answerable"],
        )
        for line in path.read_text(encoding="utf-8").splitlines()
        if (payload := json.loads(line))
    ]


def evaluate(
    client: EvaluationClient,
    cases: list[GoldenCase],
    mode: str,
) -> dict[str, float]:
    if mode not in {"retrieval-only", "live"}:
        raise ValueError("mode must be retrieval-only or live")
    answerable = [case for case in cases if case.answerable]
    abstentions = [case for case in cases if not case.answerable]
    if not answerable or not abstentions:
        raise ValueError("evaluation requires answerable and unanswerable cases")

    page_hits = 0
    valid_citations = 0
    latencies: list[int] = []
    for case in answerable:
        search = client.search(case.question, top_k=3)
        latencies.append(search.latency_ms)
        page_hits += int(any(hit.page in case.expected_pages for hit in search.hits))
        if mode == "live":
            answer = client.answer(case.question)
            valid_citations += int(
                answer.grounding_status == "GROUNDED"
                and bool(answer.citations)
                and all(citation.page in case.expected_pages for citation in answer.citations)
            )
        else:
            valid_citations += int(
                bool(search.hits)
                and all(
                    hit.document_id and hit.chunk_id > 0 and hit.page > 0 for hit in search.hits
                )
            )

    abstained = sum(
        client.search(case.question, top_k=3).status == "NO_EVIDENCE" for case in abstentions
    )
    return {
        "page_hit_at_3": page_hits / len(answerable),
        "valid_citation_rate": valid_citations / len(answerable),
        "abstention_rate": abstained / len(abstentions),
        "mean_latency_ms": statistics.fmean(latencies),
    }


def enforce_thresholds(metrics: dict[str, float]) -> None:
    if metrics["page_hit_at_3"] < 0.80:
        raise SystemExit("page_hit_at_3 below 0.80")
    if metrics["valid_citation_rate"] < 1.00:
        raise SystemExit("valid_citation_rate below 1.00")
    if metrics["abstention_rate"] < 1.00:
        raise SystemExit("abstention_rate below 1.00")


class LocalEvaluationClient:
    def __init__(
        self,
        retrieval: RetrievalService,
        answer_service: AnswerService | None,
        engine: str,
    ) -> None:
        self.retrieval = retrieval
        self.answer_service = answer_service
        self.engine = engine

    def search(self, question: str, top_k: int) -> EvaluationSearch:
        started = time.monotonic_ns()
        result = self.retrieval.retrieve(_RESERVED_USER_ID, question, top_k)
        return EvaluationSearch(
            status=result.status,
            hits=[EvaluationHit(hit.document_id, hit.chunk_id, hit.page) for hit in result.hits],
            latency_ms=(time.monotonic_ns() - started) // 1_000_000,
        )

    def answer(self, question: str) -> EvaluationAnswer:
        from app.schemas import AnswerRequest

        if self.answer_service is None:
            raise RuntimeError("live answer service is not configured")
        response = self.answer_service.answer(
            _RESERVED_USER_ID,
            uuid4(),
            AnswerRequest(question=question, ragEngine=self.engine),
        )
        return EvaluationAnswer(
            grounding_status=response.grounding_status,
            citations=[
                EvaluationHit(citation.document_id, citation.chunk_id, citation.page)
                for citation in response.citations
            ],
        )


def build_local_client(
    settings: Settings,
    mode: str,
    engine: str,
) -> tuple[LocalEvaluationClient, Database]:
    from app.db import Database
    from app.embeddings import EmbeddingService
    from app.generation import GenerationService, GroqGenerationProvider
    from app.framework_generation import FrameworkGenerationService
    from app.framework_retrieval import FrameworkRetrievalService
    from app.framework_service import FrameworkAnswerService
    from app.repository import RagRepository
    from app.retrieval import RetrievalService
    from app.schemas import AnswerRequest
    from app.services import AnswerService, DocumentService

    database = Database(settings.database_url)
    try:
        database.open()
        database.assert_ready()
        embeddings = EmbeddingService(settings)
        embeddings.assert_ready()
        repository = RagRepository(
            database.pool,
            embedding_model=f"{settings.embedding_model}@{settings.embedding_revision}",
        )
        with database.pool.connection() as connection, connection.transaction():
            connection.execute(
                "DELETE FROM rag.documents WHERE user_id = %(user_id)s",
                {"user_id": _RESERVED_USER_ID},
            )
        with _GUIDE_PATH.open("rb") as source:
            upload = UploadFile(
                source,
                filename=_GUIDE_PATH.name,
                headers=Headers({"content-type": "application/pdf"}),
            )
            DocumentService(settings, repository, embeddings).ingest(
                _RESERVED_USER_ID,
                upload,
            )

        retrieval = RetrievalService(settings, repository, embeddings)
        answer_service = None
        if mode == "live":
            generation = GenerationService(GroqGenerationProvider(settings))

            class FrameworkChainAdapter:
                def invoke(self, payload):
                    hits = [
                        SearchHit(
                            chunk_id=source["chunk_id"],
                            document_id=UUID(source["document_id"]),
                            file_name=source["file_name"],
                            page=source["page"],
                            content=source["content"],
                            rrf_score=source["score"],
                        )
                        for source in payload["sources"]
                    ]
                    result = generation.generate(
                        payload["question"],
                        hits,
                        payload["user_context"],
                        payload["history"],
                    )
                    return {
                        "answer": result.answer,
                        "citation_ids": [source_id for source_id, _ in result.sources],
                    }

            from app.schemas import SearchHit

            framework_retrieval = FrameworkRetrievalService(retrieval)
            framework_service = FrameworkAnswerService(
                settings,
                framework_retrieval,
                FrameworkGenerationService(FrameworkChainAdapter()),
            )
            answer_service = AnswerService(
                settings,
                retrieval,
                generation,
                framework_service=framework_service,
            )
        selected_retrieval = (
            FrameworkRetrievalService(retrieval) if engine == "framework" else retrieval
        )
        return LocalEvaluationClient(selected_retrieval, answer_service, engine), database
    except Exception:
        database.close()
        raise


def write_results(mode: str, engine: str, metrics: dict[str, float]) -> None:
    _RESULT_PATH.parent.mkdir(parents=True, exist_ok=True)
    _RESULT_PATH.write_text(
        json.dumps(
            {"mode": mode, "engine": engine, "metrics": metrics},
            ensure_ascii=False,
            indent=2,
        )
        + "\n",
        encoding="utf-8",
    )


def build_argument_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(description="Run the deterministic document RAG smoke eval")
    parser.add_argument("--mode", choices=("retrieval-only", "live"), default="retrieval-only")
    parser.add_argument("--engine", choices=("custom", "framework"), default="custom")
    return parser


def main(argv: list[str] | None = None) -> None:
    parser = build_argument_parser()
    args = parser.parse_args(argv)

    client, database = build_local_client(Settings(), args.mode, args.engine)
    try:
        metrics = evaluate(client, load_cases(), args.mode)
        write_results(args.mode, args.engine, metrics)
        print(json.dumps(metrics, ensure_ascii=False, sort_keys=True))
        enforce_thresholds(metrics)
    finally:
        database.close()


if __name__ == "__main__":
    main()
