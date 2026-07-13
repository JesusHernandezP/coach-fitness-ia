# Vertical híbrido RAG documental en una jornada

Fecha: 2026-07-13
Estado: aprobado para planificación
Duración objetivo: 8–10 horas de calendario con trabajo paralelo

## 1. Objetivo

Construir un único recorrido vertical, real y demostrable, que amplíe Fitness AI Coach con una base documental personalizada:

1. El usuario autenticado sube un PDF desde Angular.
2. Spring Boot valida la petición y delega la ingesta a un servicio interno Python.
3. Python extrae texto página a página, aplica OCR cuando sea necesario, crea chunks, genera embeddings multilingües y los persiste en PostgreSQL con pgvector.
4. Una pregunta general del chat se resuelve mediante búsqueda híbrida vectorial y léxica.
5. Groq genera una respuesta fundamentada y devuelve fuentes con documento, página y fragmento.
6. Spring persiste la respuesta y sus citas; Angular las muestra bajo el mensaje.
7. El mismo recorrido demuestra la confirmación humana ya existente al proponer y confirmar el registro de una comida.

El resultado debe poder presentarse como un vertical de ingeniería de IA, no como una maqueta: ingestión, recuperación, generación, trazabilidad, aislamiento por usuario, evaluación mínima y ejecución reproducible.

## 2. Restricciones acordadas

- Se reutiliza la variable `GROQ_API_KEY` existente. Nunca se copia la clave a código, fixtures, logs o documentación.
- La experiencia cliente se implementa solo en Angular. Android queda fuera y no se modifica.
- No se realiza despliegue ni trabajo de infraestructura cloud.
- La producción actual debe conservar su comportamiento. Las funciones RAG quedan desactivadas por defecto en producción hasta que exista un servicio Python configurado.
- La ingesta es síncrona y se limita a PDF de hasta 15 MB y 50 páginas.
- El servicio Python es interno: Spring autentica al usuario y es el único componente autorizado a proporcionar `userId`.
- No se construyen cola asíncrona, object storage, visor PDF, reranker neuronal, panel Grafana ni agente autónomo.
- El recorrido de demo usa un documento propio o redistribuible, sin datos médicos reales.

## 3. Alcance

### Incluido

- Microservicio `rag-service/` con Python 3.11 y FastAPI.
- Extracción PDF por página y OCR con Tesseract para páginas sin texto suficiente.
- Chunking que conserva documento, página e índice.
- Embeddings locales reales y multilingües de 384 dimensiones.
- Esquema `rag` en el PostgreSQL/pgvector existente.
- Índices HNSW para vectores y GIN para texto en español.
- Recuperación de 20 candidatos vectoriales y 20 léxicos, fusionados mediante Reciprocal Rank Fusion.
- Generación Groq con respuesta estructurada, IDs de fuentes y abstención ante falta de evidencia.
- Proxy y feature flag en Spring Boot.
- Persistencia JSONB de citas y metadatos RAG en mensajes del chat.
- Página Angular `Fuentes` y rail de citas en el chat.
- Evaluación smoke versionada y pruebas críticas por componente.
- Docker Compose local, CI del servicio Python, ADR breve y guion de demo.

### Excluido

- Android.
- Cambios de proveedor cloud, Terraform o despliegue.
- LangChain, LlamaIndex o LangGraph en este vertical.
- Ragas completo y LLM-as-a-judge.
- OpenTelemetry, Prometheus y dashboards.
- Procesamiento de DOCX, correo electrónico, URL o imágenes sueltas.
- Gestión de carpetas, renombrado, borrado y versionado documental.
- Herramientas autónomas adicionales. El único efecto con escritura continúa siendo `create_food_log` con confirmación humana.

## 4. Arquitectura

```text
Angular
   │ JWT
   ▼
Spring Boot
auth · conversaciones · contexto fitness · auditoría · HITL
   │ X-Internal-Token + X-User-Id
   ▼
Python FastAPI RAG
PDF/OCR · chunks · embeddings · retrieval híbrido · Groq
   │
   ▼
PostgreSQL 16 + pgvector
esquema public (dominio) · esquema rag (documentos y chunks)
```

Responsabilidades:

- Angular presenta upload, estado y fuentes; nunca llama directamente a Python.
- Spring es el límite de confianza, valida JWT, propiedad de conversaciones y archivos, y conserva el comportamiento actual cuando RAG está deshabilitado.
- Python posee la ingesta y consulta del esquema `rag`, pero no accede directamente a las tablas de negocio.
- Groq se invoca desde Python únicamente para respuestas documentales. Los flujos actuales de estimación nutricional y revisión semanal continúan en Java.

