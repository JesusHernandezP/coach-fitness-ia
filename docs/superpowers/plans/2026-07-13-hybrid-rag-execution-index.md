# Hybrid RAG Vertical Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Entregar en una jornada un recorrido vertical real `Angular → Spring Boot → Python RAG → PostgreSQL/pgvector → Groq`, con PDF/OCR, recuperación híbrida, citas persistentes, aislamiento por usuario y fallback compatible con producción.

**Architecture:** Angular solo consume la API JWT de Spring. Spring conserva autenticación, dominio, conversaciones, auditoría y HITL; llama a FastAPI mediante una red interna y headers confiables. Python posee únicamente el esquema `rag`, ingiere y recupera documentos, llama a Groq para respuestas documentales y devuelve evidencia validada.

**Tech Stack:** Angular 21.2, TypeScript 5.9, Java 21, Spring Boot 3.5, PostgreSQL 16 + pgvector, Python 3.11, FastAPI 0.139, sentence-transformers 5.6, `intfloat/multilingual-e5-small` (384d), Tesseract OCR, Groq `llama-3.3-70b-versatile`, Docker Compose y GitHub Actions.

## Global Constraints

- Reutilizar exclusivamente `GROQ_API_KEY` desde entorno; nunca copiar la clave a código, fixtures, logs, documentación o commits.
- Implementar cliente únicamente en Angular; no modificar `android/` ni sus workflows.
- No desplegar ni modificar infraestructura cloud; no modificar `docker-compose.prod.yml`.
- Mantener `RAG_ENABLED=false` por defecto en Spring y `ragEnabled=false` en `web/src/environments/environment.prod.ts`.
- Limitar upload síncrono a PDF, 15 MB y 50 páginas.
- Python no publica puerto al host; Spring es el único consumidor de `/internal/**`.
- Derivar `X-User-Id` únicamente del JWT validado por Spring; rechazar `userId` en body o query.
- Exigir `X-Internal-Token` y `X-Request-Id` en `/internal/**`; no registrar contenido, JWT ni secretos.
- Conservar el `RagService` Java actual de memorias; el nuevo cliente se denomina `PythonRagClient`.
- Mantener el orden actual de `AiCoachService`: perfil, HITL, macros, comida y finalmente pregunta general.
- Usar RRF únicamente para ordenar; abstener cuando no haya hit léxico y la similitud vectorial máxima sea menor que `RAG_MIN_VECTOR_SIMILARITY=0.78`, calibrable por evaluación.
- Un `GROUNDED` público siempre contiene al menos una cita validada; `GENERAL_FALLBACK` nunca contiene citas.
- TDD, commits Conventional Commits, `./mvnw verify`, `npm test -- --watch=false`, build Angular productivo y cobertura Python mínima de 70 %.

---

## Planes de trabajo

Este vertical se divide porque los tres subsistemas pueden implementarse y aprobarse de forma independiente contra contratos congelados:

1. [Python RAG Service](./2026-07-13-python-rag-service.md)
2. [Spring RAG Integration](./2026-07-13-spring-rag-integration.md)
3. [Angular RAG Experience](./2026-07-13-angular-rag-experience.md)
4. Las tareas de integración, documentación y demo de este documento.

Los agentes Python, Java y Angular empiezan después de completar el Task 1, cada uno en un worktree y rama propios para evitar carreras sobre el índice Git. El agente principal ejecuta Tasks 1–5, revisa cada carril y hace cherry-pick de commits aprobados en la rama coordinadora.

## Mapa de archivos compartidos

**Create:**

- `contracts/rag/v1/document-ready.json` — fixture canónico de documento ingerido.
- `contracts/rag/v1/answer-grounded.json` — fixture canónico de respuesta fundamentada.
- `contracts/rag/v1/answer-no-evidence.json` — fixture canónico de abstención.
- `scripts/start-rag-local.ps1` — genera token interno efímero y arranca Compose sin persistir el secreto.
- `scripts/rag-e2e-smoke.ps1` — recorre registro, perfil, upload, chat y persistencia de citas.
- `docs/adr/ADR-0001-hybrid-document-rag.md` — límites de confianza y trade-offs.
- `docs/demo/hybrid-rag-defense.md` — guion reproducible de defensa.

