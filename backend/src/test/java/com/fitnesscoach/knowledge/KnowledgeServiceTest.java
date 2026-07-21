package com.fitnesscoach.knowledge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.util.unit.DataSize;

@ExtendWith(MockitoExtension.class)
class KnowledgeServiceTest {

  @Mock private PythonRagClient client;
  @Mock private KnowledgeDocumentRepository documents;

  @Test
  void disabledStatusNeverCallsPython() {
    KnowledgeService service = new KnowledgeService(client, properties(false), documents);

    assertThat(service.status()).isEqualTo(new KnowledgeStatusResponse(false, false));
    verifyNoInteractions(client);
  }

  @Test
  void enabledStatusReflectsPythonReadiness() {
    KnowledgeService service = new KnowledgeService(client, properties(true), documents);
    when(client.ready()).thenReturn(false);

    assertThat(service.status()).isEqualTo(new KnowledgeStatusResponse(true, false));
    verify(client).ready();
  }

  @Test
  void uploadForwardsOnlyAuthenticatedUser() {
    KnowledgeService service = new KnowledgeService(client, properties(true), documents);
    MockMultipartFile file = pdf("guide.pdf", "%PDF-1.7 valid");

    service.upload(17L, file);

    verify(client).upload(17L, file);
  }

  @Test
  void listForwardsAuthenticatedUser() {
    KnowledgeService service = new KnowledgeService(client, properties(true), documents);
    when(client.listDocuments(17L)).thenReturn(List.of());

    assertThat(service.list(17L)).isEmpty();
    verify(client).listDocuments(17L);
  }

  @Test
  void disabledDocumentOperationsNeverCallPython() {
    KnowledgeService service = new KnowledgeService(client, properties(false), documents);

    assertThatThrownBy(() -> service.upload(17L, pdf("guide.pdf", "%PDF-1.7 valid")))
        .isInstanceOf(KnowledgeException.class)
        .satisfies(
            error -> {
              KnowledgeException known = (KnowledgeException) error;
              assertThat(known.status()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
              assertThat(known.code()).isEqualTo("KNOWLEDGE_DISABLED");
            });
    assertThatThrownBy(() -> service.list(17L)).isInstanceOf(KnowledgeException.class);
    verifyNoInteractions(client);
  }

  @Test
  void rejectsSpoofedPdfBeforeClientCall() {
    assertInvalid(pdf("guide.pdf", "not-pdf"));
  }

  @Test
  void rejectsWrongMimeTypeBeforeClientCall() {
    MockMultipartFile file =
        new MockMultipartFile(
            "file",
            "guide.pdf",
            MediaType.TEXT_PLAIN_VALUE,
            "%PDF-1.7".getBytes(StandardCharsets.US_ASCII));

    assertInvalid(file);
  }

  @Test
  void rejectsWrongExtensionBeforeClientCall() {
    MockMultipartFile file =
        new MockMultipartFile(
            "file",
            "guide.txt",
            MediaType.APPLICATION_PDF_VALUE,
            "%PDF-1.7".getBytes(StandardCharsets.US_ASCII));

    assertInvalid(file);
  }

  @Test
  void rejectsEmptyPdfBeforeClientCall() {
    assertInvalid(pdf("guide.pdf", ""));
  }

  @Test
  void rejectsOversizedPdfBeforeClientCall() {
    byte[] oversized = new byte[(int) DataSize.ofMegabytes(15).toBytes() + 1];
    System.arraycopy("%PDF-".getBytes(StandardCharsets.US_ASCII), 0, oversized, 0, 5);
    MockMultipartFile file =
        new MockMultipartFile("file", "guide.pdf", MediaType.APPLICATION_PDF_VALUE, oversized);

    KnowledgeService service = new KnowledgeService(client, properties(true), documents);

    assertThatThrownBy(() -> service.upload(17L, file))
        .isInstanceOf(KnowledgeException.class)
        .satisfies(
            error -> {
              KnowledgeException known = (KnowledgeException) error;
              assertThat(known.status()).isEqualTo(HttpStatus.PAYLOAD_TOO_LARGE);
              assertThat(known.code()).isEqualTo("FILE_TOO_LARGE");
            });
    verifyNoInteractions(client);
  }

  private void assertInvalid(MockMultipartFile file) {
    KnowledgeService service = new KnowledgeService(client, properties(true), documents);

    assertThatThrownBy(() -> service.upload(17L, file))
        .isInstanceOf(KnowledgeException.class)
        .satisfies(
            error -> {
              KnowledgeException known = (KnowledgeException) error;
              assertThat(known.status()).isEqualTo(HttpStatus.BAD_REQUEST);
              assertThat(known.code()).isEqualTo("INVALID_PDF");
            });
    verifyNoInteractions(client);
  }

  private MockMultipartFile pdf(String name, String content) {
    return new MockMultipartFile(
        "file", name, MediaType.APPLICATION_PDF_VALUE, content.getBytes(StandardCharsets.US_ASCII));
  }

  private RagProperties properties(boolean enabled) {
    return new RagProperties(
        enabled,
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
}
