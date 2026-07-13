# Spring RAG Integration Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Añadir a Spring un adaptador interno seguro para Python, endpoints documentales JWT, fallback controlado y persistencia de citas sin alterar los flujos actuales de perfil, macros, comidas, memorias o producción.

**Architecture:** `PythonRagClient` es un adapter HTTP separado del `RagService` de memorias existente. `KnowledgeService` valida/autoriza documentos y `AiCoachService` usa Python solo en su último branch; todas las respuestas se convierten a `AiCoachReply`, y `ChatService` persiste un JSONB opaco mediante `RagMetadataCodec`.

**Tech Stack:** Java 21, Spring Boot 3.5, Spring MVC `RestClient`, Jakarta Validation, Hibernate JSONB, Flyway V7, JUnit 5, Mockito, AssertJ y `MockRestServiceServer`.

## Global Constraints

- `app.rag.enabled=${RAG_ENABLED:false}`; producción queda apagada sin cambios en `application-prod.yml` ni `docker-compose.prod.yml`.
- Spring es el único límite público: deriva `userId` de `@AuthenticationPrincipal User` y nunca lo lee del request.
- Python recibe `X-Internal-Token`, `X-User-Id` y `X-Request-Id`; no recibe `userId`/`conversationId` en JSON.
- Separar timeout de answer (15 s) y upload OCR (120 s).
- Conservar `GroqClient`, `RagService`, `AiContextService`, `PendingAiAction*`, `SecurityConfig` y `pom.xml` salvo que un test demuestre una incompatibilidad real.
- Conservar el request de chat `{content}` y ampliar solo la respuesta.
- Un grounded inválido o sin citas activa Groq Java y se etiqueta `GENERAL_FALLBACK`.
- Los errores de upload se traducen al formato homogéneo existente; un fallo de chat no pierde el mensaje del usuario.
- No registrar preguntas, respuestas, chunks, tokens ni clave Groq.

---

## Mapa de archivos

**Create `backend/src/main/java/com/fitnesscoach/knowledge/`:**

- `RagConfiguration.java` — propiedades y dos `RestClient` con timeouts.
- `RagProperties.java` — flag, URL, token, límites y validación condicional.
- `PythonRagClient.java` — único adaptador HTTP interno.
- `RagAnswerRequest.java`, `RagHistoryMessage.java`, `RagAnswerResponse.java` — contrato answer.
- `CitationResponse.java`, `GroundingStatus.java` — contrato de trazabilidad.
- `KnowledgeDocumentResponse.java`, `KnowledgeStatusResponse.java` — API documental.
- `KnowledgeException.java`, `RagUnavailableException.java` — errores conocidos.
- `KnowledgeService.java`, `KnowledgeController.java` — caso de uso y API JWT.

**Create `backend/src/main/java/com/fitnesscoach/chat/`:**

- `AiCoachReply.java` — contenido + metadata.
- `RagMetadata.java` — representación tipada persistible.
- `RagMetadataCodec.java` — JSON `{}` legacy-safe.

**Create migration/test files:**

- `backend/src/main/resources/db/migration/V7__add_chat_message_rag_metadata.sql`
- `backend/src/test/java/com/fitnesscoach/knowledge/{RagPropertiesTest,PythonRagClientTest,KnowledgeServiceTest,KnowledgeControllerTest}.java`
- `backend/src/test/java/com/fitnesscoach/chat/{RagMetadataCodecTest,ChatMessageRagMetadataMappingTest}.java`

**Modify:**

- `backend/src/main/resources/application.yml`
- `backend/src/main/java/com/fitnesscoach/chat/{AiCoachService,ChatService,ChatMessage,MessageResponse}.java`
- `backend/src/main/java/com/fitnesscoach/exception/GlobalExceptionHandler.java`
- `backend/src/test/java/com/fitnesscoach/chat/{AiCoachServiceTest,ChatServiceTest}.java`

## Contratos Java

```java
public enum GroundingStatus {
  GROUNDED,
  NO_EVIDENCE,
  NO_DOCUMENTS,
  GENERAL_FALLBACK
}

public record CitationResponse(
    UUID documentId,
    String fileName,
    int page,
    long chunkId,
    String sourceId,
    String snippet,
    double score) {}

public record RagAnswerRequest(
    String question,
    String userContext,
    List<RagHistoryMessage> history,
    int topK) {}

public record RagAnswerResponse(
    String answer,
    GroundingStatus groundingStatus,
    List<CitationResponse> citations,
    UUID traceId,
    Long latencyMs,
    String promptVersion,
    String model) {}

public record RagMetadata(
    GroundingStatus groundingStatus,
    List<CitationResponse> citations,
    UUID traceId,
    Long latencyMs,
    String promptVersion,
    String model) {}

public record AiCoachReply(String content, RagMetadata metadata) {}
```

