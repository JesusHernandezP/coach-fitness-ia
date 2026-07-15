# Fitness AI Coach RAG Service

Servicio Python aislado para el recorrido documental de IA del proyecto. Ingiere PDFs privados por usuario, aplica OCR cuando hace falta y ofrece dos motores bajo el mismo contrato: `custom` (baseline y motor por defecto) y `framework` (LlamaIndex + LangChain).

## Qué demuestra esta vertical

- Ingesta documental privada por usuario
- OCR fallback para PDFs escaneados
- Chunking + embeddings + búsqueda híbrida
- `custom`: retrieval híbrido y generación grounded implementados en el proyecto
- `framework`: contrato `BaseRetriever`/`TextNode` de LlamaIndex sobre PostgreSQL y cadena `Runnable` de LangChain
- Respuesta grounded con citas persistibles
- Evaluación reproducible con golden set
- Observabilidad sin fuga de contenido sensible
- Boundary clara para cambiar de proveedor LLM

## Trust boundaries

- El servicio expone solo endpoints internos bajo `/internal/v1/**`
- Requiere `X-Internal-Token`
- Cada documento queda aislado por `user_id`
- Los logs solo emiten campos allowlisted; no registran preguntas, texto de documentos, tokens ni nombres privados

## Endpoints

- `POST /internal/v1/documents`
  - ingesta un PDF
  - devuelve metadatos del documento, páginas OCR y chunks
- `POST /internal/v1/search`
  - ejecuta recuperación híbrida
  - devuelve hits y estado de grounding
- `POST /internal/v1/answers`
  - genera respuesta grounded con citas
  - abstiene cuando no hay evidencia suficiente
- `GET /health`
  - healthcheck del servicio

## Configuración principal

- `RAG_DATABASE_URL`
- `RAG_INTERNAL_TOKEN`
- `GROQ_API_KEY`
- `RAG_EMBEDDING_MODEL`
- `RAG_EMBEDDING_REVISION`
- `RAG_MODEL_LOCAL_FILES_ONLY`
- `RAG_FRAMEWORK_ENABLED` (`true` por defecto; `false` rechaza peticiones `framework`)

## Modelo y proveedor

La generación está detrás de `GenerationProvider`. Hoy la implementación activa es `GroqGenerationProvider`, por coste y velocidad. La app no queda acoplada a Groq: se puede sustituir por otro proveedor manteniendo el contrato del servicio.

## Flujo local recomendado

1. `uv sync --frozen --group dev`
2. `uv run python scripts/build_fixtures.py`
3. `uv run alembic upgrade head`
4. `uv run pytest -q`
5. `uv run python -m evals.run_smoke --mode retrieval-only --engine custom`
6. `uv run python -m evals.run_smoke --mode retrieval-only --engine framework`

## Evaluación

El directorio `evals/` contiene un corpus pequeño y determinista para demostrar:

- `page_hit_at_3 >= 0.80`
- `valid_citation_rate = 1.00`
- `abstention_rate = 1.00`

Los resultados se escriben en `evals/results/latest.json`.

Para validar generación real con Groq, ejecuta ambos motores con `--mode live`:

```bash
uv run python -m evals.run_smoke --mode live --engine custom
uv run python -m evals.run_smoke --mode live --engine framework
```

Usa `custom` cuando quieras máxima trazabilidad del pipeline propio y `framework` para demostrar la integración equivalente con LlamaIndex y LangChain. Si `ragEngine` se omite en `/internal/v1/answers`, se conserva `custom` por compatibilidad.

## Demo AI Lab

Con el stack local levantado, abre `http://localhost:4200/ai-lab`. La ruta está disponible cuando RAG está habilitado y permite:

1. cargar el mismo PDF usado por ambos motores;
2. elegir `custom` o `framework`;
3. ejecutar una pregunta sobre una conversación técnica;
4. comparar motor, modo de retrieval, latencia, chunks recuperados y citas;
5. inspeccionar score, página, documento y snippet de cada evidencia.

La vista usa los endpoints públicos de conocimiento/chat. Spring propaga `ragEngine` al servicio Python y devuelve los metadatos técnicos sin cambiar el comportamiento del chat normal.