**Modify:**

- `docker-compose.yml` — `rag-migrate`, `rag-service` y perfil `rag-test`; sin puerto Python al host.
- `.env.example` — nombres y valores no secretos de configuración RAG.
- `.gitignore` — caches/temporales locales de Python, modelos y evaluación.
- `README.md` — stack real, arranque local y recorrido RAG.
- `CHANGELOG.md` — entrada `Unreleased` del vertical.
- `plan.md` — T-34 queda registrado junto con estos planes antes de iniciar ejecución.

## Contrato congelado

### Headers internos

```http
X-Internal-Token: shared-secret-with-at-least-32-chars
X-User-Id: 17
X-Request-Id: 4e6a54f8-58c6-4c3a-bf4f-f43a355e45a2
```

Los valores anteriores son ejemplos de forma: Spring sustituye el token por el secreto efímero del proceso, `17` por el identificador positivo extraído del JWT y el UUID por uno nuevo en cada llamada.

### Answer request

```json
{
  "question": "¿Qué recomienda la guía sobre proteína?",
  "userContext": "contexto fitness, máximo 6000 caracteres",
  "history": [
    {"role": "user", "content": "mensaje anterior, máximo 2000 caracteres"}
  ],
  "topK": 5
}
```

`history` tiene como máximo seis mensajes anteriores, no incluye la pregunta actual y solo admite roles `user` y `assistant`.

### Grounded answer response

```json
{
  "answer": "La guía recomienda repartir la proteína durante el día [S1].",
  "groundingStatus": "GROUNDED",
  "citations": [
    {
      "documentId": "5d7a9fa4-bef7-4f7e-a88c-c5209862c942",
      "fileName": "guia-nutricional.pdf",
      "page": 12,
      "chunkId": 81,
      "sourceId": "S1",
      "snippet": "Distribuya la ingesta de proteína entre las comidas principales.",
      "score": 0.031
    }
  ],
  "traceId": "1a42f2ca-1ea4-4b35-a78f-75927880c78c",
  "latencyMs": 842,
  "promptVersion": "rag-answer-v1",
  "model": "llama-3.3-70b-versatile"
}
```

### Abstention response

```json
{
  "answer": null,
  "groundingStatus": "NO_EVIDENCE",
  "citations": [],
  "traceId": "1a42f2ca-1ea4-4b35-a78f-75927880c78c",
  "latencyMs": 31,
  "promptVersion": "rag-answer-v1",
  "model": null
}
```

`NO_DOCUMENTS` usa la misma forma. Spring transforma ambos estados en una respuesta Groq Java con `groundingStatus=GENERAL_FALLBACK` y `citations=[]`.

### Document response

```json
{
  "id": "5d7a9fa4-bef7-4f7e-a88c-c5209862c942",
  "fileName": "guia-nutricional.pdf",
  "status": "READY",
  "pageCount": 18,
  "ocrPageCount": 2,
  "chunkCount": 64,
  "createdAt": "2026-07-13T10:00:00Z"
}
```

## Dependencias y checkpoints

```text
Task 1 contrato compartido
  ├── Python Tasks P1–P6 ──┐
  ├── Spring Tasks J1–J6 ──┼── Task 2 Compose ── Task 3 E2E ── Task 4 docs ── Task 5 gate final
  └── Angular Tasks A1–A5 ─┘
```

- Checkpoint 1: fixtures compartidos versionados y cada carril en RED contra su stub.
- Checkpoint 2: Python, Spring y Angular pasan sus suites aisladas.
- Checkpoint 3: upload real, pregunta, cita persistida, fallback y aislamiento pasan en Compose.
- Checkpoint 4: CI/config/docs/demo completos; producción continúa con flags apagados.

## Timebox de una jornada

```text
00:00–00:30  Task 1, fixtures y worktrees
00:30–04:30  P1–P6, J1–J5 y A1–A4 en paralelo contra stubs
04:30–05:00  revisión de carriles y cherry-picks
05:00–06:30  Compose, migraciones e integración real
06:30–07:15  aislamiento, abstención, persistencia y HITL E2E
07:15–08:00  CI, ADR, README y ensayo
08:00–10:00  margen para OCR/modelo/build y gate final
```

