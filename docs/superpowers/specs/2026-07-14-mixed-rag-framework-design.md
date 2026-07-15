# Mixed RAG Framework Design

Fecha: 2026-07-14
Estado: aprobado para planificación

## Objetivo

Extender el vertical RAG ya implementado para que el proyecto demuestre, de manera práctica y verificable, experiencia con:

- OCR
- RAG documental
- pipeline custom
- LangChain
- LlamaIndex

sin sustituir ni degradar el pipeline actual que ya está validado.

## Decisión principal

Se mantienen dos motores dentro del mismo `rag-service`:

- `custom`: pipeline actual, propio, ya validado
- `framework`: nuevo pipeline basado en LlamaIndex para indexación/recuperación y LangChain para la cadena de respuesta grounded

Ambos motores deben convivir detrás del mismo contrato HTTP interno y poder elegirse por configuración y por una vista técnica de demostración.

## Por qué conviven y no se reemplaza uno por otro

El objetivo de producto y el objetivo de portfolio no son idénticos.

- Un único motor optimiza simplicidad operativa.
- Dos motores permiten demostrar criterio técnico, comparación y experiencia real con herramientas del mercado.

Mantener ambos permite defender:

- conocimiento de fundamentos, no solo uso de librerías
- capacidad de implementar un pipeline propio
- capacidad de integrar frameworks estándar
- comparación de trade-offs entre control, rapidez de desarrollo, observabilidad y mantenibilidad

## Alcance

### Incluido

- Nuevo motor `framework` dentro de `rag-service`
- Abstracción explícita de motor RAG con selección `custom|framework`
- Reutilización de OCR y extracción de PDF ya existentes
- Reutilización del almacenamiento PostgreSQL existente
- Implementación LlamaIndex para ingestión, nodos e índice/retrieval
- Implementación LangChain para construcción de la respuesta grounded
- Extensión de la respuesta con metadatos del motor usado
- Vista Angular técnica de demostración (`AI Lab` o equivalente)
- Comparativa visual básica entre motores
- Tests y smoke eval para ambos motores

### Excluido

- Sustitución total del pipeline actual
- LangGraph
- Reescritura de Spring fuera de lo necesario para aceptar el selector de motor
- Nueva infraestructura cloud
- Agentes autónomos

## Restricciones

- La ruta `custom` actual debe seguir siendo el baseline funcional y estable.
- La nueva ruta no debe romper el contrato actual de `/internal/v1/answers`.
- OCR sigue siendo compartido; no se duplica lógica de extracción si no es estrictamente necesario.
- El motor `framework` debe poder desactivarse por configuración.
- Se mantiene `GROQ_API_KEY` existente.
- No se toca Android.
- No se trabaja cloud.
- El sistema debe seguir siendo demostrable en local con Docker.

## Arquitectura

```text
Angular
  └─ AI Lab / RAG Console
        ├─ upload documento
        ├─ selector motor (custom | framework)
        ├─ retrieval inspector
        └─ grounded answer viewer

Spring Boot
  └─ proxy interno RAG
        ├─ mantiene contrato actual
        └─ reenvía ragEngine opcional al servicio Python

Python rag-service
  ├─ ingestión común
  │    ├─ PDF extraction
  │    ├─ OCR fallback
  │    └─ chunk drafts / page metadata
  ├─ custom engine
  │    ├─ embeddings actuales
  │    ├─ retrieval híbrido propio
  │    └─ generation grounded actual
  └─ framework engine
       ├─ LlamaIndex ingestion/index
       ├─ LlamaIndex retrieval
       └─ LangChain grounded answer chain
```

## Diseño de componentes

### 1. Contrato de motor

Se introduce un enum lógico:

- `custom`
- `framework`

El request interno de búsqueda/respuesta acepta un campo opcional:

```json
{
  "question": "¿Cómo repartir la proteína?",
  "topK": 5,
  "ragEngine": "framework"
}
```

Si no se envía, el comportamiento por defecto sigue siendo `custom`.