### Task J1: Propiedades validadas, DTOs y cliente interno

**Files:**

- Create: `backend/src/main/java/com/fitnesscoach/knowledge/RagProperties.java`
- Create: `backend/src/main/java/com/fitnesscoach/knowledge/RagConfiguration.java`
- Create: `backend/src/main/java/com/fitnesscoach/knowledge/PythonRagClient.java`
- Create: DTOs/excepciones de `knowledge/` listados arriba.
- Create: `backend/src/test/java/com/fitnesscoach/knowledge/RagPropertiesTest.java`
- Create: `backend/src/test/java/com/fitnesscoach/knowledge/PythonRagClientTest.java`

**Interfaces:**

- Consumes: contrato JSON de `contracts/rag/v1` y endpoints Python.
- Produces: `ready()`, `upload(userId,file)`, `listDocuments(userId)`, `answer(userId,request)`.

- [ ] **Step 1: Escribir tests RED de configuración**

```java
@Test
void allowsBlankTokenWhenDisabled() {
  RagProperties properties = properties(false, "");
  assertThat(properties.hasValidInternalToken()).isTrue();
}

@Test
void rejectsBlankTokenWhenEnabled() {
  RagProperties properties = properties(true, "");
  assertThat(properties.hasValidInternalToken()).isFalse();
}
```

El helper de test queda definido sin valores implícitos:

```java
private RagProperties properties(boolean enabled, String token) {
  return new RagProperties(
      enabled,
      URI.create("http://rag-service:8000"),
      token,
      Duration.ofSeconds(15),
      Duration.ofSeconds(120),
      DataSize.ofMegabytes(15),
      6,
      2000,
      6000,
      5);
}
```

- [ ] **Step 2: Escribir tests RED del cliente**

Con `MockRestServiceServer`, verificar:

```java
server.expect(requestTo("http://rag-service:8000/internal/v1/answers"))
    .andExpect(method(HttpMethod.POST))
    .andExpect(header("X-Internal-Token", "test-internal-token-32-characters"))
    .andExpect(header("X-User-Id", "7"))
    .andExpect(header("X-Request-Id", Matchers.matchesPattern(UUID_PATTERN)))
    .andExpect(jsonPath("$.userId").doesNotExist())
    .andExpect(jsonPath("$.conversationId").doesNotExist())
    .andExpect(jsonPath("$.history.length()").value(6))
    .andRespond(withSuccess(groundedFixture, MediaType.APPLICATION_JSON));
```

Añadir tests para multipart con filename, listado, `NO_EVIDENCE`, timeout, 400/413/422 y 5xx. En answer, 5xx/timeout produce `RagUnavailableException`; en upload, los 4xx conservan status/code mediante `KnowledgeException`.

- [ ] **Step 3: Ejecutar RED**

```powershell
./backend/mvnw.cmd -f ./backend/pom.xml -Dtest=RagPropertiesTest,PythonRagClientTest test
```

Expected: compilación FAIL por tipos inexistentes.

- [ ] **Step 4: Implementar propiedades**

```java
@Validated
@ConfigurationProperties(prefix = "app.rag")
public record RagProperties(
    boolean enabled,
    URI serviceUrl,
    String internalToken,
    Duration answerTimeout,
    Duration uploadTimeout,
    DataSize maxFileSize,
    int historyLimit,
    int messageMaxChars,
    int contextMaxChars,
    int topK) {

  @AssertTrue(message = "app.rag.internal-token must contain at least 32 characters when RAG is enabled")
  public boolean hasValidInternalToken() {
    return !enabled || (internalToken != null && internalToken.length() >= 32);
  }
}
```

`RagConfiguration` usa `@EnableConfigurationProperties(RagProperties.class)` y crea dos beans `ragAnswerRestClient` y `ragUploadRestClient`. Ambos comparten base URL; `SimpleClientHttpRequestFactory` usa connect timeout 3 s y read timeout 15/120 s respectivamente.

- [ ] **Step 5: Implementar DTOs defensivos**

Los constructores compactos convierten listas nulas en `List.of()` y copias inmutables. `RagAnswerResponse.isGrounded()` devuelve true solo si status `GROUNDED`, answer no blank y citations no vacías. `isAbstention()` solo acepta `NO_EVIDENCE|NO_DOCUMENTS`, answer nulo/blank y citas vacías.

