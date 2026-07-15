# Mixed RAG Framework Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Add a second framework-based RAG engine alongside the validated custom engine so the project demonstrates OCR, custom RAG, LangChain, and LlamaIndex in one coherent vertical.

**Architecture:** Keep OCR and PDF extraction shared, preserve the current custom engine as the stable baseline, and add a framework adapter path selected by `ragEngine`. Spring forwards the engine selector without changing trust boundaries, and Angular exposes a technical `AI Lab` view for comparison.

**Tech Stack:** Python 3.11, FastAPI, PostgreSQL/pgvector, Groq, LangChain, LlamaIndex, Spring Boot 3.3, Angular 18, pytest, JUnit, Karma/Jasmine, Docker Compose.

## Global Constraints

- Keep the current `custom` engine behavior as the baseline.
- Do not remove or replace the validated OCR/shared ingestion flow.
- Accept `ragEngine` as optional input; default remains `custom`.
- Return the same response contract for both engines.
- Do not introduce LangGraph.
- Do not modify Android or cloud infrastructure.
- Keep the system runnable locally with Docker.

---

## File Structure

- Modify: `rag-service/pyproject.toml` — add LangChain and LlamaIndex dependencies.
- Modify: `rag-service/app/schemas.py` — add `ragEngine` request field and response metadata.
- Create: `rag-service/app/engines.py` — engine enum and selection helpers.
- Create: `rag-service/app/framework_ingest.py` — convert shared extracted pages/chunks into LlamaIndex documents/nodes.
- Create: `rag-service/app/framework_retrieval.py` — framework retrieval adapter.
- Create: `rag-service/app/framework_generation.py` — LangChain grounded answer chain.
- Create: `rag-service/app/framework_service.py` — façade for the framework engine.
- Modify: `rag-service/app/services.py` — route answer flow through engine abstraction.
- Modify: `rag-service/app/main.py` — wire both engines into app state.
- Modify: `rag-service/evals/run_smoke.py` — allow selecting engine under test.
- Create/Modify: `rag-service/tests/unit/test_engines.py`, `test_framework_retrieval.py`, `test_framework_generation.py`, `test_framework_service.py`.
- Modify: `backend/src/main/...` relevant DTOs/services/controllers — forward optional `ragEngine` and preserve compatibility.
- Modify: `web/src/app/...` chat/knowledge models/services.
- Create: `web/src/app/features/ai-lab/...` — technical comparison page.
- Modify: `docker-compose.yml`, `.env.example`, `rag-service/README.md` — expose framework config.

## Task 1: Define the engine contract in Python

**Files:**
- Create: `rag-service/app/engines.py`
- Modify: `rag-service/app/schemas.py`
- Test: `rag-service/tests/unit/test_engines.py`

**Interfaces:**
- Consumes: current `AnswerRequest`, `AnswerResponse`
- Produces:
  - `RagEngine = Literal["custom", "framework"]`
  - `resolve_rag_engine(value: str | None) -> str`

- [ ] **Step 1: Write the failing test**

```python
from app.engines import resolve_rag_engine


def test_defaults_to_custom_engine():
    assert resolve_rag_engine(None) == "custom"


def test_accepts_framework_engine():
    assert resolve_rag_engine("framework") == "framework"
```

- [ ] **Step 2: Run test to verify it fails**

Run: `pytest rag-service/tests/unit/test_engines.py -v`
Expected: FAIL with `ModuleNotFoundError` or missing `resolve_rag_engine`

- [ ] **Step 3: Write minimal implementation**

```python
from typing import Literal

RagEngine = Literal["custom", "framework"]


def resolve_rag_engine(value: str | None) -> RagEngine:
    if value == "framework":
        return "framework"
    return "custom"
```

Also extend `AnswerRequest` with:

```python
rag_engine: RagEngine = Field("custom", alias="ragEngine")
```

and `AnswerResponse` with:

```python
rag_engine: RagEngine = Field(alias="ragEngine")
```

- [ ] **Step 4: Run test to verify it passes**

Run: `pytest rag-service/tests/unit/test_engines.py -v`
Expected: PASS

- [ ] **Step 5: Commit**

```bash
git add rag-service/app/engines.py rag-service/app/schemas.py rag-service/tests/unit/test_engines.py
git commit -m "feat(rag): define selectable rag engines"
```

## Task 2: Add framework dependencies and a minimal framework generation adapter

**Files:**
- Modify: `rag-service/pyproject.toml`
- Create: `rag-service/app/framework_generation.py`
- Test: `rag-service/tests/unit/test_framework_generation.py`