Si un checkpoint excede el timebox, recortar en este orden sin falsear el estado: detalles técnicos expandibles, botones HITL (se conserva confirmación por texto), listado múltiple, endpoint `/search` diagnóstico y snippet expandible. No recortar ingestión real, filtro por usuario, asociación página/chunk, cita validada, fallback etiquetado ni un smoke automatizado. Si OCR no está estable al final de la hora 6, el demo usa un PDF textual y la limitación OCR se declara explícitamente; nunca se marca como completado sin su test.

### Task 1: Aislar ejecución y congelar fixtures

**Files:**

- Create: `contracts/rag/v1/document-ready.json`
- Create: `contracts/rag/v1/answer-grounded.json`
- Create: `contracts/rag/v1/answer-no-evidence.json`

**Interfaces:**

- Consumes: especificación `docs/superpowers/specs/2026-07-13-hybrid-rag-vertical-design.md`.
- Produces: JSON exacto consumido por tests Python, Spring y Angular.

- [ ] **Step 1: Crear worktree aislado**

Invocar `superpowers:using-git-worktrees` y crear `feature/t-34-hybrid-rag-vertical` desde el commit que contiene estos planes. No trabajar directamente sobre `main`, `develop` ni el directorio de producción.

```powershell
git worktree add .worktrees/t34-vertical -b feature/t-34-hybrid-rag-vertical HEAD
Set-Location .worktrees/t34-vertical
git status --short --branch
```

Expected: rama `feature/t-34-hybrid-rag-vertical` y worktree limpio.

- [ ] **Step 2: Verificar la línea base sin imprimir secretos**

```powershell
git status --short --branch
$groqConfigured = (Get-Content .env | Where-Object { $_ -match '^GROQ_API_KEY=.{12,}$' }).Count -eq 1
if (-not $groqConfigured) { throw 'GROQ_API_KEY no está configurada en .env' }
git check-ignore .env
```

Expected: worktree limpio; `$groqConfigured=True`; `.env` aparece ignorado.

- [ ] **Step 3: Crear los tres fixtures con los JSON congelados de este documento**

Crear `contracts/rag/v1/document-ready.json`:

```json
{
  "id": "5d7a9fa4-bef7-4f7e-a88c-c5209862c942",
  "fileName": "guia-nutricional.pdf",
  "status": "READY",
  "pageCount": 18,
  "ocrPageCount": 2,
  "chunkCount": 64,
  "createdAt": "2026-07-13T10:00:00Z"
}
```

Crear `contracts/rag/v1/answer-grounded.json`:

```json
{
  "answer": "La guía recomienda repartir la proteína durante el día [S1].",
  "groundingStatus": "GROUNDED",
  "citations": [{
    "documentId": "5d7a9fa4-bef7-4f7e-a88c-c5209862c942",
    "fileName": "guia-nutricional.pdf",
    "page": 12,
    "chunkId": 81,
    "sourceId": "S1",
    "snippet": "Distribuya la ingesta de proteína entre las comidas principales.",
    "score": 0.031
  }],
  "traceId": "1a42f2ca-1ea4-4b35-a78f-75927880c78c",
  "latencyMs": 842,
  "promptVersion": "rag-answer-v1",
  "model": "llama-3.3-70b-versatile"
}
```

Crear `contracts/rag/v1/answer-no-evidence.json`:

```json
{
  "answer": null,
  "groundingStatus": "NO_EVIDENCE",
  "citations": [],
  "traceId": "1a42f2ca-1ea4-4b35-a78f-75927880c78c",
  "latencyMs": 31,
  "promptVersion": "rag-answer-v1",
  "model": null
}
```

- [ ] **Step 4: Validar sintaxis y claves**

```powershell
Get-ChildItem contracts/rag/v1/*.json | ForEach-Object { Get-Content -Raw $_ | ConvertFrom-Json | Out-Null }
rg -n 'userId|conversationId|GROQ_API_KEY|gsk_' contracts/rag/v1
```