```java
public record RagHistoryMessage(String role, String content) {}

public record RagAnswerRequest(
    String question, String userContext, List<RagHistoryMessage> history, int topK) {
  public RagAnswerRequest {
    history = history == null ? List.of() : List.copyOf(history);
  }
}

public record RagAnswerResponse(
    String answer,
    GroundingStatus groundingStatus,
    List<CitationResponse> citations,
    UUID traceId,
    Long latencyMs,
    String promptVersion,
    String model) {
  public RagAnswerResponse {
    citations = citations == null ? List.of() : List.copyOf(citations);
  }

  public boolean isGrounded() {
    return groundingStatus == GroundingStatus.GROUNDED
        && answer != null
        && !answer.isBlank()
        && !citations.isEmpty();
  }

  public boolean isAbstention() {
    return (groundingStatus == GroundingStatus.NO_EVIDENCE
            || groundingStatus == GroundingStatus.NO_DOCUMENTS)
        && (answer == null || answer.isBlank())
        && citations.isEmpty();
  }
}

public record KnowledgeDocumentResponse(
    UUID id,
    String fileName,
    String status,
    int pageCount,
    int ocrPageCount,
    int chunkCount,
    Instant createdAt) {}

public record KnowledgeStatusResponse(boolean enabled, boolean available) {}

public record RagErrorResponse(
    String timestamp,
    int status,
    String error,
    String code,
    String message,
    String path,
    UUID traceId) {}

public class KnowledgeException extends RuntimeException {
  private final HttpStatus status;
  private final String code;

  public KnowledgeException(HttpStatus status, String code, String message) {
    super(message);
    this.status = status;
    this.code = code;
  }

  public KnowledgeException(HttpStatus status, String code, String message, Throwable cause) {
    super(message, cause);
    this.status = status;
    this.code = code;
  }

  public HttpStatus status() { return status; }
  public String code() { return code; }
}

public class RagUnavailableException extends RuntimeException {
  public RagUnavailableException(String message) { super(message); }
  public RagUnavailableException(String message, Throwable cause) { super(message, cause); }
}
```

- [ ] **Step 6: Implementar `PythonRagClient`**

```java
public boolean ready();
public KnowledgeDocumentResponse upload(Long userId, MultipartFile file);
public List<KnowledgeDocumentResponse> listDocuments(Long userId);
public RagAnswerResponse answer(Long userId, RagAnswerRequest request);
```

Cada método genera un UUID request ID, añade los tres headers y nunca interpola `userId` en URL/body. `answer` aplica límites defensivos aunque el caller ya los respete. Para multipart, usar `ByteArrayResource` sobrescribiendo `getFilename()` con el nombre base.

- [ ] **Step 7: Ejecutar GREEN y commit**

```powershell
./backend/mvnw.cmd -f ./backend/pom.xml -Dtest=RagPropertiesTest,PythonRagClientTest test
git add backend/src/main/java/com/fitnesscoach/knowledge backend/src/test/java/com/fitnesscoach/knowledge/RagPropertiesTest.java backend/src/test/java/com/fitnesscoach/knowledge/PythonRagClientTest.java
git commit -m "feat(backend): add secured Python RAG client"
```

### Task J2: API Knowledge JWT y validación defensiva

**Files:**

- Create: `backend/src/main/java/com/fitnesscoach/knowledge/KnowledgeService.java`
- Create: `backend/src/main/java/com/fitnesscoach/knowledge/KnowledgeController.java`
- Create: `backend/src/test/java/com/fitnesscoach/knowledge/KnowledgeServiceTest.java`
- Create: `backend/src/test/java/com/fitnesscoach/knowledge/KnowledgeControllerTest.java`

**Interfaces:**

- Produces: `GET /api/v1/knowledge/status`, `POST/GET /api/v1/knowledge/documents`.

- [ ] **Step 1: Escribir tests RED del servicio**

```java
@Test
void disabledStatusNeverCallsPython() {
  when(properties.enabled()).thenReturn(false);
  assertThat(service.status()).isEqualTo(new KnowledgeStatusResponse(false, false));
  verifyNoInteractions(client);
}

@Test
void uploadForwardsOnlyAuthenticatedUser() {
  when(properties.enabled()).thenReturn(true);
  MockMultipartFile file = pdf("guide.pdf", "%PDF-1.7 valid");
  service.upload(17L, file);
  verify(client).upload(17L, file);
}

@Test
void rejectsSpoofedOrInvalidPdfBeforeClientCall() {
  MockMultipartFile file = new MockMultipartFile("file", "x.pdf", "application/pdf", "not-pdf".getBytes());
  assertThatThrownBy(() -> service.upload(17L, file))
      .isInstanceOf(KnowledgeException.class)
      .extracting("status").isEqualTo(HttpStatus.BAD_REQUEST);
  verifyNoInteractions(client);
}
```

Añadir MIME incorrecto, nombre sin `.pdf`, vacío, >15 MB, flag off/list/upload y ready false.

- [ ] **Step 2: Escribir test RED del controller**

Invocar el controller con `User.builder().id(17L).email("owner@example.test").build()` y un archivo válido; comprobar que llama `service.upload(17L,file)`. La firma del endpoint no contiene parámetro `userId`.