## 5. Compatibilidad con producción

Se añaden dos defensas independientes:

- Backend: `RAG_ENABLED=false` por defecto. Cuando vale `false`, las preguntas generales siguen usando el `GroqClient` Java actual y los endpoints documentales informan que la capacidad no está habilitada.
- Angular: `ragEnabled=false` en `environment.prod.ts` y `true` en desarrollo. La navegación de producción no muestra `Fuentes` hasta una activación explícita posterior.

No se modifica `docker-compose.prod.yml`, no se despliega el servicio Python y no se cambian secretos o URLs de la producción actual. El `docker-compose.yml` local sí incorpora `rag-service`.

Si `RAG_ENABLED=true` y Python falla durante una pregunta de chat, Spring registra el fallo sin contenido sensible y usa el flujo Groq existente. Un upload no puede aplicar ese fallback y responde `503` homogéneo. Así, una caída del servicio nuevo no interrumpe perfil, dashboard, registro nutricional ni chat general.

Los campos añadidos a `MessageResponse` son opcionales y retrocompatibles, por lo que clientes que los ignoren siguen consumiendo el contrato existente.

## 6. Servicio Python

### Stack

- Python 3.11, FastAPI, Uvicorn y Pydantic Settings.
- Psycopg 3 con pool y `pgvector-python`.
- Alembic para el esquema `rag`.
- `pypdfium2` para texto y renderizado de páginas.
- Pillow y Tesseract con idiomas español e inglés.
- `sentence-transformers` con `intfloat/multilingual-e5-small`, dimensión 384 y revisión fijada en configuración reproducible.
- Cliente Groq usando `llama-3.3-70b-versatile` como valor por defecto configurable.
- Pytest, HTTPX y Ruff.

### Ingesta

1. Validar MIME, firma `%PDF-`, tamaño y número máximo de páginas.
2. Calcular SHA-256. La combinación `(user_id, sha256)` evita duplicados.
3. Extraer texto por página.
4. Si una página contiene menos de 40 caracteres alfanuméricos, renderizarla a 250–300 DPI y ejecutar OCR.
5. Normalizar espacios sin perder saltos semánticos.
6. Crear chunks de hasta 1.200 caracteres con solape de 200; un chunk nunca cruza una página.
7. Generar embeddings en lotes usando prefijos `passage:`.
8. Guardar documento y chunks en una sola transacción.
9. El archivo original se elimina al terminar; solo se conservan checksum, metadatos y texto necesario para recuperación.

### Recuperación y generación

1. Generar el embedding de consulta con prefijo `query:`.
2. Obtener top-20 por distancia coseno y top-20 por `ts_rank_cd`.
3. Fusionar rankings mediante `1/(60 + rank_vector) + 1/(60 + rank_lexical)`.
4. Seleccionar top-5 con `user_id` obligatorio en ambas consultas.
5. Usar RRF solo para ordenar. Devolver `NO_EVIDENCE` sin llamar a Groq cuando no exista ningún candidato léxico y la mejor similitud coseno vectorial sea inferior a `RAG_MIN_VECTOR_SIMILARITY` (`0.78` inicial, configurable y calibrada con la evaluación smoke). Un umbral sobre RRF no sirve como guard de evidencia porque el primer puesto ya aporta `1/(60 + 1) ≈ 0.01639`.
6. Etiquetar chunks como `S1..S5` y pedir JSON con `answer` y `citation_ids`.
7. Validar con Pydantic y descartar cualquier ID no recuperado.
8. Si el resultado no conserva al menos una fuente válida, devolver abstención y no presentar una respuesta como fundamentada.

### Endpoints internos

```http
GET  /healthz
GET  /readyz
POST /internal/v1/documents
GET  /internal/v1/documents
POST /internal/v1/search
POST /internal/v1/answers
```

Todos los endpoints `/internal/**` requieren `X-Internal-Token`. Spring añade `X-User-Id`, derivado exclusivamente del principal JWT, y `X-Request-Id`, un UUID que Python conserva como `traceId`. Python nunca acepta `userId` desde el navegador, el body o la query string.

Request de `/internal/v1/answers`:

```json
{
  "question": "¿Qué recomienda la guía sobre proteína?",
  "userContext": "Perfil y contexto fitness limitado a 6000 caracteres",
  "history": [
    {"role": "user", "content": "Mensaje anterior"}
  ],
  "topK": 5
}
```

