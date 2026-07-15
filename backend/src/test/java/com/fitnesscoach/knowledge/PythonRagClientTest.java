package com.fitnesscoach.knowledge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.ExpectedCount.once;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.util.unit.DataSize;
import org.springframework.web.client.RestClient;

class PythonRagClientTest {

  private static final Pattern UUID_PATTERN =
      Pattern.compile("[0-9a-f]{8}-[0-9a-f]{4}-[1-5][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}");

  private final ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();
  private MockRestServiceServer answerServer;
  private MockRestServiceServer uploadServer;
  private PythonRagClient client;

  @BeforeEach
  void setUp() {
    RestClient.Builder answerBuilder = RestClient.builder();
    RestClient.Builder uploadBuilder = RestClient.builder();
    answerServer = MockRestServiceServer.bindTo(answerBuilder).build();
    uploadServer = MockRestServiceServer.bindTo(uploadBuilder).build();
    RagProperties properties = properties();
    client =
        new PythonRagClient(
            answerBuilder.baseUrl(properties.serviceUrl().toString()).build(),
            uploadBuilder.baseUrl(properties.serviceUrl().toString()).build(),
            properties,
            objectMapper);
  }

  @Test
  void answerSendsTrustedHeadersBoundsInputAndMapsGroundedFixture() throws Exception {
    List<RagHistoryMessage> history = new ArrayList<>();
    for (int index = 0; index < 8; index++) {
      history.add(new RagHistoryMessage(index % 2 == 0 ? "user" : "assistant", "x".repeat(2100)));
    }
    RagAnswerRequest request = new RagAnswerRequest("q".repeat(2100), "c".repeat(6100), history, 8);

    answerServer
        .expect(once(), requestTo("http://rag-service:8000/internal/v1/answers"))
        .andExpect(method(HttpMethod.POST))
        .andExpect(header("X-Internal-Token", properties().internalToken()))
        .andExpect(header("X-User-Id", "7"))
        .andExpect(this::assertRequestId)
        .andExpect(this::assertBoundedAnswerBody)
        .andRespond(withSuccess(fixture("answer-grounded.json"), MediaType.APPLICATION_JSON));

    RagAnswerResponse response = client.answer(7L, request);

    assertThat(response.isGrounded()).isTrue();
    assertThat(response.citations())
        .singleElement()
        .satisfies(
            citation -> {
              assertThat(citation.sourceId()).isEqualTo("S1");
              assertThat(citation.page()).isEqualTo(12);
            });
    assertThat(response.traceId())
        .isEqualTo(UUID.fromString("1a42f2ca-1ea4-4b35-a78f-75927880c78c"));
    assertThat(response.ragEngine()).isEqualTo("custom");
    assertThat(response.retrievalMode()).isEqualTo("hybrid");
    assertThat(response.retrievedChunkCount()).isEqualTo(3);
    answerServer.verify();
  }

  @Test
  void answerMapsNoEvidenceAsValidAbstention() throws Exception {
    answerServer
        .expect(requestTo("http://rag-service:8000/internal/v1/answers"))
        .andRespond(withSuccess(fixture("answer-no-evidence.json"), MediaType.APPLICATION_JSON));

    RagAnswerResponse response =
        client.answer(7L, new RagAnswerRequest("question", "context", List.of(), 5));

    assertThat(response.isAbstention()).isTrue();
    assertThat(response.citations()).isEmpty();
    answerServer.verify();
  }

  @Test
  void forwardsFrameworkEngineToPythonRagService() throws Exception {
    answerServer
        .expect(requestTo("http://rag-service:8000/internal/v1/answers"))
        .andExpect(
            request -> {
              JsonNode json =
                  objectMapper.readTree(((MockClientHttpRequest) request).getBodyAsString());
              assertThat(json.get("ragEngine").asText()).isEqualTo("framework");
            })
        .andRespond(withSuccess(fixture("answer-no-evidence.json"), MediaType.APPLICATION_JSON));

    client.answer(7L, new RagAnswerRequest("question", "context", List.of(), 5, "framework"));

    answerServer.verify();
  }