```java
@Test
void uploadUsesOnlyAuthenticatedPrincipalId() {
  User user = User.builder().id(17L).email("owner@example.test").build();
  MockMultipartFile file =
      new MockMultipartFile(
          "file", "guide.pdf", "application/pdf", "%PDF-1.7 valid".getBytes(UTF_8));
  KnowledgeDocumentResponse expected =
      new KnowledgeDocumentResponse(
          UUID.fromString("5d7a9fa4-bef7-4f7e-a88c-c5209862c942"),
          "guide.pdf",
          "READY",
          2,
          0,
          4,
          Instant.parse("2026-07-13T10:00:00Z"));
  when(service.upload(17L, file)).thenReturn(expected);

  assertThat(controller.upload(user, file)).isSameAs(expected);
  verify(service).upload(17L, file);
}
```

- [ ] **Step 3: Ejecutar RED**

```powershell
./backend/mvnw.cmd -f ./backend/pom.xml -Dtest=KnowledgeServiceTest,KnowledgeControllerTest test
```

- [ ] **Step 4: Implementar validación y flag**

```java
public KnowledgeStatusResponse status() {
  if (!properties.enabled()) return new KnowledgeStatusResponse(false, false);
  return new KnowledgeStatusResponse(true, client.ready());
}

public KnowledgeDocumentResponse upload(Long userId, MultipartFile file) {
  requireEnabled();
  validatePdf(file);
  return client.upload(userId, file);
}

public List<KnowledgeDocumentResponse> list(Long userId) {
  requireEnabled();
  return client.listDocuments(userId);
}

private void validatePdf(MultipartFile file) {
  String name = StringUtils.cleanPath(Objects.requireNonNullElse(file.getOriginalFilename(), ""));
  if (file.isEmpty()
      || file.getSize() > properties.maxFileSize().toBytes()
      || !MediaType.APPLICATION_PDF_VALUE.equals(file.getContentType())
      || !name.toLowerCase(Locale.ROOT).endsWith(".pdf")
      || name.contains("..")
      || name.chars().anyMatch(Character::isISOControl)) {
    throw new KnowledgeException(HttpStatus.BAD_REQUEST, "INVALID_PDF", "El archivo debe ser un PDF válido");
  }
  try (InputStream input = file.getInputStream()) {
    if (!Arrays.equals(input.readNBytes(5), "%PDF-".getBytes(StandardCharsets.US_ASCII))) {
      throw new KnowledgeException(HttpStatus.BAD_REQUEST, "INVALID_PDF", "El archivo debe ser un PDF válido");
    }
  } catch (IOException error) {
    throw new KnowledgeException(HttpStatus.BAD_REQUEST, "INVALID_PDF", "No se pudo leer el PDF", error);
  }
}
```

`validatePdf` exige contenido, tamaño ≤`maxFileSize`, content type `application/pdf`, nombre base terminado en `.pdf` y primeros cinco bytes `%PDF-`. Nunca registra filename completo si contiene caracteres de control.

- [ ] **Step 5: Implementar controller documentado**

```java
@RestController
@RequestMapping("/api/v1/knowledge")
@RequiredArgsConstructor
@Tag(name = "Knowledge", description = "Fuentes documentales privadas del coach")
@SecurityRequirement(name = "bearerAuth")
public class KnowledgeController {
  private final KnowledgeService knowledgeService;

  @GetMapping("/status")
  @Operation(summary = "Consultar disponibilidad del grounding documental")
  public KnowledgeStatusResponse status() {
    return knowledgeService.status();
  }

  @PostMapping(value = "/documents", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  @ResponseStatus(HttpStatus.CREATED)
  @Operation(summary = "Subir una fuente PDF privada")
  public KnowledgeDocumentResponse upload(
      @AuthenticationPrincipal User user, @RequestPart("file") MultipartFile file) {
    return knowledgeService.upload(user.getId(), file);
  }

  @GetMapping("/documents")
  @Operation(summary = "Listar fuentes PDF privadas")
  public List<KnowledgeDocumentResponse> list(@AuthenticationPrincipal User user) {
    return knowledgeService.list(user.getId());
  }
}
```

Anotar DTOs con `@Schema`. `SecurityConfig.anyRequest().authenticated()` ya protege estas rutas; no modificarlo.

- [ ] **Step 6: Ejecutar GREEN y commit**

```powershell
./backend/mvnw.cmd -f ./backend/pom.xml -Dtest=KnowledgeServiceTest,KnowledgeControllerTest test
git add backend/src/main/java/com/fitnesscoach/knowledge backend/src/test/java/com/fitnesscoach/knowledge
git commit -m "feat(backend): expose private knowledge documents"
```

### Task J3: Flyway V7 y codec JSONB legacy-safe

**Files:**

