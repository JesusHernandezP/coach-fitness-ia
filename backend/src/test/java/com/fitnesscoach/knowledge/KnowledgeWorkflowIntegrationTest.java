package com.fitnesscoach.knowledge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fitnesscoach.chat.AiCompletionClient;
import com.fitnesscoach.chat.AiContextService;
import com.fitnesscoach.chat.AiContextSnapshot;
import com.fitnesscoach.chat.ChatConversation;
import com.fitnesscoach.chat.ChatConversationRepository;
import com.fitnesscoach.chat.ChatMessageRepository;
import com.fitnesscoach.chat.ChatRequest;
import com.fitnesscoach.chat.ChatService;
import com.fitnesscoach.chat.MessageResponse;
import com.fitnesscoach.user.Role;
import com.fitnesscoach.user.User;
import com.fitnesscoach.user.UserRepository;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@SpringBootTest(
    properties = {
      "RAG_ENABLED=true",
      "spring.datasource.url=jdbc:h2:mem:knowledge-workflow;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE",
      "spring.datasource.driver-class-name=org.h2.Driver",
      "spring.datasource.username=sa",
      "spring.datasource.password=",
      "spring.jpa.hibernate.ddl-auto=create-drop",
      "spring.flyway.enabled=false",
      "app.jwt.secret=test-secret-test-secret-test-secret-123456",
      "RAG_INTERNAL_TOKEN=test-internal-token-at-least-32-characters"
    })
class KnowledgeWorkflowIntegrationTest {

  @Autowired private KnowledgeService knowledgeService;
  @Autowired private KnowledgeDocumentRepository knowledgeDocumentRepository;
  @Autowired private ChatService chatService;
  @Autowired private ChatConversationRepository chatConversationRepository;
  @Autowired private ChatMessageRepository chatMessageRepository;
  @Autowired private UserRepository userRepository;

  @MockitoBean private PythonRagClient pythonRagClient;
  @MockitoBean private AiContextService aiContextService;
  @MockitoBean private AiCompletionClient aiCompletionClient;

  @Test
  void syncsPublishedStatusesAndFiltersChatToReadyActiveSources() {
    User admin = user("admin-" + UUID.randomUUID() + "@example.test", Role.ADMIN);
    User chatter = user("user-" + UUID.randomUUID() + "@example.test", Role.USER);

    KnowledgeDocument syncing =
        knowledgeDocumentRepository.save(
            document(admin, "syncing.pdf", KnowledgeDocumentStatus.UPLOADED, false));
    KnowledgeDocument failing =
        knowledgeDocumentRepository.save(
            document(admin, "failing.pdf", KnowledgeDocumentStatus.PROCESSING, true));
    KnowledgeDocument published =
        knowledgeDocumentRepository.save(
            document(admin, "published.pdf", KnowledgeDocumentStatus.READY, true));
    KnowledgeDocument archived =
        knowledgeDocumentRepository.save(
            document(admin, "archived.pdf", KnowledgeDocumentStatus.ARCHIVED, false));

    when(pythonRagClient.listDocuments(chatter.getId()))
        .thenReturn(
            List.of(
                remote(syncing.getId(), "syncing.pdf", "PROCESSING", 0, 0, 0),
                remote(failing.getId(), "failing.pdf", "FAILED", 3, 1, 14),
                remote(published.getId(), "published.pdf", "READY", 12, 0, 44),
                remote(archived.getId(), "archived.pdf", "READY", 8, 0, 30)));
    when(aiContextService.build(chatter.getId(), "que dice la guia"))
        .thenReturn(new AiContextSnapshot("perfil listo", true));
    when(pythonRagClient.answer(eq(chatter.getId()), any()))
        .thenReturn(
            new RagAnswerResponse(
                "Texto [S1] [S2] [S3]",
                GroundingStatus.GROUNDED,
                List.of(
                    citation(published.getId(), "published.pdf", "S1"),
                    citation(failing.getId(), "failing.pdf", "S2"),
                    citation(archived.getId(), "archived.pdf", "S3")),
                UUID.fromString("1a42f2ca-1ea4-4b35-a78f-75927880c78c"),
                77L,
                "rag-v2",
                "document-model",
                "framework",
                "hybrid",
                9));
    when(aiCompletionClient.complete(any())).thenReturn("Fallback general");

    ChatConversation conversation =
        chatConversationRepository.save(
            ChatConversation.builder().user(chatter).title("Knowledge").build());
    try {
      MessageResponse response =
          chatService.sendMessage(
              conversation.getId(), chatter.getId(), new ChatRequest("que dice la guia"));

      assertThat(knowledgeDocumentRepository.findById(syncing.getId()))
          .get()
          .extracting(KnowledgeDocument::getStatus)
          .isEqualTo(KnowledgeDocumentStatus.PROCESSING);
      assertThat(knowledgeDocumentRepository.findById(failing.getId()))
          .get()
          .satisfies(
              document -> {
                assertThat(document.getStatus()).isEqualTo(KnowledgeDocumentStatus.FAILED);
                assertThat(document.isActive()).isFalse();
                assertThat(document.getChunkCount()).isEqualTo(14);
              });
      assertThat(knowledgeDocumentRepository.findById(published.getId()))
          .get()
          .satisfies(
              document -> {
                assertThat(document.getStatus()).isEqualTo(KnowledgeDocumentStatus.READY);
                assertThat(document.isActive()).isTrue();
                assertThat(document.getPageCount()).isEqualTo(12);
              });
      assertThat(knowledgeDocumentRepository.findById(archived.getId()))
          .get()
          .extracting(KnowledgeDocument::getStatus)
          .isEqualTo(KnowledgeDocumentStatus.ARCHIVED);

      assertThat(response.groundingStatus()).isEqualTo(GroundingStatus.GROUNDED);
      assertThat(response.citations())
          .singleElement()
          .extracting(CitationResponse::sourceId)
          .isEqualTo("S1");
      assertThat(response.latencyMs()).isEqualTo(77L);
      assertThat(response.ragEngine()).isEqualTo("framework");
      assertThat(response.retrievalMode()).isEqualTo("hybrid");
      assertThat(response.retrievedChunkCount()).isEqualTo(9);
      verify(pythonRagClient).listDocuments(chatter.getId());
    } finally {
      chatMessageRepository
          .findByConversationIdOrderByCreatedAtAsc(conversation.getId())
          .forEach(chatMessageRepository::delete);
      chatConversationRepository.deleteById(conversation.getId());
      knowledgeDocumentRepository.deleteAll(List.of(syncing, failing, published, archived));
      userRepository.deleteById(chatter.getId());
      userRepository.deleteById(admin.getId());
    }
  }

