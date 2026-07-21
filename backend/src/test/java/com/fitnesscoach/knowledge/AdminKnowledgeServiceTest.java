package com.fitnesscoach.knowledge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fitnesscoach.knowledge.dto.AdminKnowledgeDocumentResponse;
import com.fitnesscoach.user.Role;
import com.fitnesscoach.user.User;
import jakarta.persistence.EntityNotFoundException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.util.unit.DataSize;

@ExtendWith(MockitoExtension.class)
class AdminKnowledgeServiceTest {

  @Mock private PythonRagClient client;
  @Mock private KnowledgeDocumentRepository documents;
  @Mock private KnowledgeAuditEventRepository auditEvents;

  private final ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();

  @Test
  void uploadRejectsDuplicateHashesBeforeCallingPython() {
    AdminKnowledgeService service =
        new AdminKnowledgeService(client, documents, auditEvents, properties(), objectMapper);
    MockMultipartFile file = pdf("guide.pdf", "%PDF-1.7 same");
    when(documents.existsBySha256(sha256("%PDF-1.7 same"))).thenReturn(true);

    assertThatThrownBy(() -> service.upload(admin(), file))
        .isInstanceOf(KnowledgeException.class)
        .satisfies(
            error -> {
              KnowledgeException known = (KnowledgeException) error;
              assertThat(known.status()).isEqualTo(HttpStatus.CONFLICT);
              assertThat(known.code()).isEqualTo("DUPLICATE_DOCUMENT");
            });

    verify(documents).existsBySha256(sha256("%PDF-1.7 same"));
    verifyNoInteractions(client, auditEvents);
  }

  @Test
  void uploadRejectsNonPdfContentTypeBeforeCallingPython() {
    AdminKnowledgeService service =
        new AdminKnowledgeService(client, documents, auditEvents, properties(), objectMapper);
    MockMultipartFile file =
        new MockMultipartFile(
            "file",
            "guide.pdf",
            MediaType.TEXT_PLAIN_VALUE,
            "%PDF-1.7 valid".getBytes(StandardCharsets.US_ASCII));

    assertThatThrownBy(() -> service.upload(admin(), file))
        .isInstanceOf(KnowledgeException.class)
        .satisfies(
            error -> {
              KnowledgeException known = (KnowledgeException) error;
              assertThat(known.status()).isEqualTo(HttpStatus.BAD_REQUEST);
              assertThat(known.code()).isEqualTo("INVALID_PDF");
            });

    verifyNoInteractions(documents, client, auditEvents);
  }

  @Test
  void uploadRejectsPdfLargerThan15MbBeforeCallingPython() {
    AdminKnowledgeService service =
        new AdminKnowledgeService(client, documents, auditEvents, properties(), objectMapper);
    byte[] oversized = new byte[(int) DataSize.ofMegabytes(15).toBytes() + 1];
    System.arraycopy("%PDF-".getBytes(StandardCharsets.US_ASCII), 0, oversized, 0, 5);
    MockMultipartFile file =
        new MockMultipartFile("file", "guide.pdf", MediaType.APPLICATION_PDF_VALUE, oversized);

    assertThatThrownBy(() -> service.upload(admin(), file))
        .isInstanceOf(KnowledgeException.class)
        .satisfies(
            error -> {
              KnowledgeException known = (KnowledgeException) error;
              assertThat(known.status()).isEqualTo(HttpStatus.PAYLOAD_TOO_LARGE);
              assertThat(known.code()).isEqualTo("FILE_TOO_LARGE");
            });

    verifyNoInteractions(documents, client, auditEvents);
  }

  @Test
  void uploadReturnsUploadedAndWritesAuditWhenPythonAcceptsFile() {
    AdminKnowledgeService service =
        new AdminKnowledgeService(client, documents, auditEvents, properties(), objectMapper);
    User admin = admin();
    MockMultipartFile file = pdf("guide.pdf", "%PDF-1.7 valid");
    KnowledgeDocument persisted = savedDocument(KnowledgeDocumentStatus.UPLOADED, false);
    when(documents.existsBySha256(any())).thenReturn(false);
    when(documents.save(any(KnowledgeDocument.class))).thenReturn(persisted);

    AdminKnowledgeDocumentResponse response = service.upload(admin, file);

    assertThat(response.status()).isEqualTo("UPLOADED");
    assertThat(response.id()).isEqualTo(persisted.getId());
    verify(client).upload(eq(persisted.getId()), eq(admin.getId()), eq(file));
    verify(auditEvents).save(any(KnowledgeAuditEvent.class));
  }