- Create: `backend/src/main/resources/db/migration/V7__add_chat_message_rag_metadata.sql`
- Create: `backend/src/main/java/com/fitnesscoach/chat/{RagMetadata,RagMetadataCodec,AiCoachReply}.java`
- Modify: `backend/src/main/java/com/fitnesscoach/chat/ChatMessage.java:28-34`
- Create: `backend/src/test/java/com/fitnesscoach/chat/{RagMetadataCodecTest,ChatMessageRagMetadataMappingTest}.java`

**Interfaces:**

- Produces: columna JSONB no nula, codec `{}` compatible y reply tipado.

- [ ] **Step 1: Escribir tests RED de round-trip y legado**

```java
@Test
void roundTripsGroundedMetadata() {
  RagMetadata original = groundedMetadata();
  assertThat(codec.read(codec.write(original))).isEqualTo(original);
}

@Test
void readsLegacyEmptyObjectAsEmptyMetadata() {
  RagMetadata metadata = codec.read("{}");
  assertThat(metadata.groundingStatus()).isNull();
  assertThat(metadata.citations()).isEmpty();
}

@Test
void rejectsGroundedMetadataWithoutCitations() {
  assertThatThrownBy(() -> codec.write(new RagMetadata(
      GroundingStatus.GROUNDED, List.of(), null, null, null, null)))
      .isInstanceOf(IllegalArgumentException.class);
}
```

El mapping test refleja `ChatMessage.ragMetadata` y exige `@JdbcTypeCode(SqlTypes.JSON)` + `columnDefinition="jsonb"`.

- [ ] **Step 2: Ejecutar RED**

```powershell
./backend/mvnw.cmd -f ./backend/pom.xml -Dtest=RagMetadataCodecTest,ChatMessageRagMetadataMappingTest test
```

- [ ] **Step 3: Crear migración exacta**

```sql
ALTER TABLE chat_messages
ADD COLUMN rag_metadata JSONB NOT NULL DEFAULT '{}'::jsonb;
```

- [ ] **Step 4: Implementar metadata y codec**

`RagMetadata.empty()` retorna status nulo/lista vacía/campos nulos. El constructor copia la lista. `RagMetadataCodec` usa el `ObjectMapper` inyectado; `read(null|blank|"{}")` retorna `empty()`, `write(null)` escribe `{}` y ambos errores Jackson se envuelven con mensajes sin payload.

```java
public record RagMetadata(
    GroundingStatus groundingStatus,
    List<CitationResponse> citations,
    UUID traceId,
    Long latencyMs,
    String promptVersion,
    String model) {
  public RagMetadata {
    citations = citations == null ? List.of() : List.copyOf(citations);
  }

  public static RagMetadata empty() {
    return new RagMetadata(null, List.of(), null, null, null, null);
  }
}
```

```java
@Component
@RequiredArgsConstructor
public class RagMetadataCodec {
  private final ObjectMapper objectMapper;

  public RagMetadata read(String json) {
    if (json == null || json.isBlank() || "{}".equals(json.strip())) return RagMetadata.empty();
    try {
      return objectMapper.readValue(json, RagMetadata.class);
    } catch (JsonProcessingException error) {
      throw new IllegalStateException("Stored RAG metadata is invalid", error);
    }
  }

  public String write(RagMetadata metadata) {
    if (metadata == null || metadata.equals(RagMetadata.empty())) return "{}";
    if (metadata.groundingStatus() == GroundingStatus.GROUNDED
        && metadata.citations().isEmpty()) {
      throw new IllegalArgumentException("Grounded metadata requires citations");
    }
    try {
      return objectMapper.writeValueAsString(metadata);
    } catch (JsonProcessingException error) {
      throw new IllegalStateException("RAG metadata cannot be serialized", error);
    }
  }
}
```

Añadir a `ChatMessage`:

```java
@JdbcTypeCode(SqlTypes.JSON)
@Column(name = "rag_metadata", nullable = false, columnDefinition = "jsonb")
@Builder.Default
private String ragMetadata = "{}";
```

En `@PrePersist`, si está null/blank, asignar `{}`.

- [ ] **Step 5: Implementar factories de reply**

```java
public record AiCoachReply(String content, RagMetadata metadata) {
  public static AiCoachReply plain(String content) {
    return new AiCoachReply(content, RagMetadata.empty());
  }

  public static AiCoachReply grounded(String content, RagAnswerResponse response) {
    if (!response.isGrounded()) throw new IllegalArgumentException("Grounded reply requires citations");
    return new AiCoachReply(
        content,
        new RagMetadata(
            GroundingStatus.GROUNDED,
            response.citations(),
            response.traceId(),
            response.latencyMs(),
            response.promptVersion(),
            response.model()));
  }

  public static AiCoachReply generalFallback(String content) {
    return new AiCoachReply(
        content, new RagMetadata(GroundingStatus.GENERAL_FALLBACK, List.of(), null, null, null, null));
  }

  public static AiCoachReply generalFallback(String content, RagAnswerResponse attempt) {
    return new AiCoachReply(
        content,
        new RagMetadata(
            GroundingStatus.GENERAL_FALLBACK,
            List.of(),
            attempt.traceId(),
            attempt.latencyMs(),
            attempt.promptVersion(),
            null));
  }
}
```