  @Test
  void groundedResponseWithoutPublishedReadySourcesBecomesAbstentionWhileKeepingMetrics() {
    User admin = user("admin-" + UUID.randomUUID() + "@example.test", Role.ADMIN);
    User chatter = user("user-" + UUID.randomUUID() + "@example.test", Role.USER);

    KnowledgeDocument draft =
        knowledgeDocumentRepository.save(
            document(admin, "draft.pdf", KnowledgeDocumentStatus.PROCESSING, false));
    when(aiContextService.build(chatter.getId(), "hay evidencia"))
        .thenReturn(new AiContextSnapshot("perfil listo", true));
    when(pythonRagClient.listDocuments(chatter.getId()))
        .thenReturn(List.of(remote(draft.getId(), "draft.pdf", "PROCESSING", 2, 0, 4)));
    when(pythonRagClient.answer(eq(chatter.getId()), any()))
        .thenReturn(
            new RagAnswerResponse(
                "Texto [S1]",
                GroundingStatus.GROUNDED,
                List.of(citation(draft.getId(), "draft.pdf", "S1")),
                UUID.fromString("49be54c1-ef51-4e3a-adc3-d26cf1d790ad"),
                31L,
                "rag-v2",
                "document-model",
                "custom",
                "hybrid",
                4));
    when(aiCompletionClient.complete(any())).thenReturn("Fallback general");

    ChatConversation conversation =
        chatConversationRepository.save(
            ChatConversation.builder().user(chatter).title("Knowledge").build());
    try {
      MessageResponse response =
          chatService.sendMessage(
              conversation.getId(), chatter.getId(), new ChatRequest("hay evidencia"));

      assertThat(response.content()).isEqualTo("Fallback general");
      assertThat(response.groundingStatus()).isEqualTo(GroundingStatus.NO_EVIDENCE);
      assertThat(response.citations()).isEmpty();
      assertThat(response.traceId())
          .isEqualTo(UUID.fromString("49be54c1-ef51-4e3a-adc3-d26cf1d790ad"));
      assertThat(response.retrievedChunkCount()).isEqualTo(4);
    } finally {
      chatMessageRepository
          .findByConversationIdOrderByCreatedAtAsc(conversation.getId())
          .forEach(chatMessageRepository::delete);
      chatConversationRepository.deleteById(conversation.getId());
      knowledgeDocumentRepository.delete(draft);
      userRepository.deleteById(chatter.getId());
      userRepository.deleteById(admin.getId());
    }
  }

  private User user(String email, Role role) {
    return userRepository.save(User.builder().email(email).password("secret").role(role).build());
  }

  private KnowledgeDocument document(
      User admin, String fileName, KnowledgeDocumentStatus status, boolean active) {
    return KnowledgeDocument.builder()
        .id(UUID.randomUUID())
        .originalFilename(fileName)
        .sha256(UUID.randomUUID().toString().replace("-", ""))
        .status(status)
        .active(active)
        .createdBy(admin)
        .createdAt(Instant.parse("2026-07-13T10:00:00Z"))
        .updatedAt(Instant.parse("2026-07-13T10:00:00Z"))
        .build();
  }

  private KnowledgeDocumentResponse remote(
      UUID id, String fileName, String status, int pageCount, int ocrPageCount, int chunkCount) {
    return new KnowledgeDocumentResponse(
        id,
        fileName,
        status,
        pageCount,
        ocrPageCount,
        chunkCount,
        Instant.parse("2026-07-13T10:00:00Z"));
  }

  private CitationResponse citation(UUID documentId, String fileName, String sourceId) {
    return new CitationResponse(
        documentId, fileName, 4, 12L, sourceId, "Snippet " + sourceId, 0.42);
  }
}