El historial contiene como máximo los seis mensajes anteriores, con 2000 caracteres por mensaje, y no repite la pregunta actual. No se envían `userId` ni `conversationId` en el body.

Respuesta de `/internal/v1/answers`:

```json
{
  "answer": "La guía recomienda al menos 1,8 gramos de proteína por kilogramo de peso corporal [S1]",
  "groundingStatus": "GROUNDED",
  "citations": [
    {
      "documentId": "uuid",
      "fileName": "guia-nutricional.pdf",
      "page": 12,
      "chunkId": 81,
      "sourceId": "S1",
      "snippet": "El consumo diario de proteína recomendado es de al menos 1,8 gramos por kilogramo de peso corporal.",
      "score": 0.031
    }
  ],
  "traceId": "uuid",
  "latencyMs": 842,
  "promptVersion": "rag-answer-v1",
  "model": "llama-3.3-70b-versatile"
}
```

## 7. API pública Spring

```http
GET  /api/v1/knowledge/status
POST /api/v1/knowledge/documents
GET  /api/v1/knowledge/documents
POST /api/v1/chat/conversations/{id}/messages
```

`GET /knowledge/status` devuelve `{ "enabled": boolean, "available": boolean }`. Un servicio habilitado pero no listo mantiene `enabled=true` y `available=false`; consultar este estado nunca rompe el resto de la aplicación.

`POST /knowledge/documents` recibe multipart con campo `file`, valida el límite y delega a Python. La respuesta incluye:

```json
{
  "id": "uuid",
  "fileName": "guia-nutricional.pdf",
  "status": "READY",
  "pageCount": 18,
  "ocrPageCount": 2,
  "chunkCount": 64,
  "createdAt": "2026-07-13T10:00:00Z"
}
```

El request del chat no cambia. `MessageResponse` se amplía de forma compatible:

```json
{
  "id": 42,
  "role": "assistant",
  "content": "La guía recomienda al menos 1,8 gramos de proteína por kilogramo de peso corporal [S1]",
  "createdAt": "2026-07-13T10:05:00Z",
  "groundingStatus": "GROUNDED",
  "citations": [
    {
      "documentId": "uuid",
      "fileName": "guia-nutricional.pdf",
      "page": 12,
      "chunkId": 81,
      "sourceId": "S1",
      "snippet": "El consumo diario de proteína recomendado es de al menos 1,8 gramos por kilogramo de peso corporal.",
      "score": 0.031
    }
  ],
  "traceId": "uuid",
  "latencyMs": 842,
  "promptVersion": "rag-answer-v1",
  "model": "llama-3.3-70b-versatile"
}
```

El orden de decisión de `AiCoachService` permanece:

1. Perfil incompleto.
2. Rechazo o confirmación de acción pendiente.
3. Consulta determinista de macros restantes.
4. Estimación de comida y creación de `PendingAiAction`.
5. Pregunta general: RAG si está habilitado; Groq Java existente en caso contrario o ante fallo transitorio.

Python distingue `GROUNDED`, `NO_EVIDENCE` y `NO_DOCUMENTS`. Solo `GROUNDED` puede transportar citas. Para `NO_EVIDENCE` o `NO_DOCUMENTS`, Java conserva el chat general mediante el Groq actual, pero marca el mensaje como `GENERAL_FALLBACK`, sin citas y con el aviso visual `Respuesta general, no basada en tus fuentes`. De este modo no se presenta una respuesta general como si estuviera respaldada por el PDF.

## 8. Modelo de datos

Alembic administra:

```text
rag.documents
  id UUID PK
  user_id BIGINT NOT NULL
  original_filename VARCHAR(255)
  sha256 CHAR(64)
  status VARCHAR(20)
  page_count INTEGER
  ocr_page_count INTEGER
  chunk_count INTEGER
  embedding_model VARCHAR(160)
  error_code VARCHAR(80) NULL
  created_at TIMESTAMPTZ
  UNIQUE(user_id, sha256)

rag.chunks
  id BIGSERIAL PK
  document_id UUID NOT NULL
  user_id BIGINT NOT NULL
  page_number INTEGER NOT NULL
  chunk_index INTEGER NOT NULL
  content TEXT NOT NULL
  textsearch TSVECTOR GENERATED ALWAYS AS (to_tsvector('spanish', coalesce(content, ''))) STORED
  embedding VECTOR(384) NOT NULL
  UNIQUE(document_id, page_number, chunk_index)
```

