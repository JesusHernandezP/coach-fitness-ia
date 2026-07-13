package com.fitnesscoach.chat;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ChatMessagePersistenceService {

  private final ChatConversationRepository conversationRepository;
  private final ChatMessageRepository messageRepository;

  public ChatMessagePersistenceService(
      ChatConversationRepository conversationRepository, ChatMessageRepository messageRepository) {
    this.conversationRepository = conversationRepository;
    this.messageRepository = messageRepository;
  }

  @Transactional(propagation = Propagation.REQUIRES_NEW)
  public ChatMessage saveUserMessage(Long conversationId, String content) {
    ChatConversation conversation = conversationRepository.getReferenceById(conversationId);
    return messageRepository.save(
        ChatMessage.builder()
            .conversation(conversation)
            .role(MessageRole.user)
            .content(content)
            .build());
  }
}
