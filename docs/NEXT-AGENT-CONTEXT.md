# Contexto para la próxima conversación

## Objetivo

Continuar la implementación del panel administrativo para gestionar documentación RAG de forma empresarial y mejorar las citas verificables del AI Lab.

## Documentos que debe leer el agente

1. `AGENTS.md` — reglas del repositorio.
2. `docs/superpowers/specs/2026-07-16-admin-knowledge-workflow-design.md` — especificación aprobada.
3. `docs/superpowers/plans/2026-07-16-admin-knowledge-workflow.md` — plan técnico por tareas.
4. `docs/2026-07-16-mixed-rag-framework-design.md` y el plan correspondiente, si están presentes.
5. `docs/LOCAL-RAG-STATUS.md` — estado de la prueba local RAG.
6. `docker-compose.yml`, `backend/src/main/resources/application.yml`, `web/src/environments/` y `rag-service/app/` — configuración actual.

## Estado actual

- `main` remoto contiene el vertical RAG dual-engine mediante PR #45.
- PR #46 contiene correcciones locales del stack Docker y la especificación; rama `fix/local-rag-stack`.
- Localmente funcionan PostgreSQL, Spring Boot, Angular y el servicio RAG con `docker compose --profile rag up -d --build`.
- El PDF de prueba procesa 9 páginas y 18 chunks.
- AI Lab responde con `custom` y `framework`, pero todavía muestra `CITAS: 0` y `GENERAL_FALLBACK`; la prioridad es devolver citas reales document/chunk/page.
- Se corrigieron Alembic (`RAG_DATABASE_URL`), `--no-sync`, `app.observability` y el build Angular local con `BUILD_CONFIG=development`.
- `web/angular.json` tiene un cambio local ajeno de analytics; conservarlo y no incluirlo accidentalmente.
- Rotar la clave Groq que fue expuesta durante la depuración y no subir `.env`.

## Forma de continuar

No tocar código hasta revisar la especificación y el plan. Implementar con TDD, una tarea por commit, empezando por modelo/migración y roles. Ejecutar backend, web y RAG después de cada bloque. Mantener `main` protegida: publicar mediante rama y Pull Request.