Expected: los tres JSON parsean; `rg` no devuelve coincidencias.

- [ ] **Step 5: Commit**

```powershell
git add contracts/rag/v1
git commit -m "test: freeze hybrid RAG contracts"
```

- [ ] **Step 6: Crear tres worktrees de ejecución desde este commit**

Invocar `superpowers:using-git-worktrees` para crear:

```text
.worktrees/t34-python  → feature/t-34-rag-python
.worktrees/t34-spring  → feature/t-34-rag-spring
.worktrees/t34-angular → feature/t-34-rag-angular
```

Desde `.worktrees/t34-vertical`, ejecutar después de las validaciones exigidas por la skill:

```powershell
$contractCommit = git rev-parse HEAD
git worktree add ../t34-python -b feature/t-34-rag-python $contractCommit
git worktree add ../t34-spring -b feature/t-34-rag-spring $contractCommit
git worktree add ../t34-angular -b feature/t-34-rag-angular $contractCommit
git worktree list
```

Los tres parten del commit `test: freeze hybrid RAG contracts`. Entregar a cada agente la ruta absoluta de su worktree y su plan. Ningún agente usa `git add -A`; cada commit enumera sus archivos. Tras terminar un carril, el agente principal invoca `superpowers:requesting-code-review`, hace cherry-pick de los commits aprobados en `feature/t-34-hybrid-rag-vertical` y ejecuta su suite aislada antes del siguiente checkpoint.

### Task 2: Integrar Docker Compose local sin tocar producción

**Files:**

- Modify: `docker-compose.yml`
- Modify: `.env.example`
- Modify: `.gitignore`
- Create: `scripts/start-rag-local.ps1`

**Interfaces:**

- Consumes: imagen `rag-service`, `/readyz`, migración Alembic y propiedades Spring de los planes P/J.
- Produces: red interna `rag-service:8000`, misma DB y token efímero compartido.

- [ ] **Step 1: Escribir un test de configuración Compose que falla antes del cambio**

Run:

```powershell
docker compose config --services
```

Expected before implementation: no aparecen `rag-migrate`, `rag-service` ni `rag-test`.

- [ ] **Step 2: Añadir servicios locales**

Añadir exactamente esta forma a `docker-compose.yml`, manteniendo `postgres`, `backend`, `web` y `postgres_data` existentes:

```yaml
  rag-migrate:
    profiles: ["rag"]
    build:
      context: ./rag-service
      target: runtime
    command: ["uv", "run", "alembic", "upgrade", "head"]
    depends_on:
      postgres:
        condition: service_healthy
    environment:
      RAG_DATABASE_URL: postgresql://${POSTGRES_USER:-postgres}:${POSTGRES_PASSWORD:-changeme}@postgres:5432/${POSTGRES_DB:-fitnesscoach}

  rag-service:
    profiles: ["rag"]
    build:
      context: ./rag-service
      target: runtime
    depends_on:
      rag-migrate:
        condition: service_completed_successfully
    environment:
      RAG_DATABASE_URL: postgresql://${POSTGRES_USER:-postgres}:${POSTGRES_PASSWORD:-changeme}@postgres:5432/${POSTGRES_DB:-fitnesscoach}
      RAG_INTERNAL_TOKEN: ${RAG_INTERNAL_TOKEN:?RAG_INTERNAL_TOKEN is required}
      GROQ_API_KEY: ${GROQ_API_KEY}
      RAG_MODEL_LOCAL_FILES_ONLY: "true"
      RAG_MIN_VECTOR_SIMILARITY: ${RAG_MIN_VECTOR_SIMILARITY:-0.78}
      RAG_GROQ_TIMEOUT_SECONDS: ${RAG_GROQ_TIMEOUT_SECONDS:-15}
    expose:
      - "8000"
    healthcheck:
      test: ["CMD", "python", "-c", "import urllib.request; urllib.request.urlopen('http://localhost:8000/readyz')"]
      interval: 10s
      timeout: 5s
      retries: 12

  rag-test:
    profiles: ["test"]
    build:
      context: ./rag-service
      target: test
    depends_on:
      postgres:
        condition: service_healthy
    environment:
      RAG_DATABASE_URL: postgresql://${POSTGRES_USER:-postgres}:${POSTGRES_PASSWORD:-changeme}@postgres:5432/${POSTGRES_DB:-fitnesscoach}
      RAG_INTERNAL_TOKEN: test-internal-token-32-characters
      GROQ_API_KEY: test-not-called
      RAG_MODEL_LOCAL_FILES_ONLY: "true"
```