`grounded` rechaza respuestas sin citas. `generalFallback` siempre elimina citas y usa `GENERAL_FALLBACK`; cuando recibe intento conserva `traceId`, latencia y prompt version, pero deja `model` nulo para no atribuir el fallback Java al modelo documental.

- [ ] **Step 6: Ejecutar GREEN y commit**

```powershell
./backend/mvnw.cmd -f ./backend/pom.xml -Dtest=RagMetadataCodecTest,ChatMessageRagMetadataMappingTest test
git add backend/src/main/resources/db/migration/V7__add_chat_message_rag_metadata.sql backend/src/main/java/com/fitnesscoach/chat/RagMetadata.java backend/src/main/java/com/fitnesscoach/chat/RagMetadataCodec.java backend/src/main/java/com/fitnesscoach/chat/AiCoachReply.java backend/src/main/java/com/fitnesscoach/chat/ChatMessage.java backend/src/test/java/com/fitnesscoach/chat/RagMetadataCodecTest.java backend/src/test/java/com/fitnesscoach/chat/ChatMessageRagMetadataMappingTest.java
git commit -m "feat(backend): persist RAG message metadata"
```

### Task J4: Orquestación RAG y fallback sin romper HITL

**Files:**

- Modify: `backend/src/main/java/com/fitnesscoach/chat/AiCoachService.java:21-90`
- Modify: `backend/src/test/java/com/fitnesscoach/chat/AiCoachServiceTest.java`

**Interfaces:**

- Consumes: `PythonRagClient`, `RagProperties`, `AiCoachReply`.
- Produces: respuesta tipada conservando el orden de decisión actual.

- [ ] **Step 1: Actualizar tests existentes a `AiCoachReply` y escribir RED**

Conservar los tests de macros, comida y confirmación cambiando `String response` por `AiCoachReply response` y assertions sobre `response.content()`.

Añadir:

```java
@Test
void groundedQuestionUsesPythonAndKeepsCitations() {
  when(properties.enabled()).thenReturn(true);
  when(pythonRagClient.answer(eq(1L), any())).thenReturn(groundedResponse());
  AiCoachReply reply = aiCoachService.answer(1L, conversation, "qué dice la guía", List.of(), false);
  assertThat(reply.metadata().groundingStatus()).isEqualTo(GroundingStatus.GROUNDED);
  assertThat(reply.metadata().citations()).hasSize(1);
  verifyNoInteractions(groqClient);
}

@Test
void noEvidenceFallsBackToJavaGroqWithoutCitations() {
  when(properties.enabled()).thenReturn(true);
  when(pythonRagClient.answer(eq(1L), any())).thenReturn(noEvidenceResponse());
  when(groqClient.complete(any())).thenReturn("Respuesta general");
  AiCoachReply reply = aiCoachService.answer(1L, conversation, "pregunta", List.of(), false);
  assertThat(reply.content()).isEqualTo("Respuesta general");
  assertThat(reply.metadata().groundingStatus()).isEqualTo(GroundingStatus.GENERAL_FALLBACK);
  assertThat(reply.metadata().citations()).isEmpty();
}
```

Añadir disabled, timeout, `NO_DOCUMENTS`, grounded sin citas y asserts de que comida/macros/HITL nunca llaman a Python.

- [ ] **Step 2: Ejecutar RED**

```powershell
./backend/mvnw.cmd -f ./backend/pom.xml -Dtest=AiCoachServiceTest test
```

- [ ] **Step 3: Cambiar retorno sin reordenar branches**

Cambiar firma a:

```java
public AiCoachReply answer(
    Long userId,
    ChatConversation conversation,
    String userText,
    List<Map<String, String>> history,
    boolean hasPendingAction)
```

En cada branch de perfil/HITL/macros/comida, envolver su variable `text` llamando `AiCoachReply.plain(text)`. El último branch:

```java
if (!ragProperties.enabled()) {
  return AiCoachReply.generalFallback(
      groqClient.complete(buildMessages(context.prompt(), history, userText)));
}
try {
  RagAnswerRequest request = ragRequest(userText, context.prompt(), history);
  RagAnswerResponse rag = pythonRagClient.answer(userId, request);
  if (rag.isGrounded()) return AiCoachReply.grounded(rag.answer(), rag);
  if (rag.isAbstention()) {
    String fallback = groqClient.complete(buildMessages(context.prompt(), history, userText));
    return AiCoachReply.generalFallback(fallback, rag);
  }
  throw new RagUnavailableException("Invalid RAG response contract");
} catch (RagUnavailableException ex) {
  log.warn("RAG answer unavailable; using general fallback code={}", ex.code());
  return AiCoachReply.generalFallback(
      groqClient.complete(buildMessages(context.prompt(), history, userText)));
}
```

