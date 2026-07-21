package com.fitnesscoach.knowledge;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.multipart.MultipartFile;

@Component
public class PythonRagClient {

  private static final String INTERNAL_TOKEN_HEADER = "X-Internal-Token";
  private static final String USER_ID_HEADER = "X-User-Id";
  private static final String REQUEST_ID_HEADER = "X-Request-Id";
  private static final String UNAVAILABLE_MESSAGE = "Knowledge service is temporarily unavailable";

  private final RestClient answerClient;
  private final RestClient uploadClient;
  private final RagProperties properties;
  private final ObjectMapper objectMapper;

  public PythonRagClient(
      @Qualifier("ragAnswerRestClient") RestClient answerClient,
      @Qualifier("ragUploadRestClient") RestClient uploadClient,
      RagProperties properties,
      ObjectMapper objectMapper) {
    this.answerClient = answerClient;
    this.uploadClient = uploadClient;
    this.properties = properties;
    this.objectMapper = objectMapper;
  }

  public boolean ready() {
    try {
      Boolean response =
          answerClient
              .get()
              .uri("/readyz")
              .header(INTERNAL_TOKEN_HEADER, properties.internalToken())
              .header(REQUEST_ID_HEADER, UUID.randomUUID().toString())
              .retrieve()
              .onStatus(status -> status.isError(), (request, result) -> {})
              .toBodilessEntity()
              .getStatusCode()
              .is2xxSuccessful();
      return Boolean.TRUE.equals(response);
    } catch (RestClientException exception) {
      return false;
    }
  }

  public KnowledgeDocumentResponse upload(Long userId, MultipartFile file) {
    return upload(null, userId, file);
  }

  public KnowledgeDocumentResponse upload(UUID documentId, Long userId, MultipartFile file) {
    requireUserId(userId);
    MultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
    body.add("file", multipartResource(file));
    if (documentId != null) {
      body.add("documentId", documentId.toString());
    }
    try {
      return uploadClient
          .post()
          .uri("/internal/v1/documents")
          .contentType(MediaType.MULTIPART_FORM_DATA)
          .headers(headers -> addTrustedHeaders(headers, userId))
          .body(body)
          .retrieve()
          .onStatus(status -> status.isError(), this::handleKnowledgeError)
          .body(KnowledgeDocumentResponse.class);
    } catch (KnowledgeException | RagUnavailableException exception) {
      throw exception;
    } catch (RestClientException exception) {
      throw new RagUnavailableException(UNAVAILABLE_MESSAGE, exception);
    }
  }

  public void retry(UUID documentId, Long userId) {
    Objects.requireNonNull(documentId, "documentId must not be null");
    requireUserId(userId);
    try {
      uploadClient
          .post()
          .uri("/internal/v1/documents/{id}/retry", documentId)
          .headers(headers -> addTrustedHeaders(headers, userId))
          .retrieve()
          .onStatus(status -> status.isError(), this::handleKnowledgeError)
          .toBodilessEntity();
    } catch (KnowledgeException | RagUnavailableException exception) {
      throw exception;
    } catch (RestClientException exception) {
      throw new RagUnavailableException(UNAVAILABLE_MESSAGE, exception);
    }
  }

  public List<KnowledgeDocumentResponse> listDocuments(Long userId) {
    requireUserId(userId);
    try {
      List<KnowledgeDocumentResponse> documents =
          uploadClient
              .get()
              .uri("/internal/v1/documents")
              .headers(headers -> addTrustedHeaders(headers, userId))
              .retrieve()
              .onStatus(status -> status.isError(), this::handleKnowledgeError)
              .body(new ParameterizedTypeReference<>() {});
      return documents == null ? List.of() : List.copyOf(documents);
    } catch (KnowledgeException | RagUnavailableException exception) {
      throw exception;
    } catch (RestClientException exception) {
      throw new RagUnavailableException(UNAVAILABLE_MESSAGE, exception);
    }
  }

  public RagAnswerResponse answer(Long userId, RagAnswerRequest request) {
    requireUserId(userId);
    RagAnswerRequest boundedRequest = boundRequest(request);
    try {
      RagAnswerResponse response =
          answerClient
              .post()
              .uri("/internal/v1/answers")
              .contentType(MediaType.APPLICATION_JSON)
              .headers(headers -> addTrustedHeaders(headers, userId))
              .body(boundedRequest)
              .retrieve()
              .onStatus(status -> status.isError(), this::handleAnswerError)
              .body(RagAnswerResponse.class);
      if (response == null) {
        throw new RagUnavailableException("RAG_EMPTY_RESPONSE", UNAVAILABLE_MESSAGE);
      }
      return response;
    } catch (RagUnavailableException exception) {
      throw exception;
    } catch (RestClientException exception) {
      throw new RagUnavailableException(UNAVAILABLE_MESSAGE, exception);
    }
  }