### 2. Ingesta común

OCR, parsing y chunking siguen siendo una única capa compartida, porque:

- es la parte que demuestra procesamiento documental real
- no añade valor duplicarla en frameworks
- reduce coste de mantenimiento

La salida de esta capa sirve a ambos motores:

- `custom` usa chunks/embeddings actuales
- `framework` convierte el material a `Document`/`Node` de LlamaIndex

### 3. Motor custom

No cambia de comportamiento salvo:

- exposición explícita como motor selectable
- añadido de metadato `ragEngine=custom`

### 4. Motor framework

#### LlamaIndex

Se usa para:

- modelado documental
- construcción de nodos
- almacenamiento/indexado asociado al documento
- retrieval documental

No se introduce una nueva base vectorial externa. La primera iteración debe reutilizar PostgreSQL/pgvector si el adaptador es razonable; si no, se permite un índice transitorio en memoria solo para la demo local, pero la recomendación es persistencia en PostgreSQL.

#### LangChain

Se usa para:

- plantillas de prompt
- cadena de respuesta grounded
- salida estructurada
- normalización de citas devueltas por el LLM

LangChain no sustituye la seguridad ni el boundary del servicio. Solo orquesta retrieval-context-answer dentro del motor `framework`.

## Respuesta unificada

Ambos motores deben devolver la misma forma:

- `answer`
- `groundingStatus`
- `citations`
- `traceId`
- `latencyMs`
- `promptVersion`
- `model`
- `ragEngine`

Se añade además un bloque técnico opcional para la demo:

- `retrievalMode`
- `retrievedChunkCount`

sin romper consumidores actuales.

## Vista visual de demostración

Se añade una vista Angular técnica separada del chat normal:

- nombre recomendado: `AI Lab`

Esta vista debe mostrar:

1. Ingesta documental
   - nombre del archivo
   - páginas
   - páginas con OCR
   - chunks
   - estado

2. Selector de motor
   - `custom`
   - `framework`

3. Inspector de retrieval
   - chunks recuperados
   - score
   - página
   - fuente documental

4. Respuesta grounded
   - respuesta final
   - citas visibles
   - snippet
   - grounding status

5. Comparativa básica
   - latencia
   - nº de candidatos o chunks
   - nº de citas
   - motor usado

## Valor demostrable

La mejora no es solo “hacer consultas a un LLM”.

La solución futura demuestra:

- OCR sobre PDFs reales
- recuperación desde conocimiento privado
- grounded answers con trazabilidad
- pipeline custom entendible de extremo a extremo
- integración práctica de frameworks estándar del mercado
- comparación entre enfoque artesanal y enfoque framework

## Testing

Se requieren al menos:

- tests unitarios del selector de motor
- tests unitarios del adapter LlamaIndex
- tests unitarios de la cadena LangChain
- tests de contrato HTTP con `ragEngine`
- smoke eval por motor
- prueba Angular de selector y render comparativo

## Definition of done

- El motor `custom` sigue pasando sus tests y smoke actual.
- Existe un motor `framework` seleccionable por request/config.
- Ambos motores responden el mismo contrato.
- La vista `AI Lab` permite elegir motor y ver diferencias visibles.
- Los smoke eval de ambos motores pasan.
- El proyecto puede demostrarse como experiencia práctica con OCR, RAG, LangChain y LlamaIndex.

## Implementación verificada

El adapter framework reutiliza la recuperación híbrida persistida en PostgreSQL y la expone mediante el contrato `BaseRetriever`, `TextNode` y `NodeWithScore` de LlamaIndex. La generación se orquesta como un `Runnable` de LangChain y conserva `GenerationProvider` como boundary de Groq. Así se evita duplicar almacenamiento y se mantienen comparables los dos motores.

La demo está disponible en `/ai-lab`. La verificación local de 2026-07-15 confirmó suite Python (82 tests), suite Spring (103 tests), suite Angular (25 tests), build de producción y smoke live de ambos motores con `valid_citation_rate=1.0`.