`ragRequest` trunca contexto a 6000, toma los seis últimos mensajes, trunca cada contenido a 2000 y fija topK 5. No incluir el texto actual en history.

- [ ] **Step 4: Ejecutar GREEN y commit**

```powershell
./backend/mvnw.cmd -f ./backend/pom.xml -Dtest=AiCoachServiceTest test
git add backend/src/main/java/com/fitnesscoach/chat/AiCoachService.java backend/src/test/java/com/fitnesscoach/chat/AiCoachServiceTest.java
git commit -m "feat(backend): route general coaching through grounded RAG"
```

### Task J5: Persistencia y contrato ampliado de chat

**Files:**

- Modify: `backend/src/main/java/com/fitnesscoach/chat/ChatService.java:40-95`
- Modify: `backend/src/main/java/com/fitnesscoach/chat/MessageResponse.java`
- Modify: `backend/src/test/java/com/fitnesscoach/chat/ChatServiceTest.java`

**Interfaces:**

- Produces: mensajes recargables con metadata y request de chat sin cambios.

- [ ] **Step 1: Escribir tests RED**

```java
@Test
void sendMessagePersistsAndReturnsGroundedMetadata() {
  when(aiCoachService.answer(any(), any(), any(), any(), anyBoolean()))
      .thenReturn(AiCoachReply.grounded("Respuesta [S1]", groundedResponse()));
  MessageResponse result = chatService.sendMessage(1L, 1L, new ChatRequest("pregunta"));
  ArgumentCaptor<ChatMessage> saved = ArgumentCaptor.forClass(ChatMessage.class);
  verify(messageRepo, times(2)).save(saved.capture());
  assertThat(saved.getAllValues().get(1).getRagMetadata()).contains("GROUNDED", "S1");
  assertThat(result.citations()).hasSize(1);
}

@Test
void listMessagesReadsLegacyEmptyMetadata() {
  when(messageRepo.findByConversationIdOrderByCreatedAtAsc(1L))
      .thenReturn(List.of(messageWithMetadata("{}")));
  MessageResponse result = chatService.listMessages(1L, 1L).getFirst();
  assertThat(result.groundingStatus()).isNull();
  assertThat(result.citations()).isEmpty();
}
```

Conservar rate limit y conversación ajena.

- [ ] **Step 2: Ejecutar RED**

```powershell
./backend/mvnw.cmd -f ./backend/pom.xml -Dtest=ChatServiceTest test
```

- [ ] **Step 3: Persistir reply tipado**

En `sendMessage`, sustituir `String reply` por `AiCoachReply reply`; guardar `reply.content()` y `ragMetadataCodec.write(reply.metadata())`. Al listar, usar `MessageResponse.from(message, ragMetadataCodec)`.

Limitar `buildHistory` a los seis mensajes anteriores más recientes, manteniendo orden cronológico:

```java
List<ChatMessage> previous = messageRepo.findByConversationIdOrderByCreatedAtAsc(conversationId)
    .stream().filter(message -> !message.getId().equals(latestUserMsg.getId())).toList();
return previous.stream()
    .skip(Math.max(0, previous.size() - 6L))
    .map(message -> Map.of("role", message.getRole().name(), "content", truncate(message.getContent(), 2000)))
    .toList();
```

- [ ] **Step 4: Ampliar response compatible**

```java
public record MessageResponse(
    Long id,
    MessageRole role,
    String content,
    Instant createdAt,
    GroundingStatus groundingStatus,
    List<CitationResponse> citations,
    UUID traceId,
    Long latencyMs,
    String promptVersion,
    String model) {

  static MessageResponse from(ChatMessage message, RagMetadataCodec codec) {
    RagMetadata metadata = codec.read(message.getRagMetadata());
    return new MessageResponse(
        message.getId(), message.getRole(), message.getContent(), message.getCreatedAt(),
        metadata.groundingStatus(), metadata.citations(), metadata.traceId(),
        metadata.latencyMs(), metadata.promptVersion(), metadata.model());
  }
}
```

- [ ] **Step 5: Ejecutar GREEN y commit**

```powershell
./backend/mvnw.cmd -f ./backend/pom.xml -Dtest=ChatServiceTest test
git add backend/src/main/java/com/fitnesscoach/chat/ChatService.java backend/src/main/java/com/fitnesscoach/chat/MessageResponse.java backend/src/test/java/com/fitnesscoach/chat/ChatServiceTest.java
git commit -m "feat(backend): return persistent RAG citations in chat"
```

