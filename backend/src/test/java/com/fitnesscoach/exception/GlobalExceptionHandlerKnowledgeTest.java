package com.fitnesscoach.exception;

import static org.assertj.core.api.Assertions.assertThat;

import com.fitnesscoach.knowledge.KnowledgeException;
import com.fitnesscoach.knowledge.RagUnavailableException;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

class GlobalExceptionHandlerKnowledgeTest {

  private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

  @Test
  void knownKnowledgeErrorsPreservePublicStatusAndMessage() {
    for (HttpStatus status :
        List.of(
            HttpStatus.BAD_REQUEST,
            HttpStatus.PAYLOAD_TOO_LARGE,
            HttpStatus.UNPROCESSABLE_ENTITY)) {
      KnowledgeException exception =
          new KnowledgeException(status, "TECHNICAL_CODE", "Mensaje publico seguro");

      ResponseEntity<GlobalExceptionHandler.ErrorResponse> response =
          handler.handleKnowledge(exception, request("/api/v1/knowledge/documents"));

      assertThat(response.getStatusCode()).isEqualTo(status);
      assertThat(response.getBody()).isNotNull();
      assertThat(response.getBody().message()).isEqualTo("Mensaje publico seguro");
      assertThat(response.getBody().path()).isEqualTo("/api/v1/knowledge/documents");
    }
  }

  @Test
  void ragUnavailableUsesStablePublicMessage() {
    RagUnavailableException exception =
        new RagUnavailableException(
            "UPSTREAM_FAILURE", "private http://rag-service:8000/internal/v1/answers");

    ResponseEntity<GlobalExceptionHandler.ErrorResponse> response =
        handler.handleRagUnavailable(exception, request("/api/v1/chat/conversations/1/messages"));

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
    assertThat(response.getBody()).isNotNull();
    assertThat(response.getBody().message())
        .isEqualTo("La consulta documental no esta disponible temporalmente")
        .doesNotContain("rag-service", "/internal/");
  }

  @Test
  void frameworkMultipartLimitUsesHomogeneousPayload() {
    ResponseEntity<GlobalExceptionHandler.ErrorResponse> response =
        handler.handleUploadLimit(
            new MaxUploadSizeExceededException(15 * 1024 * 1024),
            request("/api/v1/knowledge/documents"));

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.PAYLOAD_TOO_LARGE);
    assertThat(response.getBody()).isNotNull();
    assertThat(response.getBody().status()).isEqualTo(413);
    assertThat(response.getBody().message()).isEqualTo("El PDF supera 15 MB");
  }

  private MockHttpServletRequest request(String path) {
    MockHttpServletRequest request = new MockHttpServletRequest();
    request.setRequestURI(path);
    return request;
  }
}
