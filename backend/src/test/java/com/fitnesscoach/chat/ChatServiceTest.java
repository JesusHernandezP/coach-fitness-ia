package com.fitnesscoach.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fitnesscoach.knowledge.CitationResponse;
import com.fitnesscoach.knowledge.GroundingStatus;
import com.fitnesscoach.knowledge.RagAnswerResponse;
import com.fitnesscoach.user.User;
import jakarta.persistence.EntityNotFoundException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class ChatServiceTest {

  @Mock ChatConversationRepository conversationRepo;
  @Mock ChatMessageRepository messageRepo;
  @Mock ChatMessagePersistenceService userMessagePersistence;
  @Mock PendingAiActionRepository pendingAiActionRepository;
  @Mock AiCoachService aiCoachService;

  private ChatService chatService;

  private final User user = User.builder().id(1L).email("test@test.com").build();

  @BeforeEach
  void setUp() {
    RagMetadataCodec codec = new RagMetadataCodec(new ObjectMapper().findAndRegisterModules());
    chatService =
        new ChatService(
            conversationRepo,
            messageRepo,
            userMessagePersistence,
            pendingAiActionRepository,
            aiCoachService,
            codec);
  }

  @Test
  void createConversationUsesDefaultTitleWhenNullProvided() {
    when(conversationRepo.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

    ConversationResponse response = chatService.createConversation(user, null);

    assertThat(response.title()).isEqualTo("Nueva conversacion");
  }

  @Test
  void sendMessageThrowsRateLimitWhenLimitExceeded() {
    when(messageRepo.countByConversationUserIdAndCreatedAtAfter(eq(1L), any(Instant.class)))
        .thenReturn(20L);

    assertThatThrownBy(() -> chatService.sendMessage(1L, 1L, new ChatRequest("hola")))
        .isInstanceOf(RateLimitException.class);
  }

  @Test
  void sendMessageReturnsPlainAssistantReplyUnderRateLimit() {
    ChatConversation conversation = arrangeSuccessfulSend(List.of());
    when(aiCoachService.answer(eq(1L), eq(conversation), eq("hola"), any(), eq(false)))
        .thenReturn(AiCoachReply.plain("Hola! Como puedo ayudarte?"));

    MessageResponse response = chatService.sendMessage(1L, 1L, new ChatRequest("hola"));

    assertThat(response.role()).isEqualTo(MessageRole.assistant);
    assertThat(response.content()).isEqualTo("Hola! Como puedo ayudarte?");
    assertThat(response.groundingStatus()).isNull();
    assertThat(response.citations()).isEmpty();
  }

  @Test
  void sendMessagePropagatesSelectedRagEngine() {
    ChatConversation conversation = arrangeSuccessfulSend(List.of());
    when(aiCoachService.answer(
            eq(1L), eq(conversation), eq("proteína"), any(), eq(false), eq("framework")))
        .thenReturn(AiCoachReply.plain("Respuesta"));

    chatService.sendMessage(1L, 1L, new ChatRequest("proteína", "framework"));

    verify(aiCoachService)
        .answer(eq(1L), eq(conversation), eq("proteína"), any(), eq(false), eq("framework"));
  }

  @Test
  void sendMessagePersistsAndReturnsGroundedMetadata() {
    ChatConversation conversation = arrangeSuccessfulSend(List.of());
    RagAnswerResponse grounded = groundedResponse();
    when(aiCoachService.answer(eq(1L), eq(conversation), eq("pregunta"), any(), anyBoolean()))
        .thenReturn(AiCoachReply.grounded("Respuesta [S1]", grounded));

    MessageResponse result = chatService.sendMessage(1L, 1L, new ChatRequest("pregunta"));

    ArgumentCaptor<ChatMessage> saved = ArgumentCaptor.forClass(ChatMessage.class);
    verify(userMessagePersistence).saveUserMessage(1L, "pregunta");
    verify(messageRepo, times(1)).save(saved.capture());
    assertThat(saved.getValue().getRagMetadata()).contains("GROUNDED", "S1");
    assertThat(result.groundingStatus()).isEqualTo(GroundingStatus.GROUNDED);
    assertThat(result.citations()).singleElement().extracting("sourceId").isEqualTo("S1");
    assertThat(result.traceId()).isEqualTo(grounded.traceId());
    assertThat(result.promptVersion()).isEqualTo("rag-v1");
  }

  @Test
  void providerFailureOccursAfterDurableUserMessageAndBeforeAssistantPersistence() {
    ChatConversation conversation = arrangeSend(List.of());
    when(aiCoachService.answer(eq(1L), eq(conversation), eq("hola"), any(), eq(false)))
        .thenThrow(new IllegalStateException("both providers unavailable"));

    assertThatThrownBy(() -> chatService.sendMessage(1L, 1L, new ChatRequest("hola")))
        .isInstanceOf(IllegalStateException.class);

    InOrder order = inOrder(userMessagePersistence, aiCoachService);
    order.verify(userMessagePersistence).saveUserMessage(1L, "hola");
    order.verify(aiCoachService).answer(eq(1L), eq(conversation), eq("hola"), any(), eq(false));
    verify(messageRepo, never()).save(any());
  }

  @Test
  void listMessagesReadsLegacyEmptyMetadata() {
    ChatConversation conversation = conversation();
    ChatMessage legacy =
        ChatMessage.builder()
            .id(4L)
            .conversation(conversation)
            .role(MessageRole.assistant)
            .content("legacy")
            .ragMetadata("{}")
            .createdAt(Instant.parse("2026-07-13T10:00:00Z"))
            .build();
    when(conversationRepo.findByIdAndUserId(1L, 1L)).thenReturn(Optional.of(conversation));
    when(messageRepo.findByConversationIdOrderByCreatedAtAsc(1L)).thenReturn(List.of(legacy));

    MessageResponse result = chatService.listMessages(1L, 1L).getFirst();

    assertThat(result.groundingStatus()).isNull();
    assertThat(result.citations()).isEmpty();
    assertThat(result.traceId()).isNull();
  }

  @Test
  void buildHistoryUsesLastSixPreviousMessagesInChronologicalOrderAndBoundsContent() {
    List<ChatMessage> previous = new ArrayList<>();
    ChatConversation conversation = conversation();
    for (int index = 0; index < 9; index++) {
      previous.add(
          ChatMessage.builder()
              .id((long) index + 20)
              .conversation(conversation)
              .role(index % 2 == 0 ? MessageRole.user : MessageRole.assistant)
              .content(index + ":" + "x".repeat(2100))
              .createdAt(Instant.parse("2026-07-13T10:00:00Z").plusSeconds(index))
              .build());
    }
    ChatConversation arranged = arrangeSuccessfulSend(previous);
    when(aiCoachService.answer(eq(1L), eq(arranged), eq("current"), any(), eq(false)))
        .thenReturn(AiCoachReply.plain("reply"));

    chatService.sendMessage(1L, 1L, new ChatRequest("current"));

    @SuppressWarnings("unchecked")
    ArgumentCaptor<List<Map<String, String>>> historyCaptor = ArgumentCaptor.forClass(List.class);
    verify(aiCoachService)
        .answer(eq(1L), eq(arranged), eq("current"), historyCaptor.capture(), eq(false));
    List<Map<String, String>> history = historyCaptor.getValue();
    assertThat(history).hasSize(6);
    assertThat(history)
        .extracting(message -> message.get("content").substring(0, 2))
        .containsExactly("3:", "4:", "5:", "6:", "7:", "8:");
    assertThat(history).allMatch(message -> message.get("content").length() == 2000);
    assertThat(history).noneMatch(message -> message.get("content").equals("current"));
  }

  @Test
  void listMessagesThrowsNotFoundWhenConversationBelongsToOtherUser() {
    when(conversationRepo.findByIdAndUserId(99L, 1L)).thenReturn(Optional.empty());

    assertThatThrownBy(() -> chatService.listMessages(99L, 1L))
        .isInstanceOf(EntityNotFoundException.class);
  }

  private ChatConversation arrangeSend(List<ChatMessage> history) {
    ChatConversation conversation = conversation();
    when(messageRepo.countByConversationUserIdAndCreatedAtAfter(eq(1L), any())).thenReturn(0L);
    when(conversationRepo.findByIdAndUserId(1L, 1L)).thenReturn(Optional.of(conversation));
    when(userMessagePersistence.saveUserMessage(eq(1L), any()))
        .thenAnswer(
            invocation ->
                ChatMessage.builder()
                    .id(10L)
                    .conversation(conversation)
                    .role(MessageRole.user)
                    .content(invocation.getArgument(1))
                    .createdAt(Instant.parse("2026-07-13T10:00:00Z"))
                    .build());
    when(messageRepo.findByConversationIdOrderByCreatedAtAsc(1L)).thenReturn(history);
    when(pendingAiActionRepository.countByUserIdAndConversationIdAndStatusAndExpiresAtAfter(
            eq(1L), eq(1L), eq(PendingAiActionStatus.pending), any()))
        .thenReturn(0L);
    return conversation;
  }

  private ChatConversation arrangeSuccessfulSend(List<ChatMessage> history) {
    ChatConversation conversation = arrangeSend(history);
    when(messageRepo.save(any()))
        .thenAnswer(
            invocation -> {
              ChatMessage message = invocation.getArgument(0);
              message.setId(11L);
              message.setCreatedAt(Instant.parse("2026-07-13T10:00:00Z"));
              return message;
            });
    return conversation;
  }

  private ChatConversation conversation() {
    return ChatConversation.builder().id(1L).user(user).title("Test").build();
  }

  private RagAnswerResponse groundedResponse() {
    CitationResponse citation =
        new CitationResponse(
            UUID.fromString("5d7a9fa4-bef7-4f7e-a88c-c5209862c942"),
            "guide.pdf",
            12,
            81L,
            "S1",
            "Protein guidance",
            0.031);
    return new RagAnswerResponse(
        "Respuesta [S1]",
        GroundingStatus.GROUNDED,
        List.of(citation),
        UUID.fromString("1a42f2ca-1ea4-4b35-a78f-75927880c78c"),
        42L,
        "rag-v1",
        "document-model");
  }
}
