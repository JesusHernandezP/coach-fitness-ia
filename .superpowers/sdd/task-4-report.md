Status: DONE_WITH_CONCERNS

Summary:
- Added `FrameworkAnswerService` as the framework-facing façade.
- Routed `AnswerService.answer(...)` through `ragEngine`, preserving the existing `custom` path and delegating `framework` requests to the new façade.
- Wired framework retrieval/generation services in `app/main.py`.
- Added focused unit coverage for framework routing and façade grounding behavior.
- Extended framework payload/retrieval adapters so metadata needed for citations survives the framework path.

Files changed:
- `rag-service/app/framework_service.py`
- `rag-service/app/services.py`
- `rag-service/app/main.py`
- `rag-service/app/framework_generation.py`
- `rag-service/app/framework_retrieval.py`
- `rag-service/tests/unit/test_framework_service.py`

Verification:
- Red: `pytest rag-service/tests/unit/test_framework_service.py -v`
  - Failed initially with `ModuleNotFoundError: No module named 'app.framework_service'`.
- Green:
  - `pytest rag-service/tests/unit/test_framework_service.py rag-service/tests/unit/test_framework_generation.py rag-service/tests/unit/test_framework_retrieval.py -v`
  - Result: 8 passed.

Self-review:
- Confirmed `custom` answer flow remains in the existing branch after the `ragEngine` check.
- Confirmed `framework` responses return `ragEngine="framework"`.
- Corrected an intermediate wiring issue in `main.py` so framework retrieval uses the real request `user_id` instead of a default value.

Concerns:
- The local interpreter in this environment is missing some project dependencies (`groq`, and transitive runtime libs used by broader tests), so I could not run the older `test_generation.py` suite here without additional environment setup.