  private RagAnswerRequest boundRequest(RagAnswerRequest request) {
    Objects.requireNonNull(request, "request must not be null");
    List<RagHistoryMessage> validHistory =
        request.history().stream()
            .filter(Objects::nonNull)
            .filter(message -> "user".equals(message.role()) || "assistant".equals(message.role()))
            .toList();
    int fromIndex = Math.max(0, validHistory.size() - properties.historyLimit());
    List<RagHistoryMessage> boundedHistory =
        validHistory.subList(fromIndex, validHistory.size()).stream()
            .map(
                message ->
                    new RagHistoryMessage(
                        message.role(), truncate(message.content(), properties.messageMaxChars())))
            .toList();
    return new RagAnswerRequest(
        truncate(request.question(), properties.messageMaxChars()),
        truncate(request.userContext(), properties.contextMaxChars()),
        boundedHistory,
        properties.topK(),
        request.ragEngine());
  }

  private ByteArrayResource multipartResource(MultipartFile file) {
    if (file == null) {
      throw new KnowledgeException(
          HttpStatus.BAD_REQUEST, "FILE_REQUIRED", "A PDF file is required");
    }
    String fileName = baseName(file.getOriginalFilename());
    try {
      byte[] content = file.getBytes();
      return new ByteArrayResource(content) {
        @Override
        public String getFilename() {
          return fileName;
        }
      };
    } catch (IOException exception) {
      throw new KnowledgeException(
          HttpStatus.BAD_REQUEST,
          "FILE_READ_ERROR",
          "The uploaded file could not be read",
          exception);
    }
  }

  private String baseName(String originalName) {
    String cleanName = StringUtils.cleanPath(originalName == null ? "document.pdf" : originalName);
    int separator = Math.max(cleanName.lastIndexOf('/'), cleanName.lastIndexOf('\\'));
    String baseName = cleanName.substring(separator + 1).replaceAll("[\\r\\n\"]", "_");
    return baseName.isBlank() ? "document.pdf" : baseName;
  }

  private String truncate(String value, int maxChars) {
    String safeValue = value == null ? "" : value;
    return safeValue.length() <= maxChars ? safeValue : safeValue.substring(0, maxChars);
  }

  private void addTrustedHeaders(org.springframework.http.HttpHeaders headers, Long userId) {
    headers.set(INTERNAL_TOKEN_HEADER, properties.internalToken());
    headers.set(USER_ID_HEADER, userId.toString());
    headers.set(REQUEST_ID_HEADER, UUID.randomUUID().toString());
  }

  private void requireUserId(Long userId) {
    if (userId == null || userId <= 0) {
      throw new IllegalArgumentException("userId must be positive");
    }
  }

  private void handleAnswerError(
      org.springframework.http.HttpRequest request, ClientHttpResponse response)
      throws IOException {
    RagErrorResponse error = readError(response);
    throw new RagUnavailableException(error.code(), UNAVAILABLE_MESSAGE);
  }

  private void handleKnowledgeError(
      org.springframework.http.HttpRequest request, ClientHttpResponse response)
      throws IOException {
    RagErrorResponse error = readError(response);
    HttpStatus status = HttpStatus.resolve(response.getStatusCode().value());
    if (status != null
        && (status == HttpStatus.BAD_REQUEST
            || status == HttpStatus.PAYLOAD_TOO_LARGE
            || status == HttpStatus.UNPROCESSABLE_ENTITY)) {
      throw new KnowledgeException(status, error.code(), publicKnowledgeMessage(status));
    }
    throw new RagUnavailableException(error.code(), UNAVAILABLE_MESSAGE);
  }

  private RagErrorResponse readError(ClientHttpResponse response) throws IOException {
    byte[] body = response.getBody().readAllBytes();
    if (body.length > 0) {
      try {
        return objectMapper.readValue(body, RagErrorResponse.class);
      } catch (IOException ignored) {
        // Upstream bodies are intentionally collapsed to a stable public error contract.
      }
    }
    return new RagErrorResponse(
        null,
        response.getStatusCode().value(),
        "RAG upstream error",
        "RAG_UNAVAILABLE",
        UNAVAILABLE_MESSAGE,
        null,
        null);
  }

  private String publicKnowledgeMessage(HttpStatus status) {
    return switch (status) {
      case BAD_REQUEST -> "El archivo debe ser un PDF valido";
      case PAYLOAD_TOO_LARGE -> "El PDF supera 15 MB";
      case UNPROCESSABLE_ENTITY -> "El PDF no se pudo procesar";
      default -> UNAVAILABLE_MESSAGE;
    };
  }
}