  @Test
  void uploadSendsMultipartFilenameAndMapsDocumentFixture() throws Exception {
    MockMultipartFile file =
        new MockMultipartFile(
            "file", "guide.pdf", MediaType.APPLICATION_PDF_VALUE, "%PDF-1.7".getBytes());
    uploadServer
        .expect(requestTo("http://rag-service:8000/internal/v1/documents"))
        .andExpect(method(HttpMethod.POST))
        .andExpect(header("X-User-Id", "17"))
        .andExpect(
            request -> {
              assertThat(request.getHeaders().getContentType())
                  .isNotNull()
                  .satisfies(type -> assertThat(type.toString()).startsWith("multipart/form-data"));
              String body = ((MockClientHttpRequest) request).getBodyAsString();
              assertThat(body)
                  .contains("name=\"file\"")
                  .contains("filename=\"guide.pdf\"")
                  .contains("Content-Type: application/pdf");
            })
        .andRespond(withSuccess(fixture("document-ready.json"), MediaType.APPLICATION_JSON));

    KnowledgeDocumentResponse response = client.upload(17L, file);

    assertThat(response.status()).isEqualTo("READY");
    assertThat(response.pageCount()).isEqualTo(18);
    uploadServer.verify();
  }

  @Test
  void listDocumentsMapsPrivateUserDocuments() throws Exception {
    uploadServer
        .expect(requestTo("http://rag-service:8000/internal/v1/documents"))
        .andExpect(method(HttpMethod.GET))
        .andExpect(header("X-User-Id", "17"))
        .andRespond(
            withSuccess("[" + fixture("document-ready.json") + "]", MediaType.APPLICATION_JSON));

    assertThat(client.listDocuments(17L))
        .singleElement()
        .extracting("fileName")
        .isEqualTo("guia-nutricional.pdf");
    uploadServer.verify();
  }

  @ParameterizedTest
  @CsvSource({
    "400,INVALID_PDF,El archivo debe ser un PDF valido",
    "413,FILE_TOO_LARGE,El PDF supera 15 MB",
    "422,NO_EXTRACTABLE_TEXT,El PDF no se pudo procesar"
  })
  void uploadPreservesKnownClientErrorStatusAndCodeWithoutLeakingUpstreamMessage(
      int statusCode, String code, String expectedMessage) {
    HttpStatus status = HttpStatus.valueOf(statusCode);
    uploadServer
        .expect(requestTo("http://rag-service:8000/internal/v1/documents"))
        .andRespond(
            withStatus(status)
                .contentType(MediaType.APPLICATION_JSON)
                .body(errorJson(statusCode, code)));

    MockMultipartFile file =
        new MockMultipartFile(
            "file", "guide.pdf", MediaType.APPLICATION_PDF_VALUE, "%PDF-".getBytes());

    assertThatThrownBy(() -> client.upload(17L, file))
        .isInstanceOf(KnowledgeException.class)
        .satisfies(
            error -> {
              KnowledgeException known = (KnowledgeException) error;
              assertThat(known.status()).isEqualTo(status);
              assertThat(known.code()).isEqualTo(code);
              assertThat(known.getMessage())
                  .isEqualTo(expectedMessage)
                  .doesNotContain("rag-service", "/internal/");
            });
  }

  @Test
  void uploadMapsServerFailureToUnavailableWithoutLeakingUpstreamMessage() {
    uploadServer
        .expect(requestTo("http://rag-service:8000/internal/v1/documents"))
        .andRespond(
            withStatus(HttpStatus.INTERNAL_SERVER_ERROR)
                .contentType(MediaType.APPLICATION_JSON)
                .body(errorJson(500, "STORAGE_UNAVAILABLE")));
    MockMultipartFile file =
        new MockMultipartFile(
            "file", "guide.pdf", MediaType.APPLICATION_PDF_VALUE, "%PDF-".getBytes());

    assertThatThrownBy(() -> client.upload(17L, file))
        .isInstanceOf(RagUnavailableException.class)
        .satisfies(
            error -> {
              RagUnavailableException unavailable = (RagUnavailableException) error;
              assertThat(unavailable.code()).isEqualTo("STORAGE_UNAVAILABLE");
              assertThat(unavailable.getMessage())
                  .isEqualTo("Knowledge service is temporarily unavailable")
                  .doesNotContain("rag-service", "/internal/");
            });
  }