En `backend.environment` añadir:

```yaml
      RAG_ENABLED: ${RAG_ENABLED:-false}
      RAG_SERVICE_URL: http://rag-service:8000
      RAG_INTERNAL_TOKEN: ${RAG_INTERNAL_TOKEN:-}
```

No añadir `rag-service` a `backend.depends_on`: con el perfil `rag` inactivo, el Compose habitual debe seguir arrancando exactamente los servicios actuales. El launcher espera la salud del perfil antes del smoke. No realizar ningún cambio en `docker-compose.prod.yml`.

- [ ] **Step 3: Crear el launcher sin secreto persistente**

`scripts/start-rag-local.ps1` debe contener:

```powershell
$ErrorActionPreference = 'Stop'
if (-not $env:RAG_INTERNAL_TOKEN) {
  $bytes = [byte[]]::new(32)
  [Security.Cryptography.RandomNumberGenerator]::Fill($bytes)
  $env:RAG_INTERNAL_TOKEN = [Convert]::ToHexString($bytes)
}
$env:RAG_ENABLED = 'true'
docker compose --profile rag up -d --build --wait --wait-timeout 180
docker compose --profile rag ps
```

- [ ] **Step 4: Documentar variables no secretas**

Añadir a `.env.example`:

```dotenv
# RAG documental local; generar un valor aleatorio, no reutilizar en producción
RAG_ENABLED=false
RAG_SERVICE_URL=http://rag-service:8000
RAG_INTERNAL_TOKEN=replace-with-random-32-byte-token
RAG_MIN_VECTOR_SIMILARITY=0.78
RAG_GROQ_TIMEOUT_SECONDS=15
```

Añadir a `.gitignore`:

```gitignore
# Python / RAG
__pycache__/
*.py[cod]
.pytest_cache/
.ruff_cache/
.coverage
htmlcov/
.venv/
.hf-cache/
rag-service/evals/results/
```

- [ ] **Step 5: Verificar configuración y ausencia de exposición**

```powershell
$env:RAG_INTERNAL_TOKEN = 'compose-validation-token-32-chars'
docker compose --profile rag config --quiet
$config = docker compose --profile rag config
if ($config -match '8000:8000') { throw 'Python no debe publicar el puerto 8000' }
git diff --exit-code -- docker-compose.prod.yml
```

Expected: exit 0 y producción sin diff.

- [ ] **Step 6: Commit**

```powershell
git add docker-compose.yml .env.example .gitignore scripts/start-rag-local.ps1
git commit -m "chore: wire local hybrid RAG stack"
```

### Task 3: Ejecutar el recorrido E2E y demostrar aislamiento

**Files:**

- Create: `scripts/rag-e2e-smoke.ps1`
- Consume: `rag-service/evals/fitness-guide.pdf`

**Interfaces:**

- Consumes: API pública Spring y respuesta ampliada `MessageResponse`.
- Produces: comprobaciones automáticas de upload, grounding, persistencia, abstención y usuario B.

- [ ] **Step 1: Escribir el smoke con asserts explícitos**

El script debe:

1. Calcular `$timestamp = [DateTimeOffset]::UtcNow.ToUnixTimeMilliseconds()` y crear `$emailA = "rag-a-$($timestamp)@example.test"` y `$emailB = "rag-b-$($timestamp)@example.test"`.
2. Registrar ambos mediante `POST /api/v1/auth/register` y conservar solo los JWT en memoria.
3. Completar el perfil de A con `MALE`, 30, 170 cm, 80 kg, `MODERATELY_ACTIVE`, `STANDARD`, `LOSE`.
4. Subir `rag-service/evals/fitness-guide.pdf` como campo multipart `file`; exigir `status=READY`, `pageCount>=2` y `chunkCount>0`.
5. Crear una conversación para A y preguntar la cuestión positiva de `golden.jsonl`; exigir `GROUNDED`, una cita, página positiva y `traceId` UUID.
6. Volver a listar mensajes y exigir la misma cita, demostrando persistencia.
7. Preguntar una cuestión negativa; exigir `GENERAL_FALLBACK` y cero citas.
8. Completar perfil y conversación de B; preguntar el contenido exclusivo de A y exigir cero citas.
9. Contar `GET /api/v1/food-logs/today`, enviar `He comido 4 huevos`, exigir que todavía no aumente el conteo, enviar `sí, regístralo` y exigir exactamente una comida adicional. Esto demuestra que la IA no escribe sin confirmación humana.

El assert reutilizable debe ser:

```powershell
function Assert-That([bool]$Condition, [string]$Message) {
  if (-not $Condition) { throw $Message }
}
```

- [ ] **Step 2: Levantar y ejecutar**

```powershell
./scripts/start-rag-local.ps1
```

El launcher vuelve después de dejar los servicios en background; el smoke solo llama a Spring y no necesita conocer el token interno:

```powershell
./scripts/rag-e2e-smoke.ps1 -ApiBaseUrl http://localhost:8080/api/v1
```

Expected: resumen `PASS upload`, `PASS grounded`, `PASS persisted`, `PASS abstention`, `PASS isolation`, `PASS hitl`; exit 0.

- [ ] **Step 3: Ejecutar evaluación Python real**

```powershell
docker compose exec -T rag-service python -m evals.run_smoke --mode live
```

Expected: `page_hit_at_3 >= 0.80`, `valid_citation_rate = 1.00`, `abstention_rate = 1.00`, exit 0.

- [ ] **Step 4: Commit**

```powershell
git add scripts/rag-e2e-smoke.ps1
git commit -m "test: add hybrid RAG end-to-end smoke"
```

### Task 4: Documentar la arquitectura y la defensa

**Files:**

- Create: `docs/adr/ADR-0001-hybrid-document-rag.md`
- Create: `docs/demo/hybrid-rag-defense.md`
- Modify: `README.md`
- Modify: `CHANGELOG.md`

**Interfaces:**

- Consumes: métricas reales del Task 3.
- Produces: explicación defendible y comandos reproducibles.

- [ ] **Step 1: Escribir ADR**

El ADR debe contener `Contexto`, `Decisión`, `Límites de confianza`, `Alternativas descartadas`, `Consecuencias`, `Seguridad`, `Coste` y `Rollback`. Debe declarar explícitamente:

```text
Angular nunca llama a Python.
Spring deriva userId del JWT y conserva dominio/HITL.
Python posee solo el esquema rag.
RRF ordena; la evidencia se decide con señal léxica + similitud coseno calibrada.
RAG_ENABLED=false y ragEnabled=false permiten rollback sin migración destructiva.
```

- [ ] **Step 2: Escribir guion de defensa**

El guion debe usar el recorrido de siete minutos:

```text
00:00 problema y vacante
00:45 arquitectura y límites de confianza
01:30 upload PDF + OCR + chunks
02:30 pregunta grounded + cita por página
03:45 recarga y trazabilidad persistida
04:30 pregunta sin evidencia + fallback etiquetado
05:15 usuario B + aislamiento
06:00 comida + confirmación humana
06:40 métricas, CI, trade-offs y siguiente iteración
```

- [ ] **Step 3: Actualizar onboarding y changelog**

En `README.md`, corregir las referencias técnicas existentes a Angular `21.2` y Spring Boot `3.5`, y documentar `./scripts/start-rag-local.ps1`, servicios/URLs, flags y comandos de pruebas. En `CHANGELOG.md`, añadir bajo `Unreleased / Added` el vertical. Verificar que el T-34 ya versionado en `plan.md` sigue enlazando la especificación y los cuatro planes.

Añadir a `README.md` después de “Con Docker”:

````markdown
### Vertical documental RAG local

Requiere Docker, `GROQ_API_KEY` en `.env` y no necesita exponer Python al host.

