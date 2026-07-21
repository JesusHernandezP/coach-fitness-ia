# Estado local — RAG dual-engine

## Situación

La aplicación arranca con Docker usando `docker compose --profile rag up -d`.
PostgreSQL, Spring Boot, Angular y el servicio Python RAG quedan disponibles.

La vista Angular `http://localhost:4200/ai-lab` permite cargar un PDF, seleccionar
los motores `custom` y `framework`, ejecutar la misma pregunta y comparar latencia,
chunks recuperados y respuesta. La prueba realizada con
`guia_entrenamiento_rag.pdf` procesó 9 páginas y 18 chunks.

## Correcciones locales incorporadas

- La migración Alembic lee `RAG_DATABASE_URL` y usa `--no-sync` en Docker.
- Se añadió el manejador de validación HTTP y el módulo de observabilidad que
  necesitaba el servicio RAG para arrancar.
- La imagen web acepta `BUILD_CONFIG`; Docker Compose usa `development` para que
  Angular local apunte a `localhost:8080`, mientras producción conserva `production`.

## Pendiente para la próxima sesión

- Mejorar la devolución de citas: la prueba responde y recupera 5 chunks, pero
  muestra `CITAS: 0` y `GENERAL_FALLBACK`.
- Revisar y probar de nuevo ambos motores con evidencias citables.
- Subir el commit de esta corrección mediante PR a `main` (la rama está protegida).
- Rotar la clave de Groq local que fue expuesta durante la depuración y no publicar
  `.env`.

## Comandos útiles

```powershell
docker compose --profile rag up -d --build
docker compose --profile rag ps
```
