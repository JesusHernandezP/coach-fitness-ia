Task 2 report

- Implemented `rag-service/app/framework_generation.py` with a minimal `FrameworkGenerationService`.
- The adapter labels hits as `S1..Sn`, invokes the injected `chain`, and returns `GenerationResult`.
- Citation display normalization matches the current custom engine rule: if cited source ids are returned but not visibly present in the answer text, the service appends them as `[Sx]`.
- Added framework dependencies to `rag-service/pyproject.toml`:
  - `langchain==0.3.27`
  - `llama-index==0.14.5`
- Added focused unit coverage in `rag-service/tests/unit/test_framework_generation.py`.

TDD notes

- Red: `pytest rag-service/tests/unit/test_framework_generation.py -v` failed with `ModuleNotFoundError: No module named 'app.framework_generation'`.
- Green: after implementation, the same command passed.

Self-review

- Kept the task scoped to the requested files only.
- Reused the custom engine's citation-normalization behavior semantically, but implemented it locally in the adapter because importing `app.generation` in this environment pulled in `groq` at module import time and broke the focused test before adapter code executed.
- No broad refactors were introduced.

Verification

- `pytest rag-service/tests/unit/test_framework_generation.py -v`

Important finding follow-up

- Root cause confirmed: `FrameworkGenerationService` only normalized missing declared citations. Unlike the custom engine, it never validated the normalized answer's visible `[Sx]` markers against the retrieved-source set and the structured `citation_ids`.
- Kept the fix minimal inside `rag-service/app/framework_generation.py`:
  - added the same visible-citation extraction regex used by the custom engine,
  - reject answers when normalized text has no visible citations,
  - reject answers when normalized text cites unknown sources,
  - reject answers when visible citations are not aligned with structured `citation_ids` after normalization.
- Expanded `rag-service/tests/unit/test_framework_generation.py` with focused regressions proving the adapter now abstains when:
  - the answer text cites an unknown source like `[S9]`,
  - the visible citations in the answer text do not match the structured `citation_ids`.

Verification (follow-up)

- Red: `pytest rag-service/tests/unit/test_framework_generation.py -v`
  - failed as expected before the code change:
    - `test_framework_generation_abstains_when_text_cites_unknown_source`
    - `test_framework_generation_abstains_when_visible_citations_do_not_match_structured_ids`
- Green: `pytest rag-service/tests/unit/test_framework_generation.py -v`
  - passed: `3 passed`
- Covering check: `pytest rag-service/tests/unit/test_generation.py -v`
  - current worktree environment still fails at collection with `ModuleNotFoundError: No module named 'groq'` when importing `app.generation`; this is unchanged by the adapter fix.
