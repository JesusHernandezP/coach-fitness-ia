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
