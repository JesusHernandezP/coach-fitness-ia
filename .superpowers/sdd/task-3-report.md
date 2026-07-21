changed files
- `backend/src/main/java/com/fitnesscoach/knowledge/AdminKnowledgeController.java`
- `backend/src/main/java/com/fitnesscoach/knowledge/AdminKnowledgeService.java`
- `backend/src/main/java/com/fitnesscoach/knowledge/PythonRagClient.java`
- `backend/src/main/java/com/fitnesscoach/knowledge/dto/AdminKnowledgeDocumentResponse.java`
- `backend/src/test/java/com/fitnesscoach/knowledge/AdminKnowledgeServiceTest.java`

tests executed with exact commands/results
- `cd backend && ./mvnw -q "-Dtest=AdminKnowledgeServiceTest,PythonRagClientTest" test` → PASS
- `cd backend && ./mvnw -q "-Dtest=KnowledgeServiceTest,KnowledgeControllerTest,PythonRagClientTest,KnowledgeDocumentRepositoryTest,AdminKnowledgeServiceTest" test` → PASS

spec verdict
- Implemented `/api/v1/admin/knowledge/documents` upload/list/detail/activate/archive/retry endpoints.
- Added legal transition checks:
  - `READY -> active=true` via activate
  - `* -> ARCHIVED` except already archived
  - `FAILED -> UPLOADED` via retry
  - illegal transitions return `409 ILLEGAL_DOCUMENT_TRANSITION`
- Added duplicate SHA-256 detection, reused PDF validation constraints, and forwarded accepted uploads/retries to the Python service with the internal-token header contract.
- Upstream upload/retry failures now mark the local document `FAILED`, store a safe error code, and write an audit event.

concerns
- No frontend changes were made, so no web test command was run for this task.
- The admin upload flow intentionally returns local `UPLOADED` state even when Python accepts the file, because document metadata/status reconciliation is deferred to the later knowledge-processing task.
