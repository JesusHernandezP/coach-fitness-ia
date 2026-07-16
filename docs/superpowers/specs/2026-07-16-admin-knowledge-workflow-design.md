# Panel administrativo para conocimiento RAG

## Objetivo

Añadir un flujo empresarial sencillo para gestionar documentación del RAG sin permitir que los usuarios finales modifiquen el conocimiento global. El sistema demostrará autenticación, autorización por roles, trazabilidad, estados de procesamiento y publicación controlada.

## Alcance

- Dos roles: `USER` y `ADMIN`.
- Panel Angular protegido en `/admin/knowledge`.
- Subida de PDFs por administradores.
- Lista de documentos con estado, versión, hash, autor, fechas, páginas y chunks.
- Activación, desactivación y archivado de fuentes.
- Procesamiento RAG: validación, extracción/OCR, chunking, embeddings y PGVector.
- Auditoría mínima de operaciones administrativas.
- Los usuarios finales solo consultan fuentes `READY` y activas.

Quedan fuera de esta fase el multi-tenancy, permisos por documento, aprobaciones multinivel, almacenamiento cloud y el pipeline documental desde Git.

## Roles y seguridad

El JWT incluirá el rol. Spring Security protegerá los endpoints administrativos con autorización `ADMIN`. El frontend ocultará el panel a usuarios normales, pero la seguridad real estará en el backend. Un `USER` nunca podrá modificar conocimiento global.

## Estados

```text
UPLOADED → PROCESSING → READY
                    ↘ FAILED
READY → ARCHIVED
```

Solo documentos `READY` y no archivados participan en la recuperación semántica. Los fallidos conservan el error para diagnóstico y reintento.

## Flujo

```text
Admin Angular → Spring Boot protegido → Python RAG → extracción/OCR → chunks → embeddings → PGVector
                                      ↑ estado, métricas y auditoría
```

La respuesta RAG conservará referencias a documento y chunk para que AI Lab muestre citas. Sin evidencia suficiente, el sistema se abstendrá o marcará la respuesta como no fundamentada.

## Modelo mínimo

El documento almacenará identificador, nombre original, hash SHA-256, versión, estado, creador, fechas, páginas, chunks, indicador OCR, error y activación. La auditoría almacenará actor, acción, recurso, resultado, fecha y metadatos seguros; nunca secretos ni el PDF completo.

## API propuesta

```text
POST   /api/v1/admin/knowledge/documents
GET    /api/v1/admin/knowledge/documents
GET    /api/v1/admin/knowledge/documents/{id}
POST   /api/v1/admin/knowledge/documents/{id}/activate
POST   /api/v1/admin/knowledge/documents/{id}/archive
POST   /api/v1/admin/knowledge/documents/{id}/retry
GET    /api/v1/admin/knowledge/audit
```

La recuperación pública filtrará automáticamente por fuentes activas y listas. Activación y reintento serán idempotentes cuando sea posible.

## Errores y observabilidad

- PDF inválido, demasiado grande o duplicado: `400`.
- Usuario sin rol: `403`.
- Documento inexistente: `404`.
- Error de ingestión: estado `FAILED` con código y trazabilidad.
- RAG no disponible: respuesta degradada o abstención explícita, nunca una cita inventada.

Se medirán tiempo de ingestión, páginas, chunks, latencia de recuperación, tasa de citas válidas y tasa de abstención.

## Aceptación

1. Un usuario normal no accede al panel ni a endpoints admin.
2. Un administrador sube un PDF válido.
3. El documento termina en `READY` o `FAILED` tras procesamiento.
4. Un documento `READY` aparece en AI Lab y aporta citas verificables.
5. Un documento archivado deja de recuperarse.
6. Un fallo muestra el error y permite reintentar.
7. La auditoría identifica actor, acción y documento.
8. Hay tests de autorización, estados, duplicados y contrato Spring/Python.

## Evolución

La documentación oficial podrá gestionarse desde Git mediante Pull Requests y CI/CD que promueva índices de staging a producción. El panel seguirá sirviendo para cargas operativas controladas.