**Interfaces:**
- Consumes: `SearchHit`, Groq model settings
- Produces:
  - `FrameworkGenerationService.generate(question: str, hits: list[SearchHit], user_context: str = "", history: list[HistoryMessage] | None = None) -> GenerationResult`

- [ ] **Step 1: Write the failing test**

```python
from uuid import UUID

from app.framework_generation import FrameworkGenerationService
from app.schemas import SearchHit


class ChainStub:
    def invoke(self, payload):
        return {
            "answer": "Reparte la proteína durante el día",
            "citation_ids": ["S1"],
        }


def test_framework_generation_appends_visible_citations():
    hit = SearchHit(
        chunk_id=1,
        document_id=UUID("5d7a9fa4-bef7-4f7e-a88c-c5209862c942"),
        file_name="guia.pdf",
        page=2,
        content="Reparte la proteína durante el día.",
        rrf_score=0.031,
    )
    service = FrameworkGenerationService(chain=ChainStub())

    result = service.generate("proteína", [hit])

    assert result.answer == "Reparte la proteína durante el día [S1]"
    assert [source_id for source_id, _ in result.sources] == ["S1"]
```

- [ ] **Step 2: Run test to verify it fails**

Run: `pytest rag-service/tests/unit/test_framework_generation.py -v`
Expected: FAIL because module/class does not exist

- [ ] **Step 3: Write minimal implementation**

Create the class with:

```python
class FrameworkGenerationService:
    def __init__(self, chain):
        self.chain = chain

    def generate(self, question, hits, user_context="", history=None):
        ...
```

Implement minimal mapping:

- label hits as `S1..Sn`
- call `chain.invoke(...)`
- normalize visible citations the same way as the custom engine
- return `GenerationResult`

Add dependencies in `pyproject.toml`:

```toml
"langchain==0.3.27",
"llama-index==0.14.5",
```

- [ ] **Step 4: Run test to verify it passes**

Run: `pytest rag-service/tests/unit/test_framework_generation.py -v`
Expected: PASS

- [ ] **Step 5: Commit**

```bash
git add rag-service/pyproject.toml rag-service/app/framework_generation.py rag-service/tests/unit/test_framework_generation.py
git commit -m "feat(rag): add framework generation adapter"
```

## Task 3: Add framework retrieval and ingestion adapters

**Files:**
- Create: `rag-service/app/framework_ingest.py`
- Create: `rag-service/app/framework_retrieval.py`
- Test: `rag-service/tests/unit/test_framework_retrieval.py`

**Interfaces:**
- Consumes: shared extracted chunks/pages
- Produces:
  - `build_framework_documents(file_name: str, hits: list[ChunkDraft]) -> list[object]`
  - `FrameworkRetrievalService.retrieve(user_id: int, query: str, top_k: int = 5) -> RetrievalResult`

- [ ] **Step 1: Write the failing test**

```python
from uuid import UUID

from app.framework_retrieval import FrameworkRetrievalService


class RetrieverStub:
    def retrieve(self, query):
        return [
            {
                "chunk_id": 7,
                "document_id": UUID("5d7a9fa4-bef7-4f7e-a88c-c5209862c942"),
                "file_name": "guia.pdf",
                "page": 4,
                "content": "Prioriza carbohidratos alrededor del entrenamiento.",
                "score": 0.91,
            }
        ]


def test_framework_retrieval_maps_hits_to_grounded_result():
    service = FrameworkRetrievalService(retriever=RetrieverStub())

    result = service.retrieve(7, "carbohidratos", 5)

    assert result.status == "GROUNDED"
    assert result.hits[0].page == 4
```

- [ ] **Step 2: Run test to verify it fails**

Run: `pytest rag-service/tests/unit/test_framework_retrieval.py -v`
Expected: FAIL because service does not exist

- [ ] **Step 3: Write minimal implementation**

Implement:

- framework document/node builder that preserves:
  - `document_id`
  - `file_name`
  - `page`
  - `chunk_id`
- retrieval adapter that:
  - invokes framework retriever
  - maps results to `SearchHit`
  - returns `RetrievalResult("GROUNDED", ...)` when hits exist
  - returns `NO_EVIDENCE` when no hits exist

- [ ] **Step 4: Run test to verify it passes**

Run: `pytest rag-service/tests/unit/test_framework_retrieval.py -v`
Expected: PASS

- [ ] **Step 5: Commit**