Índices:

- `(user_id, created_at)` en documentos.
- `(user_id, document_id)` en chunks.
- GIN sobre `textsearch`.
- HNSW `vector_cosine_ops` sobre `embedding`.

Flyway añade a `chat_messages` una columna `rag_metadata JSONB NOT NULL DEFAULT '{}'::jsonb` para conservar citas, trace ID, latencia, modelo y versión de prompt al recargar una conversación.

## 9. Angular

### Página Fuentes

- Ruta protegida `/documents` y entrada `Fuentes` solo cuando `environment.ragEnabled` sea verdadero.
- Input accesible de archivo, sin drag-and-drop obligatorio.
- Texto visible: PDF, 15 MB y 50 páginas.
- Estados `Subiendo`, `Lista para el Coach` y `Error`, anunciados con `aria-live`.
- Tarjeta con nombre, páginas, páginas OCR, chunks y fecha.
- Sin visor PDF, carpetas, edición o borrado.

### Chat

- `ChatMessage` incorpora citas y metadatos opcionales.
- Los mensajes muestran `Basada en tus fuentes` para `GROUNDED` y `Respuesta general, no basada en tus fuentes` para `GENERAL_FALLBACK`.
- Debajo de una respuesta fundamentada aparece `Fuentes consultadas`.
- Cada chip muestra nombre y página; al pulsarlo expande el snippet.
- Un panel secundario `Detalles técnicos` muestra trace ID, latencia, modelo y prompt version sin mostrar prompts ni texto interno adicional.
- El flujo HITL se demuestra con el mecanismo existente: después de una estimación, el usuario confirma con `sí, regístralo` o rechaza con `descarta`. Los botones visuales que envían esas frases son mejora de presentación y se implementan solo después de cerrar ingestión y citas.

## 10. Seguridad y privacidad

- Python no publica puerto al host en Docker Compose.
- `RAG_INTERNAL_TOKEN` es obligatorio cuando RAG está habilitado.
- Todas las consultas y escrituras incluyen `user_id` derivado del JWT validado por Spring.
- Se prueba explícitamente que un segundo usuario no lista ni recupera chunks del primero.
- Se rechazan nombres de archivo peligrosos; solo se conserva el nombre base saneado.
- Los temporales se crean en un directorio dedicado y se eliminan en éxito y error.
- Los logs no contienen PDF, chunks, preguntas, respuestas, JWT ni clave Groq.
- Las citas aceptadas deben pertenecer al conjunto recuperado y al usuario actual.
- La UI mantiene el aviso de orientación fitness y no diagnóstico médico.

## 11. Errores y resiliencia

- PDF inválido: `400`.
- Tamaño superior al límite: `413`.
- PDF sin texto y OCR sin resultado: `422`.
- RAG deshabilitado o no disponible durante upload: `503` con el formato de error existente.
- Duplicado del mismo usuario: devolver el documento existente como respuesta idempotente.
- Timeout de Python durante chat: warning sin contenido y fallback al Groq Java actual.
- Groq 429/5xx en Python: un retry con backoff corto; después, respuesta controlada sin cita inventada.
- JSON Groq inválido: un intento de reparación; después, abstención.
- Error de una página OCR: fallar toda la transacción para no dejar un documento parcialmente indexado.

## 12. Observabilidad mínima

Cada ejecución documental genera `traceId` y registra en JSON:

- operación;
- estado;
- duración total;
- páginas y páginas OCR;
- cantidad de chunks;
- cantidad de candidatos vectoriales/léxicos;
- modelo y prompt version;
- código de error.

No se registra contenido. El cliente recibe solo trace ID, latencia, modelo y versión. OpenTelemetry y coste por tokens quedan como evolución posterior.

## 13. Pruebas y evaluación

### Python

- PDF textual conserva página.
- PDF escaneado usa OCR.
- Chunking no cruza página y respeta límite.
- RRF combina y ordena correctamente.
- Filtro por usuario en recuperación.
- IDs de cita ajenos al resultado son descartados.
- Sin evidencia produce abstención.
- API rechaza token interno, MIME y tamaño incorrectos.

### Spring

- Upload transmite el `userId` autenticado y nunca uno enviado por cliente.
- Mapea documento, citas y errores Python.
- Persiste y reconstruye `rag_metadata`.
- Conversación ajena sigue siendo inaccesible.
- RAG deshabilitado conserva el flujo Groq actual.
- Timeout RAG activa fallback sin perder el mensaje.

