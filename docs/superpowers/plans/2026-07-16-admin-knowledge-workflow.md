# Admin Knowledge Workflow Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Implement a secure, auditable administrator workflow for uploading, processing, publishing and archiving RAG documents.

**Architecture:** Spring Boot owns authentication, roles, document metadata and the admin API. Python owns PDF ingestion and PGVector indexing. Angular provides the protected admin view; public retrieval only uses active `READY` documents.

**Tech Stack:** Java 21/Spring Boot 3.3, Spring Security/JWT, PostgreSQL/Flyway, Python 3.11/FastAPI/Alembic/PGVector, Angular 18, Docker Compose, GitHub Actions.

## Global Constraints

- Keep roles limited to `USER` and `ADMIN` in this phase.
- Never expose `.env`, API keys or PDF contents in logs.
- Enforce authorization in Spring Security; frontend guards are convenience only.
- Preserve citations and abstention behavior; never fabricate evidence.
- Keep public retrieval restricted to active `READY` documents.
- Use TDD and run backend, RAG and web checks before each merge.

---

### Task 1: Establish the domain model and migrations

**Files:**
- Create: `backend/src/main/java/com/fitnesscoach/knowledge/KnowledgeDocument.java`
- Create: `backend/src/main/java/com/fitnesscoach/knowledge/KnowledgeDocumentStatus.java`
- Create: `backend/src/main/java/com/fitnesscoach/knowledge/KnowledgeAuditEvent.java`
- Create: `backend/src/main/resources/db/migration/V__knowledge_admin_workflow.sql` (use the next Flyway version)
- Test: `backend/src/test/java/com/fitnesscoach/knowledge/KnowledgeDocumentRepositoryTest.java`

- [ ] Write repository tests for status filtering, SHA-256 duplicate detection and archive behavior.
- [ ] Add the migration with document metadata, status, version, hash, actor, processing metrics and audit rows.
- [ ] Add JPA entities and repositories with indexes on `(status, active)` and `sha256`.
- [ ] Run `./mvnw.cmd -q -Dtest=KnowledgeDocumentRepositoryTest test` and commit `feat: add knowledge document domain`.

### Task 2: Add ADMIN role and authorization

**Files:**
- Modify: existing user/entity, JWT claims and security configuration files discovered under `backend/src/main/java/com/fitnesscoach/auth` and `backend/src/main/java/com/fitnesscoach/security`.
- Test: existing security tests plus `backend/src/test/java/com/fitnesscoach/security/AdminAuthorizationTest.java`.

- [ ] Add `USER` as the default role and `ADMIN` as an explicit role; preserve existing users through a migration default.
- [ ] Include the role in issued JWT claims and map it to `GrantedAuthority`.
- [ ] Protect `/api/v1/admin/**` with `hasRole('ADMIN')`.
- [ ] Test anonymous `401`, normal user `403`, and admin `200/201` responses.
- [ ] Run the focused security tests and commit `feat: secure admin role`.

### Task 3: Implement admin document API and state transitions

**Files:**
- Create: `backend/src/main/java/com/fitnesscoach/knowledge/AdminKnowledgeController.java`
- Create: `backend/src/main/java/com/fitnesscoach/knowledge/AdminKnowledgeService.java`
- Create: request/response DTOs in `backend/src/main/java/com/fitnesscoach/knowledge/dto/`
- Test: `backend/src/test/java/com/fitnesscoach/knowledge/AdminKnowledgeServiceTest.java`

- [ ] Test upload validation for PDF type, 15 MB limit and duplicate hash.
- [ ] Implement `POST /api/v1/admin/knowledge/documents` returning `201` with `UPLOADED`.
- [ ] Implement list/detail, activate, archive and retry endpoints with legal transition checks.
- [ ] Forward accepted files to the Python service using the existing internal token contract.
- [ ] Map failures to `FAILED` with a safe error code and audit event.
- [ ] Run focused tests and commit `feat: add admin knowledge api`.