```bash
git add rag-service/app/framework_ingest.py rag-service/app/framework_retrieval.py rag-service/tests/unit/test_framework_retrieval.py
git commit -m "feat(rag): add framework retrieval adapters"
```

## Task 4: Introduce a framework engine façade and route answer flow through engine selection

**Files:**
- Create: `rag-service/app/framework_service.py`
- Modify: `rag-service/app/services.py`
- Modify: `rag-service/app/main.py`
- Test: `rag-service/tests/unit/test_framework_service.py`

**Interfaces:**
- Consumes:
  - `resolve_rag_engine(...)`
  - `FrameworkRetrievalService`
  - `FrameworkGenerationService`
- Produces:
  - `FrameworkAnswerService.answer(...) -> AnswerResponse`
  - request routing by `ragEngine`

- [ ] **Step 1: Write the failing test**

```python
from uuid import UUID

from app.schemas import AnswerRequest
from app.services import AnswerService


def test_answer_service_routes_framework_requests_to_framework_engine(custom_answer_service, framework_answer_service):
    service = AnswerService(
        settings=None,
        retrieval=None,
        generator=None,
        framework_service=framework_answer_service,
    )

    response = service.answer(
        7,
        UUID("1a42f2ca-1ea4-4b35-a78f-75927880c78c"),
        AnswerRequest(question="proteína", ragEngine="framework"),
    )

    assert response.rag_engine == "framework"
```

- [ ] **Step 2: Run test to verify it fails**

Run: `pytest rag-service/tests/unit/test_framework_service.py -v`
Expected: FAIL because `framework_service` route does not exist

- [ ] **Step 3: Write minimal implementation**

Update `AnswerService` to:

- accept an optional `framework_service`
- inspect `request.rag_engine`
- delegate to `framework_service.answer(...)` when value is `framework`
- keep current logic untouched for `custom`

Wire both services in `main.py`.

- [ ] **Step 4: Run test to verify it passes**

Run: `pytest rag-service/tests/unit/test_framework_service.py -v`
Expected: PASS

- [ ] **Step 5: Commit**

```bash
git add rag-service/app/framework_service.py rag-service/app/services.py rag-service/app/main.py rag-service/tests/unit/test_framework_service.py
git commit -m "feat(rag): route answers through selectable engines"
```

## Task 5: Extend smoke evaluation and Docker config for both engines

**Files:**
- Modify: `rag-service/evals/run_smoke.py`
- Modify: `rag-service/README.md`
- Modify: `docker-compose.yml`
- Modify: `.env.example`
- Test: `rag-service/tests/unit/test_evaluation.py`

**Interfaces:**
- Consumes: current smoke eval CLI
- Produces:
  - `python -m evals.run_smoke --mode live --engine custom`
  - `python -m evals.run_smoke --mode live --engine framework`

- [ ] **Step 1: Write the failing test**

```python
from evals.run_smoke import build_argument_parser


def test_smoke_eval_accepts_framework_engine():
    parser = build_argument_parser()
    args = parser.parse_args(["--mode", "retrieval-only", "--engine", "framework"])

    assert args.engine == "framework"
```

- [ ] **Step 2: Run test to verify it fails**

Run: `pytest rag-service/tests/unit/test_evaluation.py::test_smoke_eval_accepts_framework_engine -v`
Expected: FAIL because parser/engine option missing

- [ ] **Step 3: Write minimal implementation**

Update smoke runner to:

- expose `build_argument_parser()`
- add `--engine {custom,framework}`
- pass engine into retrieval/answer calls

Update docs and env examples with:

- default engine
- how to run both smoke flows

- [ ] **Step 4: Run test to verify it passes**

Run: `pytest rag-service/tests/unit/test_evaluation.py -v`
Expected: PASS

- [ ] **Step 5: Commit**

```bash
git add rag-service/evals/run_smoke.py rag-service/tests/unit/test_evaluation.py rag-service/README.md docker-compose.yml .env.example
git commit -m "feat(rag): evaluate custom and framework engines"
```

## Task 6: Forward `ragEngine` through Spring Boot

**Files:**
- Modify: backend DTOs/services/controllers related to chat and knowledge proxy
- Test: backend test classes covering RAG client and chat flow

**Interfaces:**
- Consumes: web request body with optional `ragEngine`
- Produces:
  - internal Python request includes `ragEngine`
  - chat responses include `ragEngine`

- [ ] **Step 1: Write the failing test**