### Angular

- Servicio envía multipart correctamente.
- Página muestra estados ready y error.
- Chat muestra chip, página y snippet.
- Mensajes sin citas conservan el render actual.
- Producción con `ragEnabled=false` no muestra la navegación nueva.

### Evaluación smoke

`rag-service/evals/golden.jsonl` contiene entre 5 y 10 preguntas con página y términos esperados. El comando de evaluación produce:

- Hit@3 de página;
- presencia de cita válida;
- abstención en una pregunta sin respuesta;
- latencia media;
- resultado total reproducible en Markdown o JSON.

No se declara una métrica como objetivo de calidad científico con un corpus tan pequeño; el smoke demuestra regresión automatizada y prepara el futuro conjunto experimental.

## 14. Recorrido de demo

```text
login
→ Fuentes
→ subir guia-nutricional.pdf
→ READY: páginas, OCR y chunks
→ Chat
→ preguntar por una recomendación del documento
→ respuesta con chip de fuente y snippet de página
→ preguntar algo ausente y observar falta de evidencia o respuesta general sin cita
→ “He comido cuatro huevos”
→ confirmar registro
→ dashboard actualizado
```

La demostración incluye una segunda cuenta para probar que no puede recuperar el documento del primer usuario.

## 15. Reparto y checkpoints

### Trabajo paralelo

- Agente Python: `rag-service/`, migraciones Alembic, tests y evaluación.
- Agente Java: cliente interno, controller, DTOs, feature flag, metadatos y tests.
- Agente Angular: página Fuentes, citas y pruebas.
- Agente principal: contrato, Docker Compose, integración, revisión, documentación y verificación completa.

### Horario

- 00:00–00:30: congelar contrato y fixtures.
- 00:30–04:00: implementación paralela contra stubs.
- 04:00: Python API, backend y Angular deben funcionar por separado.
- 04:00–06:00: integración real y persistencia.
- 06:00–07:00: aislamiento entre usuarios y evaluación.
- 07:00–08:00: CI, documentación y ensayo.
- 08:00–10:00: margen de integración.

### Orden de recorte

Si el horario se desvía, se eliminan en este orden:

1. Detalles técnicos expandibles en Angular.
2. Botones visuales de confirmación; se conserva confirmación por texto.
3. Listado de varios documentos; se conserva un documento activo.
4. Endpoint de búsqueda diagnóstico; se conserva `/answers`.
5. Snippet expandible; se conserva chip con documento y página.

No se recortan aislamiento por usuario, ingestión real, página de origen, embeddings reales, recuperación híbrida, citas persistidas, fallback de producción ni un happy path probado. Si OCR no está estable al finalizar la hora 6, la entrega usa un PDF textual y declara OCR como no completado; no se simula ni se afirma que funciona.

## 16. Definición de terminado

- `docker compose up --build` levanta PostgreSQL, Python, Spring y Angular localmente.
- La clave Groq existente llega por entorno y no aparece en Git ni logs.
- Un usuario ingiere un PDF y ve páginas, páginas OCR y chunks reales.
- Una pregunta recupera fuentes híbridas y muestra al menos una cita válida con página.
- Las citas persisten tras recargar la conversación.
- Una consulta sin respaldo no recibe citas inventadas.
- Un segundo usuario no recupera documentos del primero.
- El flujo de comida sigue requiriendo confirmación antes de escribir.
- RAG deshabilitado conserva el comportamiento de producción actual.
- Pruebas backend, web y Python del alcance pasan; el build Angular de producción sigue compilando.
- Existe CI para Python, evaluación smoke, ADR de arquitectura y guion de demo.
- El worktree no contiene secretos, temporales ni artefactos no ignorados.

## 17. Decisiones y trade-offs

- Python se justifica por OCR, embeddings y evaluación; Java conserva seguridad y dominio.
- No se usa framework de agentes porque no mejora este flujo acotado y elevaría el riesgo del plazo.
- La ingesta síncrona simplifica la jornada, aunque no es la arquitectura final para documentos grandes.
- Se comparte la instancia PostgreSQL pero cada servicio posee su esquema.
- No guardar el PDF reduce PII y alcance, a costa de no poder abrir o reprocesar el original.
- RRF cubre búsqueda híbrida de forma explicable; el reranking neuronal queda para una iteración medida.
- Las dos feature flags priorizan compatibilidad con la producción existente sobre activación inmediata.