### Task 4: Make Python ingestion return durable metadata and citations

**Files:**
- Modify: `rag-service/app/routes/documents.py`, `rag-service/app/services.py`, `rag-service/app/repository.py`, `rag-service/app/routes/answers.py`.
- Modify: `rag-service/migrations/env.py` and add the next Alembic migration if schema changes.
- Test: `rag-service/tests/test_ingestion_metadata.py`, `rag-service/tests/test_citations.py`.

- [ ] Test successful ingestion metadata: pages, OCR flag, chunks and document version.
- [ ] Test failed ingestion returns a stable error code and does not create active chunks.
- [ ] Store source document ID and chunk ID in retrieval results.
- [ ] Return citation objects containing document name, page/chunk and excerpt.
- [ ] Return `abstention` when similarity is below the configured threshold or no citation survives validation.
- [ ] Run `pytest -q` and commit `feat: return grounded rag citations`.

### Task 5: Connect Spring status updates and public filtering

**Files:**
- Modify: `backend/src/main/java/com/fitnesscoach/knowledge/PythonRagClient.java`, `KnowledgeService.java` and chat DTOs/services.
- Test: `backend/src/test/java/com/fitnesscoach/knowledge/KnowledgeWorkflowIntegrationTest.java`.

- [ ] Test `UPLOADED → PROCESSING → READY` and `PROCESSING → FAILED` callbacks or synchronous equivalent.
- [ ] Ensure public search/chat ignores archived and non-READY sources.
- [ ] Propagate citation arrays, retrieval metrics and abstention status to Angular.
- [ ] Run the Spring integration test and commit `feat: enforce published knowledge states`.

### Task 6: Build the Angular admin panel

**Files:**
- Create: `web/src/app/features/admin-knowledge/admin-knowledge.component.ts`
- Create: `web/src/app/features/admin-knowledge/admin-knowledge.service.ts`
- Modify: `web/src/app/app.routes.ts`, shell navigation and auth guard utilities.
- Test: `web/src/app/features/admin-knowledge/admin-knowledge.component.spec.ts`.

- [ ] Add an admin route guarded by both authentication and role.
- [ ] Render upload control, document table, status badges, metrics, error text and actions.
- [ ] Poll or refresh document status after upload; disable activation until `READY`.
- [ ] Render citation cards in AI Lab and show abstention clearly.
- [ ] Run `npm test -- --watch=false --browsers=ChromeHeadless` and production build; commit `feat: add admin knowledge panel`.

### Task 7: Add end-to-end workflow and observability

**Files:**
- Create: `scripts/smoke-admin-knowledge.ps1`.
- Modify: `docker-compose.yml`, `.env.example`, API/RAG documentation and OpenAPI annotations.
- Test: Docker Compose profile `rag` and the smoke script.

- [ ] Start PostgreSQL, backend, web and RAG with `docker compose --profile rag up -d --build`.
- [ ] Register/login an admin, upload the sample PDF, wait for `READY`, activate it and query AI Lab.
- [ ] Verify citations are non-empty, archived documents disappear, and failed processing is retryable.
- [ ] Record latency, chunks, citation validity and abstention in the smoke output.
- [ ] Run backend verify, web tests/build and RAG tests; commit `test: verify admin knowledge workflow`.

### Task 8: Documentation and production handoff

**Files:**
- Modify: `docs/superpowers/specs/2026-07-16-admin-knowledge-workflow-design.md` and relevant README/deployment docs.
- Create: `docs/knowledge-admin-runbook.md`.

- [ ] Document how to create the first admin safely, upload/review/archive a source and rotate secrets.
- [ ] Document cost drivers: LLM tokens, embeddings, storage, OCR and compute time; include local/free-tier guidance.
- [ ] Add a defense script explaining architecture, trade-offs, tests and limitations.
- [ ] Run the full verification checklist and commit `docs: add knowledge admin runbook`.