  @Test
  void uploadMarksDocumentFailedWhenPythonUploadFails() {
    AdminKnowledgeService service =
        new AdminKnowledgeService(client, documents, auditEvents, properties(), objectMapper);
    User admin = admin();
    MockMultipartFile file = pdf("guide.pdf", "%PDF-1.7 valid");
    KnowledgeDocument persisted = savedDocument(KnowledgeDocumentStatus.UPLOADED, false);
    when(documents.existsBySha256(any())).thenReturn(false);
    when(documents.save(any(KnowledgeDocument.class))).thenReturn(persisted);
    when(client.upload(eq(persisted.getId()), eq(admin.getId()), eq(file)))
        .thenThrow(new RagUnavailableException("RAG_UPLOAD_FAILED", "Knowledge service is down"));

    assertThatThrownBy(() -> service.upload(admin, file))
        .isInstanceOf(KnowledgeException.class)
        .satisfies(
            error -> {
              KnowledgeException known = (KnowledgeException) error;
              assertThat(known.status()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
              assertThat(known.code()).isEqualTo("DOCUMENT_UPLOAD_FAILED");
            });

    assertThat(persisted.getStatus()).isEqualTo(KnowledgeDocumentStatus.FAILED);
    assertThat(persisted.getErrorCode()).isEqualTo("DOCUMENT_UPLOAD_FAILED");
    verify(auditEvents).save(any(KnowledgeAuditEvent.class));
  }

  @Test
  void activateRequiresReadyDocument() {
    KnowledgeDocument document = savedDocument(KnowledgeDocumentStatus.UPLOADED, false);
    when(documents.findById(document.getId())).thenReturn(Optional.of(document));
    AdminKnowledgeService service =
        new AdminKnowledgeService(client, documents, auditEvents, properties(), objectMapper);

    assertThatThrownBy(() -> service.activate(admin(), document.getId()))
        .isInstanceOf(KnowledgeException.class)
        .satisfies(
            error -> {
              KnowledgeException known = (KnowledgeException) error;
              assertThat(known.status()).isEqualTo(HttpStatus.CONFLICT);
              assertThat(known.code()).isEqualTo("ILLEGAL_DOCUMENT_TRANSITION");
            });
  }

  @Test
  void activateMarksReadyDocumentActive() {
    KnowledgeDocument document = savedDocument(KnowledgeDocumentStatus.READY, false);
    when(documents.findById(document.getId())).thenReturn(Optional.of(document));
    when(documents.save(document)).thenReturn(document);
    AdminKnowledgeService service =
        new AdminKnowledgeService(client, documents, auditEvents, properties(), objectMapper);

    AdminKnowledgeDocumentResponse response = service.activate(admin(), document.getId());

    assertThat(response.active()).isTrue();
    assertThat(document.isActive()).isTrue();
    verify(auditEvents).save(any(KnowledgeAuditEvent.class));
  }

  @Test
  void archiveRejectsArchivedDocument() {
    KnowledgeDocument document = savedDocument(KnowledgeDocumentStatus.ARCHIVED, false);
    when(documents.findById(document.getId())).thenReturn(Optional.of(document));
    AdminKnowledgeService service =
        new AdminKnowledgeService(client, documents, auditEvents, properties(), objectMapper);

    assertThatThrownBy(() -> service.archive(admin(), document.getId()))
        .isInstanceOf(KnowledgeException.class)
        .satisfies(
            error -> {
              KnowledgeException known = (KnowledgeException) error;
              assertThat(known.status()).isEqualTo(HttpStatus.CONFLICT);
              assertThat(known.code()).isEqualTo("ILLEGAL_DOCUMENT_TRANSITION");
            });
  }

  @Test
  void retryRequiresFailedDocument() {
    KnowledgeDocument document = savedDocument(KnowledgeDocumentStatus.READY, false);
    when(documents.findById(document.getId())).thenReturn(Optional.of(document));
    AdminKnowledgeService service =
        new AdminKnowledgeService(client, documents, auditEvents, properties(), objectMapper);

    assertThatThrownBy(() -> service.retry(admin(), document.getId()))
        .isInstanceOf(KnowledgeException.class)
        .satisfies(
            error -> {
              KnowledgeException known = (KnowledgeException) error;
              assertThat(known.status()).isEqualTo(HttpStatus.CONFLICT);
              assertThat(known.code()).isEqualTo("ILLEGAL_DOCUMENT_TRANSITION");
            });
  }

  @Test
  void retryClearsErrorsAndReturnsUploadedWhenPythonAcceptsRetry() {
    KnowledgeDocument document = savedDocument(KnowledgeDocumentStatus.FAILED, false);
    document.setErrorCode("DOCUMENT_UPLOAD_FAILED");
    document.setErrorMessage("private detail");
    when(documents.findById(document.getId())).thenReturn(Optional.of(document));
    when(documents.save(document)).thenReturn(document);
    AdminKnowledgeService service =
        new AdminKnowledgeService(client, documents, auditEvents, properties(), objectMapper);

    AdminKnowledgeDocumentResponse response = service.retry(admin(), document.getId());

    assertThat(response.status()).isEqualTo("UPLOADED");
    assertThat(document.getStatus()).isEqualTo(KnowledgeDocumentStatus.UPLOADED);
    assertThat(document.getErrorCode()).isNull();
    assertThat(document.getErrorMessage()).isNull();
    verify(client).retry(document.getId(), 99L);
    verify(auditEvents).save(any(KnowledgeAuditEvent.class));
  }

  @Test
  void retryMarksDocumentFailedAgainWhenPythonRetryFails() {
    KnowledgeDocument document = savedDocument(KnowledgeDocumentStatus.FAILED, false);
    when(documents.findById(document.getId())).thenReturn(Optional.of(document));
    doThrow(new RagUnavailableException("RAG_RETRY_FAILED", "Knowledge service is down"))
        .when(client)
        .retry(document.getId(), 99L);
    AdminKnowledgeService service =
        new AdminKnowledgeService(client, documents, auditEvents, properties(), objectMapper);

    assertThatThrownBy(() -> service.retry(admin(), document.getId()))
        .isInstanceOf(KnowledgeException.class)
        .satisfies(
            error -> {
              KnowledgeException known = (KnowledgeException) error;
              assertThat(known.status()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
              assertThat(known.code()).isEqualTo("DOCUMENT_RETRY_FAILED");
            });

    assertThat(document.getStatus()).isEqualTo(KnowledgeDocumentStatus.FAILED);
    assertThat(document.getErrorCode()).isEqualTo("DOCUMENT_RETRY_FAILED");
  }

  @Test
  void detailFailsWhenDocumentDoesNotExist() {
    UUID id = UUID.randomUUID();
    when(documents.findById(id)).thenReturn(Optional.empty());
    AdminKnowledgeService service =
        new AdminKnowledgeService(client, documents, auditEvents, properties(), objectMapper);

    assertThatThrownBy(() -> service.detail(id)).isInstanceOf(EntityNotFoundException.class);
  }

  @Test
  void listReturnsNewestDocumentsFirst() {
    KnowledgeDocument older = savedDocument(KnowledgeDocumentStatus.READY, false);
    older.setUpdatedAt(Instant.parse("2026-07-10T10:00:00Z"));
    KnowledgeDocument newer = savedDocument(KnowledgeDocumentStatus.FAILED, false);
    newer.setUpdatedAt(Instant.parse("2026-07-11T10:00:00Z"));
    when(documents.findAll(any(org.springframework.data.domain.Sort.class)))
        .thenReturn(List.of(newer, older));
    AdminKnowledgeService service =
        new AdminKnowledgeService(client, documents, auditEvents, properties(), objectMapper);

    assertThat(service.list())
        .extracting(AdminKnowledgeDocumentResponse::id)
        .containsExactly(newer.getId(), older.getId());
  }

  @Test
  void uploadAuditDoesNotLeakPdfContents() {
    AdminKnowledgeService service =
        new AdminKnowledgeService(client, documents, auditEvents, properties(), objectMapper);
    User admin = admin();
    MockMultipartFile file = pdf("guide.pdf", "%PDF-1.7 very secret body");
    KnowledgeDocument persisted = savedDocument(KnowledgeDocumentStatus.UPLOADED, false);
    when(documents.existsBySha256(any())).thenReturn(false);
    when(documents.save(any(KnowledgeDocument.class))).thenReturn(persisted);

    service.upload(admin, file);

    ArgumentCaptor<KnowledgeAuditEvent> eventCaptor =
        ArgumentCaptor.forClass(KnowledgeAuditEvent.class);
    verify(auditEvents).save(eventCaptor.capture());
    assertThat(eventCaptor.getValue().getMetadata())
        .contains("guide.pdf")
        .doesNotContain("very secret body");
  }

  private MockMultipartFile pdf(String name, String content) {
    return new MockMultipartFile(
        "file", name, MediaType.APPLICATION_PDF_VALUE, content.getBytes(StandardCharsets.US_ASCII));
  }

  private User admin() {
    return User.builder()
        .id(99L)
        .email("admin@example.test")
        .password("x")
        .role(Role.ADMIN)
        .build();
  }

  private KnowledgeDocument savedDocument(KnowledgeDocumentStatus status, boolean active) {
    return KnowledgeDocument.builder()
        .id(UUID.randomUUID())
        .originalFilename("guide.pdf")
        .sha256(sha256("%PDF-1.7 valid"))
        .status(status)
        .version(1)
        .createdBy(admin())
        .createdAt(Instant.parse("2026-07-13T10:00:00Z"))
        .updatedAt(Instant.parse("2026-07-13T10:00:00Z"))
        .active(active)
        .build();
  }

  private String sha256(String value) {
    try {
      return java.util.HexFormat.of()
          .formatHex(
              MessageDigest.getInstance("SHA-256")
                  .digest(value.getBytes(StandardCharsets.US_ASCII)));
    } catch (NoSuchAlgorithmException exception) {
      throw new IllegalStateException(exception);
    }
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
}
