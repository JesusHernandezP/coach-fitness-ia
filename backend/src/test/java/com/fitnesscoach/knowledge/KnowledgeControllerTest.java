package com.fitnesscoach.knowledge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fitnesscoach.user.User;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;

@ExtendWith(MockitoExtension.class)
class KnowledgeControllerTest {

  @Mock private KnowledgeService service;
  private KnowledgeController controller;

  @BeforeEach
  void setUp() {
    controller = new KnowledgeController(service);
  }

  @Test
  void uploadUsesOnlyAuthenticatedPrincipalId() {
    User user = User.builder().id(17L).email("owner@example.test").build();
    MockMultipartFile file =
        new MockMultipartFile(
            "file",
            "guide.pdf",
            MediaType.APPLICATION_PDF_VALUE,
            "%PDF-1.7 valid".getBytes(StandardCharsets.UTF_8));
    KnowledgeDocumentResponse expected = document();
    when(service.upload(17L, file)).thenReturn(expected);

    assertThat(controller.upload(user, file)).isSameAs(expected);
    verify(service).upload(17L, file);
  }

  @Test
  void listUsesOnlyAuthenticatedPrincipalId() {
    User user = User.builder().id(17L).email("owner@example.test").build();
    when(service.list(17L)).thenReturn(List.of(document()));

    assertThat(controller.list(user)).containsExactly(document());
    verify(service).list(17L);
  }

  @Test
  void statusDoesNotNeedAUserControlledIdentifier() {
    KnowledgeStatusResponse expected = new KnowledgeStatusResponse(true, true);
    when(service.status()).thenReturn(expected);

    assertThat(controller.status()).isSameAs(expected);
  }

  private KnowledgeDocumentResponse document() {
    return new KnowledgeDocumentResponse(
        UUID.fromString("5d7a9fa4-bef7-4f7e-a88c-c5209862c942"),
        "guide.pdf",
        "READY",
        2,
        0,
        4,
        Instant.parse("2026-07-13T10:00:00Z"));
  }
}