```powershell
./scripts/start-rag-local.ps1
./scripts/rag-e2e-smoke.ps1 -ApiBaseUrl http://localhost:8080/api/v1
```

Spring conserva `RAG_ENABLED=false` por defecto y Angular conserva `ragEnabled=false` en producción. El recorrido local habilitado es Angular → Spring JWT → FastAPI interno → PostgreSQL/pgvector → Groq.
````

Añadir bajo `## [Unreleased]` en `CHANGELOG.md`:

```markdown
### Added

- Vertical documental RAG local con PDF/OCR, búsqueda híbrida, citas persistentes, aislamiento por usuario, evaluación y fallback seguro; permanece deshabilitado en producción.
```

- [ ] **Step 4: Comprobar documentación**

```powershell
rg -n 'GROQ_API_KEY=gsk_|RAG_INTERNAL_TOKEN=[A-Fa-f0-9]{32,}' README.md CHANGELOG.md plan.md docs scripts
rg -n 'Android|cloud|docker-compose.prod.yml' docs/adr/ADR-0001-hybrid-document-rag.md
```

Expected: primera búsqueda sin resultados; la segunda solo menciona elementos excluidos/no modificados.

- [ ] **Step 5: Commit**

```powershell
git add README.md CHANGELOG.md docs/adr docs/demo
git commit -m "docs: document hybrid RAG architecture and demo"
```

### Task 5: Gate final antes de declarar terminado

**Files:**

- Verify only; no production writes.

**Interfaces:**

- Consumes: tres planes completados y Tasks 1–4.
- Produces: evidencia reproducible de terminado.

- [ ] **Step 1: Verificar Python**

```powershell
docker compose --profile test run --rm rag-test uv run ruff check .
docker compose --profile test run --rm rag-test uv run ruff format --check .
docker compose --profile test run --rm rag-test uv run pytest --cov=app --cov-fail-under=70 -q
```

Expected: tres comandos con exit 0 y cobertura ≥70 %.

- [ ] **Step 2: Verificar Spring**

```powershell
./backend/mvnw.cmd -f ./backend/pom.xml verify
```

Expected: `BUILD SUCCESS`.

- [ ] **Step 3: Verificar Angular**

```powershell
Push-Location web
npm test -- --watch=false
npm run format:check
npm run build -- --configuration production
Pop-Location
```

Expected: tests, formato y build con exit 0; el bundle productivo no contiene navegación `Fuentes`.

- [ ] **Step 4: Verificar stack y E2E**

```powershell
$env:RAG_INTERNAL_TOKEN = 'final-verification-token-32-chars'
docker compose --profile rag config --quiet
docker compose --profile rag up -d --build --wait --wait-timeout 180
docker compose --profile rag ps
./scripts/rag-e2e-smoke.ps1 -ApiBaseUrl http://localhost:8080/api/v1
```

Expected: PostgreSQL, Python, Spring y Angular healthy; smoke exit 0.

- [ ] **Step 5: Auditar secretos, producción y worktree**

```powershell
git diff --exit-code origin/feature/t-33-dashboard-kpis -- docker-compose.prod.yml android
git grep -n -E 'gsk_[A-Za-z0-9]{10,}|RAG_INTERNAL_TOKEN=[A-Fa-f0-9]{32,}' -- ':!*.md'
git status --short
```

Expected: sin cambios en producción/Android, sin secretos y solo cambios intencionales.

- [ ] **Step 6: Solicitar revisión**

Invocar `superpowers:requesting-code-review`, corregir hallazgos bloqueantes, repetir Steps 1–5 y después invocar `superpowers:verification-before-completion` antes de afirmar que el vertical está terminado.

Entregar al reviewer este alcance exacto:

```text
Revisar T-34 contra docs/superpowers/specs/2026-07-13-hybrid-rag-vertical-design.md.
Bloquear por: fuga entre usuarios; secreto o contenido sensible en logs; cita no recuperada;
fallback que rompa chat; cambios en Android/cloud/docker-compose.prod.yml; flag productivo activo;
tests, builds o smoke fallando. Reportar archivo:línea y severidad.
```