### Task J6: Configuración, errores homogéneos, Swagger y verificación

**Files:**

- Modify: `backend/src/main/resources/application.yml:1-29`
- Modify: `backend/src/main/java/com/fitnesscoach/exception/GlobalExceptionHandler.java`
- Modify: `backend/src/test/java/com/fitnesscoach/config/OpenApiDocsIntegrationTest.java`
- Modify: `.github/workflows/backend-ci.yml`

**Interfaces:**

- Produces: defaults seguros, límites multipart y contrato Swagger comprobado.

- [ ] **Step 1: Escribir tests RED de errores y OpenAPI**

Añadir test MockMvc/handler que exige status/code para `400`, `413`, `422`, `503`. Ampliar OpenAPI integration test:

```java
mockMvc.perform(get("/v3/api-docs"))
    .andExpect(status().isOk())
    .andExpect(jsonPath("$.paths['/api/v1/knowledge/status']").exists())
    .andExpect(jsonPath("$.paths['/api/v1/knowledge/documents']").exists())
    .andExpect(jsonPath("$.components.schemas.MessageResponse").exists());
```

- [ ] **Step 2: Añadir configuración exacta**

```yaml
spring:
  servlet:
    multipart:
      max-file-size: 15MB
      max-request-size: 16MB

app:
  rag:
    enabled: ${RAG_ENABLED:false}
    service-url: ${RAG_SERVICE_URL:http://rag-service:8000}
    internal-token: ${RAG_INTERNAL_TOKEN:}
    answer-timeout: ${RAG_ANSWER_TIMEOUT:15s}
    upload-timeout: ${RAG_UPLOAD_TIMEOUT:120s}
    max-file-size: 15MB
    history-limit: 6
    message-max-chars: 2000
    context-max-chars: 6000
    top-k: 5
```

Integrar estos nodos en `application.yml` sin duplicar `spring`/`app`. No añadir overrides RAG a `application-prod.yml`; los defaults ya son seguros.

- [ ] **Step 3: Mapear errores conocidos**

`GlobalExceptionHandler` debe mapear `KnowledgeException` a su status/message, `RagUnavailableException` a 503 y `MaxUploadSizeExceededException` a 413. El body conserva `{timestamp,status,error,message,path}`; no exponer URL Python, stack trace ni código interno en el mensaje público. El código Python puede registrarse solo como campo técnico sin contenido.

```java
@ExceptionHandler(KnowledgeException.class)
public ResponseEntity<ErrorResponse> handleKnowledge(
    KnowledgeException ex, HttpServletRequest request) {
  log.warn("Knowledge request failed: code={}", ex.code());
  return build(ex.status(), ex.getMessage(), request.getRequestURI());
}

@ExceptionHandler(RagUnavailableException.class)
public ResponseEntity<ErrorResponse> handleRagUnavailable(
    RagUnavailableException ex, HttpServletRequest request) {
  log.warn("Document grounding unavailable");
  return build(
      HttpStatus.SERVICE_UNAVAILABLE,
      "La consulta documental no está disponible temporalmente",
      request.getRequestURI());
}

@ExceptionHandler(MaxUploadSizeExceededException.class)
public ResponseEntity<ErrorResponse> handleUploadLimit(
    HttpServletRequest request) {
  return build(
      HttpStatus.PAYLOAD_TOO_LARGE,
      "El PDF supera 15 MB",
      request.getRequestURI());
}
```

- [ ] **Step 4: Hacer CI explícitamente seguro**

En el env de `backend-ci.yml` añadir:

```yaml
RAG_ENABLED: 'false'
RAG_INTERNAL_TOKEN: ''
```

No añadir build/push Python ni cambiar el job de producción.

- [ ] **Step 5: Verificar suite focal y completa**

```powershell
./backend/mvnw.cmd -f ./backend/pom.xml -Dtest=RagPropertiesTest,PythonRagClientTest,KnowledgeServiceTest,KnowledgeControllerTest,RagMetadataCodecTest,ChatMessageRagMetadataMappingTest,AiCoachServiceTest,ChatServiceTest,OpenApiDocsIntegrationTest test
./backend/mvnw.cmd -f ./backend/pom.xml verify
git diff --exit-code -- backend/pom.xml backend/src/main/resources/application-prod.yml backend/src/main/java/com/fitnesscoach/config/SecurityConfig.java
```

Expected: `BUILD SUCCESS`; tres archivos protegidos sin diff.

- [ ] **Step 6: Commit**

```powershell
git add backend/src/main/resources/application.yml backend/src/main/java/com/fitnesscoach/exception/GlobalExceptionHandler.java backend/src/test/java/com/fitnesscoach/config/OpenApiDocsIntegrationTest.java .github/workflows/backend-ci.yml
git commit -m "test(backend): verify resilient RAG integration"
```
