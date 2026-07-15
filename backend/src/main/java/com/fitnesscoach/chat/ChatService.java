package com.fitnesscoach.chat;

import com.fitnesscoach.user.User;
import jakarta.persistence.EntityNotFoundException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class ChatService {

  private static final int RATE_LIMIT = 20;

  private final ChatConversationRepository conversationRepo;
  private final ChatMessageRepository messageRepo;
  private final ChatMessagePersistenceService userMessagePersistence;
  private final PendingAiActionRepository pendingAiActionRepository;
  private final AiCoachService aiCoachService;
  private final RagMetadataCodec ragMetadataCodec;

  public List<ConversationResponse> listConversations(Long userId) {
    return conversationRepo.findByUserIdOrderByCreatedAtDesc(userId).stream()
        .map(ConversationResponse::from)
        .toList();
  }

  @Transactional
  public ConversationResponse createConversation(User user, String title) {
    ChatConversation conv =
        ChatConversation.builder()
            .user(user)
            .title(title != null ? title : "Nueva conversacion")
            .build();
    return ConversationResponse.from(conversationRepo.save(conv));
  }

  public List<MessageResponse> listMessages(Long conversationId, Long userId) {
    resolveConversation(conversationId, userId);
    return messageRepo.findByConversationIdOrderByCreatedAtAsc(conversationId).stream()
        .map(message -> MessageResponse.from(message, ragMetadataCodec))
        .toList();
  }

  @Transactional
  public MessageResponse sendMessage(Long conversationId, Long userId, ChatRequest req) {
    enforceRateLimit(userId);

    ChatConversation conversation = resolveConversation(conversationId, userId);

    ChatMessage userMsg = userMessagePersistence.saveUserMessage(conversationId, req.content());

    boolean hasPendingAction =
        pendingAiActionRepository.countByUserIdAndConversationIdAndStatusAndExpiresAtAfter(
                userId, conversationId, PendingAiActionStatus.pending, Instant.now())
            > 0;

    List<Map<String, String>> history = buildHistory(conversationId, userMsg);
    AiCoachReply reply =
        req.ragEngine() == null
            ? aiCoachService.answer(userId, conversation, req.content(), history, hasPendingAction)
            : aiCoachService.answer(
                userId, conversation, req.content(), history, hasPendingAction, req.ragEngine());

    ChatMessage assistantMsg =
        messageRepo.save(
            ChatMessage.builder()
                .conversation(conversation)
                .role(MessageRole.assistant)
                .content(reply.content())
                .ragMetadata(ragMetadataCodec.write(reply.metadata()))
                .build());

    return MessageResponse.from(assistantMsg, ragMetadataCodec);
  }

  private List<Map<String, String>> buildHistory(Long conversationId, ChatMessage latestUserMsg) {
    List<ChatMessage> previous =
        messageRepo.findByConversationIdOrderByCreatedAtAsc(conversationId).stream()
            .filter(message -> !Objects.equals(message.getId(), latestUserMsg.getId()))
            .toList();
    return previous.stream()
        .skip(Math.max(0, previous.size() - 6L))
        .map(
            message ->
                Map.of(
                    "role",
                    message.getRole().name(),
                    "content",
                    truncate(message.getContent(), 2000)))
        .toList();
  }

  private String truncate(String content, int maxChars) {
    String safeContent = content == null ? "" : content;
    return safeContent.length() <= maxChars ? safeContent : safeContent.substring(0, maxChars);
  }

  private void enforceRateLimit(Long userId) {
    Instant oneHourAgo = Instant.now().minus(1, ChronoUnit.HOURS);
    long count = messageRepo.countByConversationUserIdAndCreatedAtAfter(userId, oneHourAgo);
    if (count >= RATE_LIMIT) {
      throw new RateLimitException();
    }
  }

  private ChatConversation resolveConversation(Long conversationId, Long userId) {
    return conversationRepo
        .findByIdAndUserId(conversationId, userId)
        .orElseThrow(() -> new EntityNotFoundException("Conversacion no encontrada"));
  }
}
