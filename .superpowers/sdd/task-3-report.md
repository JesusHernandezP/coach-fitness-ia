Task 3 report

Summary
- Added `rag-service/app/framework_ingest.py` with `build_framework_documents(...)` to convert shared `ChunkDraft` chunks into framework-ready `TextNode` objects while preserving `document_id`, `file_name`, `page`, `chunk_id`, and `content` in metadata.
- Added `rag-service/app/framework_retrieval.py` with `FrameworkRetrievalService.retrieve(...)` to map framework retriever hits into existing `SearchHit`/`RetrievalResult` types.
- Added `rag-service/tests/unit/test_framework_retrieval.py` from the plan brief and completed the red-green cycle.

TDD evidence
- Red: `pytest rag-service/tests/unit/test_framework_retrieval.py -v`
  - Failed with `ModuleNotFoundError: No module named 'app.framework_retrieval'`
- Green: `pytest rag-service/tests/unit/test_framework_retrieval.py -v`
  - Passed: `1 passed`

Files changed
- `rag-service/app/framework_ingest.py`
- `rag-service/app/framework_retrieval.py`
- `rag-service/tests/unit/test_framework_retrieval.py`

Implementation notes
- Ingest currently creates one synthetic `document_id` per `build_framework_documents(...)` call and applies it to all produced nodes.
- Retrieval currently treats framework hit `score` as the returned `rrf_score` field on `SearchHit` so existing citation/answer code can consume it without schema changes.
- `user_id` is accepted by the adapter interface but not yet enforced in the framework retriever call; that is left for later wiring when the concrete framework retriever is introduced.
- A guarded fallback `TextNode` class is included so unit tests and local import paths still work even if `llama-index` is unavailable in the shell environment.

Commit
- `323025e feat(rag): add framework retrieval adapters`

Concerns
- The adapter is intentionally thin: it does not yet persist framework nodes or enforce per-user isolation internally. That matches the Task 3 brief, but Task 4+ should ensure the concrete framework retriever is user-scoped.

Follow-up fixes for Important findings

Summary
- Widened `build_framework_documents(...)` minimally to require the real `document_id` alongside the existing `file_name` and `ChunkDraft` list, so framework ingest now preserves citation identity instead of inventing a synthetic UUID.
- Added focused regression coverage for both the framework-ingest metadata preservation path and the retrieval `NO_EVIDENCE` path.

Root cause
- `ChunkDraft` only carries `page_number`, `chunk_index`, and `content`, so the original helper had no way to receive the persisted document identity and generated a replacement UUID per call.

Interface note
- `build_framework_documents(...)` changed from `build_framework_documents(file_name: str, hits: list[ChunkDraft])` to `build_framework_documents(file_name: str, hits: list[ChunkDraft], document_id: UUID | str)`.
- This keeps the original `file_name` and chunk inputs intact while adding the minimum extra identity required to preserve real citations.

TDD evidence
- Red: `pytest rag-service/tests/unit/test_framework_retrieval.py -v`
  - Failed with `TypeError: build_framework_documents() missing 1 required positional argument: 'hits'` after the regression test was updated to call the widened contract before implementation supported it.
- Green: `pytest rag-service/tests/unit/test_framework_retrieval.py -v`
  - Passed: `3 passed`

Verification
- `pytest rag-service/tests/unit/test_framework_retrieval.py rag-service/tests/unit/test_framework_generation.py -v`
  - Passed: `6 passed`