  @Test
  void answerMapsServerFailureToUnavailable() {
    answerServer
        .expect(requestTo("http://rag-service:8000/internal/v1/answers"))
        .andRespond(
            withStatus(HttpStatus.SERVICE_UNAVAILABLE)
                .contentType(MediaType.APPLICATION_JSON)
                .body(errorJson(503, "MODEL_UNAVAILABLE")));

    assertThatThrownBy(
            () -> client.answer(7L, new RagAnswerRequest("question", "context", List.of(), 5)))
        .isInstanceOf(RagUnavailableException.class)
        .satisfies(
            error -> {
              RagUnavailableException unavailable = (RagUnavailableException) error;
              assertThat(unavailable.code()).isEqualTo("MODEL_UNAVAILABLE");
              assertThat(unavailable.getMessage())
                  .isEqualTo("Knowledge service is temporarily unavailable")
                  .doesNotContain("rag-service", "/internal/");
            });
  }

  @Test
  void answerMapsTimeoutToUnavailableWithoutLeakingContent() {
    answerServer
        .expect(requestTo("http://rag-service:8000/internal/v1/answers"))
        .andRespond(withException(new SocketTimeoutException("timed out")));

    assertThatThrownBy(
            () ->
                client.answer(
                    7L, new RagAnswerRequest("private question", "context", List.of(), 5)))
        .isInstanceOf(RagUnavailableException.class)
        .hasMessageNotContaining("private question");
  }

  private void assertRequestId(org.springframework.http.HttpRequest request) {
    String requestId = request.getHeaders().getFirst("X-Request-Id");
    assertThat(requestId).isNotNull();
    assertThat(UUID_PATTERN.matcher(requestId).matches()).isTrue();
  }

  private void assertBoundedAnswerBody(org.springframework.http.HttpRequest request)
      throws IOException {
    JsonNode json = objectMapper.readTree(((MockClientHttpRequest) request).getBodyAsString());
    assertThat(json.has("userId")).isFalse();
    assertThat(json.has("conversationId")).isFalse();
    assertThat(json.get("question").asText()).hasSize(2000);
    assertThat(json.get("userContext").asText()).hasSize(6000);
    assertThat(json.get("history")).hasSize(6);
    assertThat(json.get("history").get(0).get("content").asText()).hasSize(2000);
    assertThat(json.get("topK").asInt()).isEqualTo(5);
  }

  private RagProperties properties() {
    return new RagProperties(
        true,
        URI.create("http://rag-service:8000"),
        "test-internal-token-at-least-32-characters",
        Duration.ofSeconds(15),
        Duration.ofSeconds(120),
        DataSize.ofMegabytes(15),
        6,
        2000,
        6000,
        5);
  }

  private String fixture(String name) throws IOException {
    Path current = Path.of("").toAbsolutePath();
    Path root = Files.exists(current.resolve("contracts")) ? current : current.getParent();
    return Files.readString(root.resolve("contracts/rag/v1").resolve(name), StandardCharsets.UTF_8);
  }

  private String errorJson(int status, String code) {
    return """
        {"timestamp":"2026-07-13T10:00:00Z","status":%d,"error":"error","code":"%s",
         "message":"private http://rag-service:8000/internal/v1/documents detail","path":"/internal/v1/documents",
         "traceId":"1a42f2ca-1ea4-4b35-a78f-75927880c78c"}
        """
        .formatted(status, code);
  }
}