```java
@Test
void forwardsFrameworkEngineToPythonRagService() {
    // arrange request with ragEngine=framework
    // assert outbound body contains "ragEngine":"framework"
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `./mvnw -f backend/pom.xml -Dtest=PythonRagClientTest test`
Expected: FAIL because field is absent

- [ ] **Step 3: Write minimal implementation**

Add optional field to chat request/response DTOs and map it through:

- controller request DTO
- internal RAG request DTO
- Python client serializer
- response mapper

- [ ] **Step 4: Run test to verify it passes**

Run: `./mvnw -f backend/pom.xml -Dtest=PythonRagClientTest,ChatServiceTest test`
Expected: PASS

- [ ] **Step 5: Commit**

```bash
git add backend
git commit -m "feat(backend): forward rag engine selection"
```

## Task 7: Add Angular AI Lab view and engine selector

**Files:**
- Create: `web/src/app/features/ai-lab/*`
- Modify: chat/knowledge models and services
- Test: Angular component/service specs

**Interfaces:**
- Consumes: existing upload and answer APIs plus `ragEngine`
- Produces:
  - technical `AI Lab` route
  - selector for `custom|framework`
  - visual comparison fields

- [ ] **Step 1: Write the failing test**

```typescript
it('sends the selected rag engine when running an answer request', () => {
  service.answer('proteína', 'framework').subscribe();
  const req = http.expectOne('/api/v1/chat/conversations/1/messages');
  expect(req.request.body.ragEngine).toBe('framework');
});
```

- [ ] **Step 2: Run test to verify it fails**

Run: `npm test -- --watch=false --include src/app/**/ai-lab*.spec.ts`
Expected: FAIL because route/service/component does not exist

- [ ] **Step 3: Write minimal implementation**

Build:

- route `/ai-lab`
- engine selector
- upload panel
- answer panel
- retrieval/citation detail view

Re-use existing shared models where possible.

- [ ] **Step 4: Run test to verify it passes**

Run: `npm test -- --watch=false`
Expected: PASS

- [ ] **Step 5: Commit**

```bash
git add web
git commit -m "feat(web): add ai lab rag engine comparison"
```

## Task 8: End-to-end verification for both engines

**Files:**
- Modify: `docs/superpowers/specs/2026-07-14-mixed-rag-framework-design.md` if behavior drifted
- Modify: `rag-service/README.md`
- Test: full Docker/local verification commands

**Interfaces:**
- Consumes: all previous tasks
- Produces: validated demo path for both engines

- [ ] **Step 1: Write the failing verification checklist**

```md
- custom live smoke must pass
- framework live smoke must pass
- Angular AI Lab must show engine selector
- same uploaded PDF must work with both engines
```

- [ ] **Step 2: Run verification before final documentation**

Run:

```bash
docker build -t t34-vertical-rag-test:latest --target test ./rag-service
docker run --rm ... uv run --no-sync pytest -q
docker run --rm ... uv run --no-sync python -m evals.run_smoke --mode live --engine custom
docker run --rm ... uv run --no-sync python -m evals.run_smoke --mode live --engine framework
```

Expected:

- tests PASS
- both smoke evals print metrics with `valid_citation_rate: 1.0`

- [ ] **Step 3: Write minimal final documentation updates**

Document:

- what each engine demonstrates
- when to choose `custom`
- when to choose `framework`
- how to run the AI Lab demo

- [ ] **Step 4: Re-run final verification**

Run the same commands again plus:

```bash
npm run build -- --configuration production
./mvnw -f backend/pom.xml -DskipTests verify
```

Expected:

- Angular prod build passes
- backend verify passes

- [ ] **Step 5: Commit**

```bash
git add docs rag-service/README.md
git commit -m "docs: finalize mixed rag framework demo"
```

## Self-Review

- Spec coverage:
  - dual engine architecture: Task 1, 4, 6, 7
  - LangChain: Task 2
  - LlamaIndex: Task 3
  - visual demo: Task 7
  - dual-engine evaluation: Task 5, 8
- Placeholder scan: no TBD/TODO markers remain
- Type consistency:
  - `ragEngine` is consistently `custom|framework`
  - Python/Spring/Angular all consume the same property name

## Execution Handoff

Plan complete and saved to `docs/superpowers/plans/2026-07-14-mixed-rag-framework.md`. Two execution options:

**1. Subagent-Driven (recommended)** - I dispatch a fresh subagent per task, review between tasks, fast iteration

**2. Inline Execution** - Execute tasks in this session using executing-plans, batch execution with checkpoints

Which approach?
